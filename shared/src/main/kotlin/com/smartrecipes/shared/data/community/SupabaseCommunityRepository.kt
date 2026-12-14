package com.smartrecipes.shared.data.community

import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.data.local.dao.ProfileDao
import com.smartrecipes.shared.data.mapping.TimeMapping
import com.smartrecipes.shared.data.remote.FunctionCallResult
import com.smartrecipes.shared.data.remote.FunctionsDataSource
import com.smartrecipes.shared.data.sync.SyncCoordinator
import com.smartrecipes.shared.data.sync.SyncRunResult
import com.smartrecipes.shared.domain.community.AdminReport
import com.smartrecipes.shared.domain.community.CategoryRow
import com.smartrecipes.shared.domain.community.CommunityCard
import com.smartrecipes.shared.domain.community.CommunityError
import com.smartrecipes.shared.domain.community.CommunityException
import com.smartrecipes.shared.domain.community.CommunityMe
import com.smartrecipes.shared.domain.community.CommunityRepository
import com.smartrecipes.shared.domain.community.DiscoverFeed
import com.smartrecipes.shared.domain.community.FamilyVariant
import com.smartrecipes.shared.domain.community.MyPublication
import com.smartrecipes.shared.domain.community.PublicRecipe
import com.smartrecipes.shared.domain.community.PublicationStatus
import com.smartrecipes.shared.domain.community.PublishOutcome
import com.smartrecipes.shared.domain.community.PublishQuota
import com.smartrecipes.shared.domain.community.Rating
import com.smartrecipes.shared.domain.community.ReportReason
import com.smartrecipes.shared.domain.community.ReviewItem
import com.smartrecipes.shared.domain.community.SavedCopy
import com.smartrecipes.shared.domain.community.SearchFilters
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.i18n.ContentDefaults
import com.smartrecipes.shared.logging.AppLogger
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.storage.storage
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Communauté par Supabase : RPC `community_*` (lecture et pseudo) et Edge Function
 * `community-publish`. Avant de publier, les écritures en attente sont envoyées pour que le
 * serveur lise la recette telle qu'elle est sur le téléphone (sinon `NOT_SYNCED`).
 */
class SupabaseCommunityRepository(
    private val client: SupabaseClient,
    private val functions: FunctionsDataSource,
    private val sync: SyncCoordinator,
    private val profiles: ProfileDao,
    private val currentUser: CurrentUserProvider
) : CommunityRepository {

    override suspend fun myQuota(): PublishQuota =
        rpc("community_my_quota", null).let { decode(ListSerializer(QuotaDto.serializer()), it) }
            .firstOrNull()?.toDomain() ?: throw CommunityException(CommunityError.Unknown)

    override suspend fun myPublication(recipeId: RecipeId): MyPublication? =
        rpc("community_my_publication", buildJsonObject { put("p_recipe", recipeId.toString()) })
            .let { decode(ListSerializer(MyPublicationDto.serializer()), it) }
            .firstOrNull()?.toDomain()

    override suspend fun recipeVariants(recipeId: RecipeId, title: String?): List<FamilyVariant> {
        val sentTitle = title?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_TITLE)
        val body = try {
            rpc(VARIANTS_FUNCTION, variantsParameters(recipeId, sentTitle))
        } catch (e: CommunityException) {
            // Serveur sans la migration du 2026-11-09 (pas de `p_title`) : même appel sans le titre.
            if (sentTitle == null || e.error == CommunityError.Network) throw e
            rpc(VARIANTS_FUNCTION, variantsParameters(recipeId, title = null))
        }
        return decode(ListSerializer(FamilyVariantDto.serializer()), body).map { it.toDomain() }
    }

    private fun variantsParameters(recipeId: RecipeId, title: String?): JsonObject = buildJsonObject {
        put("p_recipe", recipeId.toString())
        if (title != null) put("p_title", title)
    }

    override suspend fun setPseudo(pseudo: String): String {
        val saved = decode(
            String.serializer(),
            rpc("community_set_pseudo", buildJsonObject { put("p_pseudo", pseudo.trim()) })
        )
        // Profil local mis à jour tout de suite (le pull apportera la même valeur).
        currentUser.currentUserId()?.toString()?.let { id ->
            profiles.find(id)?.let { profiles.upsert(it.copy(username = saved)) }
        }
        return saved
    }

    override suspend fun publish(recipeId: RecipeId, updatedAt: Instant, forkedFromVariant: UUID?): PublishOutcome {
        when (sync.push()) {
            SyncRunResult.SUCCESS -> Unit
            SyncRunResult.SKIPPED, SyncRunResult.SESSION_EXPIRED ->
                throw CommunityException(CommunityError.Unauthorized)
            SyncRunResult.RETRY -> throw CommunityException(CommunityError.Network)
            SyncRunResult.FAILED -> throw CommunityException(CommunityError.NotSynced)
        }
        val body = buildJsonObject {
            put("recipe_id", recipeId.toString())
            put("updated_at", TimeMapping.millisToIso(updatedAt.toEpochMilli()))
            forkedFromVariant?.let { put("forked_from_variant_id", it.toString()) }
        }
        when (val result = functions.call(PUBLISH_FUNCTION, body)) {
            is FunctionCallResult.Ok -> {
                val outcome = runCatching {
                    COMMUNITY_JSON.decodeFromString(PublishResponseDto.serializer(), result.body).toDomain()
                }
                outcome.onSuccess { AppLogger.info("community_publish_ok status=${it.status}") }
                outcome.onFailure { AppLogger.warn("community_publish_undecodable type=${it::class.simpleName}") }
                return outcome.getOrNull() ?: throw CommunityException(CommunityError.Unknown)
            }
            is FunctionCallResult.Failed -> {
                val error = result.error
                AppLogger.warn(
                    "community_publish_failed http=${result.status} code=${error?.error} hint=${error?.hint}"
                )
                throw CommunityException(
                    CommunityErrorMapper.fromFunction(error?.error, error?.hint, error?.retryAfterS)
                )
            }
            FunctionCallResult.Network -> throw CommunityException(CommunityError.Network)
        }
    }

    override fun publicImageUrl(path: String): String = client.storage.from(PUBLIC_BUCKET).publicUrl(path)

    override suspend fun search(filters: SearchFilters, limit: Int, offset: Int): List<CommunityCard> = cards(
        "community_search",
        buildJsonObject {
            filters.query?.trim()?.takeIf { it.isNotEmpty() }?.let { put("p_query", it) }
            filters.tag?.let { put("p_tag", it) }
            filters.maxMinutes?.let { put("p_max_minutes", it) }
            filters.difficulty?.let { put("p_difficulty", it) }
            filters.minStars?.let { put("p_min_stars", it) }
            put("p_include_unverified", filters.includeUnverified)
            put("p_limit", limit)
            put("p_offset", offset)
        }
    ).map { it.toDomain() }

    override suspend fun browse(includeUnverified: Boolean, perCategory: Int): List<CategoryRow> = categoryRows(
        cards(
            "community_browse",
            buildJsonObject {
                put("p_per_category", perCategory)
                put("p_include_unverified", includeUnverified)
            }
        )
    )

    override suspend fun discover(perSection: Int): DiscoverFeed =
        discoverFeed(cards("community_discover", buildJsonObject { put("p_per_section", perSection) }))

    override suspend fun variant(variantId: UUID): PublicRecipe = decode(
        ListSerializer(PublicRecipeDto.serializer()),
        rpc("community_variant", buildJsonObject { put("p_variant", variantId.toString()) })
    ).firstOrNull()?.toDomain() ?: throw CommunityException(CommunityError.NotFound)

    override suspend fun familyVariants(familyId: UUID): List<FamilyVariant> =
        rpc("community_family_variants", buildJsonObject { put("p_family", familyId.toString()) })
            .let { decode(ListSerializer(FamilyVariantDto.serializer()), it) }
            .map { it.toDomain() }

    override suspend fun save(variantId: UUID, recipeId: RecipeId): SavedCopy = decode(
        ListSerializer(SavedCopyDto.serializer()),
        rpc(
            "community_save",
            buildJsonObject {
                put("p_variant", variantId.toString())
                put("p_recipe", recipeId.toString())
            }
        )
    ).firstOrNull()?.toDomain(fallbackTitle = ContentDefaults.current.recipe)
        ?: throw CommunityException(CommunityError.NotFound)

    override suspend fun rate(variantId: UUID, stars: Int): Rating = decode(
        ListSerializer(RatingDto.serializer()),
        rpc(
            "community_rate",
            buildJsonObject {
                put("p_variant", variantId.toString())
                put("p_stars", stars)
            }
        )
    ).firstOrNull()?.toDomain() ?: Rating(null, 0)

    override suspend fun report(variantId: UUID, reason: ReportReason, note: String?): Boolean = decode(
        Boolean.serializer(),
        rpc(
            "community_report",
            buildJsonObject {
                put("p_variant", variantId.toString())
                put("p_reason", reason.name)
                note?.trim()?.takeIf { it.isNotEmpty() }?.let { put("p_note", it.take(MAX_NOTE)) }
            }
        )
    )

    override suspend fun me(): CommunityMe =
        decode(ListSerializer(MeDto.serializer()), rpc("community_me", null)).firstOrNull()?.toDomain()
            ?: throw CommunityException(CommunityError.Unknown)

    override suspend fun reviewQueue(limit: Int): List<ReviewItem> =
        rpc("community_review_queue", buildJsonObject { put("p_limit", limit) })
            .let { decode(ListSerializer(ReviewItemDto.serializer()), it) }
            .map { it.toDomain() }

    override suspend fun review(versionId: UUID, approve: Boolean, reasons: List<String>): PublicationStatus =
        PublicationStatus.of(
            decode(
                String.serializer(),
                rpc(
                    "community_review",
                    buildJsonObject {
                        put("p_version", versionId.toString())
                        put("p_approve", approve)
                        put("p_reasons", JsonArray(reasons.map(::JsonPrimitive)))
                    }
                )
            )
        )

    override suspend fun adminReports(): List<AdminReport> =
        decode(ListSerializer(AdminReportDto.serializer()), rpc("community_admin_reports", null)).map { it.toDomain() }

    override suspend fun adminSetHidden(variantId: UUID, hidden: Boolean) {
        rpc(
            "community_admin_set_hidden",
            buildJsonObject {
                put("p_variant", variantId.toString())
                put("p_hidden", hidden)
            }
        )
    }

    override suspend fun adminMoveVariant(variantId: UUID, familyTitle: String) {
        rpc(
            "community_admin_move_variant",
            buildJsonObject {
                put("p_variant", variantId.toString())
                put("p_family_title", familyTitle.trim())
            }
        )
    }

    private suspend fun cards(function: String, parameters: JsonObject): List<CardDto> =
        decode(ListSerializer(CardDto.serializer()), rpc(function, parameters))

    /** Appel RPC ; erreurs traduites en [CommunityException] (jamais le message complet en log). */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun rpc(function: String, parameters: JsonObject?): String = try {
        val result = if (parameters == null) {
            client.postgrest.rpc(function)
        } else {
            client.postgrest.rpc(function, parameters)
        }
        result.data
    } catch (e: CancellationException) {
        throw e
    } catch (e: RestException) {
        val error = CommunityErrorMapper.fromDatabase("${e.error} ${e.description.orEmpty()}")
        AppLogger.warn("community_rpc_failed fn=$function http=${e.statusCode} error=$error")
        throw CommunityException(error)
    } catch (e: Exception) {
        AppLogger.warn("community_rpc_unreachable fn=$function type=${e::class.simpleName}")
        throw CommunityException(CommunityError.Network)
    }

    private fun <T> decode(serializer: kotlinx.serialization.KSerializer<T>, text: String): T =
        runCatching { COMMUNITY_JSON.decodeFromString(serializer, text) }
            .onFailure { AppLogger.warn("community_undecodable type=${it::class.simpleName}") }
            .getOrNull() ?: throw CommunityException(CommunityError.Unknown)

    private companion object {
        const val PUBLISH_FUNCTION = "community-publish"
        const val VARIANTS_FUNCTION = "community_recipe_variants"
        const val PUBLIC_BUCKET = "community-images"
        const val MAX_NOTE = 500
        const val MAX_TITLE = 200
    }
}
