package com.smartrecipes.mobile.community

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.smartrecipes.shared.domain.community.CommunityError
import com.smartrecipes.shared.domain.community.MyPublication
import com.smartrecipes.shared.domain.community.PublicationStatus
import com.smartrecipes.shared.domain.community.PublishQuota
import com.smartrecipes.shared.i18n.UiText
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Textes de la communauté, résolus dans chaque langue (les traductions sont vérifiées aussi). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CommunityMessagesTest {

    private val zone = ZoneId.of("Europe/Paris")
    private val now = Instant.parse("2026-11-04T13:00:00Z") // 14:00 à Paris
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private fun UiText.text() = resolve(context)

    private fun quota(
        allowed: Boolean = true,
        max: Int? = 5,
        used: Int = 1,
        window: Int? = 168,
        nextAt: Instant? = null
    ) = PublishQuota(allowed, max, used, window, unlimited = false, nextAt = nextAt)

    @Test
    @Config(qualifiers = "fr")
    fun limiteDePublication() {
        assertEquals("4 publications restantes sur 7 jours", CommunityMessages.quota(quota(), now, zone).text())
        assertEquals(
            "1 publication restante sur 24 h",
            CommunityMessages.quota(quota(max = 2, window = 24), now, zone).text()
        )
        assertEquals(
            "Limite atteinte · prochaine publication demain à 09:30",
            CommunityMessages.quota(
                quota(allowed = false, used = 5, nextAt = Instant.parse("2026-11-05T08:30:00Z")),
                now,
                zone
            ).text()
        )
        assertEquals(
            "Publications illimitées (administrateur)",
            CommunityMessages.quota(
                PublishQuota(true, null, 0, null, unlimited = true, nextAt = null),
                now,
                zone
            ).text()
        )
    }

    @Test
    @Config(qualifiers = "en")
    fun publishingLimitInEnglish() {
        assertEquals("4 publications left in 7 days", CommunityMessages.quota(quota(), now, zone).text())
        assertEquals(
            "1 publication left in 24 h",
            CommunityMessages.quota(quota(max = 2, window = 24), now, zone).text()
        )
        val pending = publication(PublicationStatus.UNVERIFIED, approvals = 1)
        assertEquals("Awaiting verification · 1/3 positive review", CommunityMessages.status(pending).text())
    }

    @Test
    @Config(qualifiers = "fr")
    fun momentsRelatifs() {
        assertEquals(
            "aujourd’hui à 18:05",
            CommunityMessages.moment(Instant.parse("2026-11-04T17:05:00Z"), now, zone).text()
        )
        assertEquals(
            "le 12 nov. à 08:00",
            CommunityMessages.moment(Instant.parse("2026-11-12T07:00:00Z"), now, zone).text()
        )
        assertEquals(
            "Limite de publication atteinte : prochaine publication aujourd’hui à 15:00.",
            CommunityMessages.of(CommunityError.PublishLimit(3600), now, zone).text()
        )
    }

    @Test
    @Config(qualifiers = "fr")
    fun statutsDUnePublication() {
        val pending = publication(PublicationStatus.UNVERIFIED, approvals = 1)
        assertEquals("En attente de vérification · 1/3 avis favorable", CommunityMessages.status(pending).text())
        val update = publication(PublicationStatus.UNVERIFIED, approvals = 2, current = 1, latest = 2)
        assertEquals("Version 2 en vérification · 2/3 avis favorables", CommunityMessages.status(update).text())
        assertEquals(
            "La version 1 reste visible pendant la vérification.",
            CommunityMessages.statusDetail(update)?.text()
        )
        assertEquals(
            "Vérifiée · visible par tous",
            CommunityMessages.status(publication(PublicationStatus.VERIFIED)).text()
        )
        assertNull(CommunityMessages.statusDetail(publication(PublicationStatus.VERIFIED)))
        assertEquals(
            "Masquée après un signalement",
            CommunityMessages.status(publication(PublicationStatus.VERIFIED, hidden = true)).text()
        )
        assertEquals(
            "Ajoutez au moins 3 ingrédients avant de publier.",
            CommunityMessages.of(CommunityError.ContentIncomplete("ingredients")).text()
        )
    }

    private fun publication(
        status: PublicationStatus,
        approvals: Int = 0,
        current: Int? = null,
        latest: Int = 1,
        hidden: Boolean = false
    ) = MyPublication(
        variantId = UUID.randomUUID(), familyId = UUID.randomUUID(), familyTitle = "Crêpes", variantCount = 1,
        hidden = hidden, currentNumber = current, latestNumber = latest, latestStatus = status, aiScore = 0.9,
        notes = emptyList(), submittedAt = now, approveCount = approvals, rejectCount = 0, ratingAvg = null,
        ratingCount = 0, sourceUpdatedAt = now
    )
}
