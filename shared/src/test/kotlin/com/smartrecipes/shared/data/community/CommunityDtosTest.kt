package com.smartrecipes.shared.data.community

import com.smartrecipes.shared.domain.community.CommunityError
import com.smartrecipes.shared.domain.community.PublicationStatus
import com.smartrecipes.shared.domain.community.ReviewNote
import java.time.Instant
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Réponses réelles des RPC `community_*` et de `community-publish` (formes renvoyées par PostgREST). */
class CommunityDtosTest {

    @Test
    fun `ma publication - statut, remarques de l'IA, date de la recette publiée`() {
        val rows = COMMUNITY_JSON.decodeFromString(
            ListSerializer(MyPublicationDto.serializer()),
            """[{"variant_id":"11111111-1111-4111-8111-111111111111","family_id":"22222222-2222-4222-8222-222222222222",
               "family_title":"Crêpes","variant_count":3,"public_state":"UNVERIFIED","hidden":false,
               "current_number":null,"latest_number":2,"latest_status":"AI_REJECTED","latest_ai_score":0.42,
               "latest_ai_reasons":[{"code":"QUANTITIES","message":"Indiquez la quantité de farine."},{"code":"X"}],
               "latest_submitted_at":"2026-11-04T22:01:06.120975+00:00","approve_count":0,"reject_count":0,
               "rating_avg":null,"rating_count":0,"latest_source_updated_at":"2026-11-04T21:59:00.5+00:00"}]"""
        )
        val p = rows.single().toDomain()
        assertEquals(PublicationStatus.AI_REJECTED, p.latestStatus)
        assertEquals(listOf(ReviewNote("QUANTITIES", "Indiquez la quantité de farine.")), p.notes)
        assertEquals(Instant.parse("2026-11-04T21:59:00.500Z"), p.sourceUpdatedAt)
        assertFalse(p.outdatedBy(Instant.parse("2026-11-04T21:59:00.500Z")), "même version : à jour")
        assertTrue(p.outdatedBy(Instant.parse("2026-11-04T22:30:00Z")), "modifiée après : à mettre à jour")
    }

    @Test
    fun `sans date de la recette publiée, la date d'envoi sert de repère`() {
        val p = COMMUNITY_JSON.decodeFromString(
            MyPublicationDto.serializer(),
            """{"variant_id":"11111111-1111-4111-8111-111111111111","family_id":"22222222-2222-4222-8222-222222222222",
               "family_title":"Crêpes","latest_status":"UNVERIFIED","latest_ai_reasons":[],
               "latest_submitted_at":"2026-11-04T22:00:00+00:00"}"""
        ).toDomain()
        assertNull(p.sourceUpdatedAt)
        assertTrue(p.outdatedBy(Instant.parse("2026-11-04T22:00:01Z")))
    }

    @Test
    fun `réponse de community-publish`() {
        val outcome = COMMUNITY_JSON.decodeFromString(
            PublishResponseDto.serializer(),
            """{"variant_id":"11111111-1111-4111-8111-111111111111","version_id":"33333333-3333-4333-8333-333333333333",
               "status":"UNVERIFIED","ai":{"score":0.86,"reasons":[{"code":"QUANTITIES","message":"Précisez le beurre."}]},
               "family":{"id":null,"title":"Crêpes","is_new":true},"image":true,
               "quota":{"allowed":true,"max_count":5,"used":1,"window_hours":168,"unlimited":false,"next_at":null}}"""
        ).toDomain()
        assertEquals(PublicationStatus.UNVERIFIED, outcome.status)
        assertEquals("Crêpes", outcome.familyTitle)
        assertTrue(outcome.familyIsNew && outcome.imageCopied)
        assertEquals(4, outcome.quota.remaining)
    }

    @Test
    fun `limite - illimitée pour l'administrateur, date de la prochaine place sinon`() {
        val admin = COMMUNITY_JSON.decodeFromString(
            QuotaDto.serializer(),
            """{"allowed":true,"max_count":null,"used":0,"window_hours":null,"unlimited":true,"next_at":null}"""
        ).toDomain()
        assertNull(admin.remaining)
        val full = COMMUNITY_JSON.decodeFromString(
            QuotaDto.serializer(),
            """{"allowed":false,"max_count":5,"used":5,"window_hours":168,"unlimited":false,
               "next_at":"2026-11-08T10:00:00+00:00"}"""
        ).toDomain()
        assertEquals(0, full.remaining)
        assertEquals(Instant.parse("2026-11-08T10:00:00Z"), full.nextAt)
    }

    @Test
    fun `variantes du plat`() {
        val variant = COMMUNITY_JSON.decodeFromString(
            ListSerializer(FamilyVariantDto.serializer()),
            """[{"family_id":"22222222-2222-4222-8222-222222222222","family_title":"Crêpes",
                "variant_id":"11111111-1111-4111-8111-111111111111","title":"Crêpes légères","author_pseudo":null,
                "public_state":"VERIFIED","is_official":true,"is_mine":false,"rating_avg":4.5,"rating_count":12,
                "image_path":"v/a.webp","thumb_path":"v/a_thumb.webp","tags":["dessert"]}]"""
        ).single().toDomain()
        assertTrue(variant.verified && variant.official)
        assertNull(variant.authorPseudo, "auteur supprimé")
        assertEquals("v/a_thumb.webp", variant.thumbPath)
    }

    @Test
    fun `remarques - toute forme inattendue est ignorée`() {
        val parse = { text: String -> reviewNotes(Json.decodeFromString(JsonElement.serializer(), text)) }
        assertEquals(emptyList<ReviewNote>(), parse("""{"code":"X"}"""))
        assertEquals(emptyList<ReviewNote>(), parse("""["texte", {"message":"  "}]"""))
        assertEquals(listOf(ReviewNote("OTHER", "À revoir.")), parse("""[{"message":" À revoir. "}]"""))
    }

    @Test
    fun `erreurs de la fonction et des RPC`() {
        assertEquals(CommunityError.PublishLimit(3600), CommunityErrorMapper.fromFunction("PUBLISH_LIMIT", null, 3600))
        assertEquals(
            CommunityError.ContentIncomplete("steps"),
            CommunityErrorMapper.fromFunction("CONTENT_INCOMPLETE", "steps", null)
        )
        assertEquals(CommunityError.AiUnavailable, CommunityErrorMapper.fromFunction("AI_TIMEOUT", null, null))
        assertEquals(CommunityError.Unknown, CommunityErrorMapper.fromFunction("PUBLISH_FAILED", "db_submit", null))
        assertEquals(CommunityError.PseudoTaken, CommunityErrorMapper.fromDatabase("pseudo_taken null"))
        assertEquals(CommunityError.PseudoReserved, CommunityErrorMapper.fromDatabase("P0001 pseudo_reserved"))
        assertEquals(CommunityError.Unknown, CommunityErrorMapper.fromDatabase(null))
    }
}
