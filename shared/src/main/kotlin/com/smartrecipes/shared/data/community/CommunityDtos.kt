package com.smartrecipes.shared.data.community

import com.smartrecipes.shared.data.mapping.TimeMapping
import com.smartrecipes.shared.domain.community.CommunityError
import com.smartrecipes.shared.domain.community.FamilyVariant
import com.smartrecipes.shared.domain.community.MyPublication
import com.smartrecipes.shared.domain.community.PublicationStatus
import com.smartrecipes.shared.domain.community.PublishOutcome
import com.smartrecipes.shared.domain.community.PublishQuota
import com.smartrecipes.shared.domain.community.ReviewNote
import java.util.UUID
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Réponses des RPC `community_*` et de `community-publish` (colonnes en snake_case). */
internal val COMMUNITY_JSON = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
}

@Serializable
internal data class QuotaDto(
    @SerialName("allowed") val allowed: Boolean = false,
    @SerialName("max_count") val maxCount: Int? = null,
    @SerialName("used") val used: Int = 0,
    @SerialName("window_hours") val windowHours: Int? = null,
    @SerialName("unlimited") val unlimited: Boolean = false,
    @SerialName("next_at") val nextAt: String? = null
) {
    fun toDomain() = PublishQuota(
        allowed = allowed,
        maxCount = maxCount,
        used = used,
        windowHours = windowHours,
        unlimited = unlimited,
        nextAt = nextAt?.let { runCatching { TimeMapping.isoToInstant(it) }.getOrNull() }
    )
}

@Serializable
internal data class MyPublicationDto(
    @SerialName("variant_id") val variantId: String,
    @SerialName("family_id") val familyId: String,
    @SerialName("family_title") val familyTitle: String,
    @SerialName("variant_count") val variantCount: Int = 0,
    @SerialName("hidden") val hidden: Boolean = false,
    @SerialName("current_number") val currentNumber: Int? = null,
    @SerialName("latest_number") val latestNumber: Int = 1,
    @SerialName("latest_status") val latestStatus: String? = null,
    @SerialName("latest_ai_score") val latestAiScore: Double? = null,
    @SerialName("latest_ai_reasons") val latestAiReasons: JsonElement? = null,
    @SerialName("latest_submitted_at") val latestSubmittedAt: String,
    @SerialName("approve_count") val approveCount: Int = 0,
    @SerialName("reject_count") val rejectCount: Int = 0,
    @SerialName("rating_avg") val ratingAvg: Double? = null,
    @SerialName("rating_count") val ratingCount: Int = 0,
    @SerialName("latest_source_updated_at") val latestSourceUpdatedAt: String? = null
) {
    fun toDomain() = MyPublication(
        variantId = UUID.fromString(variantId),
        familyId = UUID.fromString(familyId),
        familyTitle = familyTitle,
        variantCount = variantCount,
        hidden = hidden,
        currentNumber = currentNumber,
        latestNumber = latestNumber,
        latestStatus = PublicationStatus.of(latestStatus),
        aiScore = latestAiScore,
        notes = reviewNotes(latestAiReasons),
        submittedAt = TimeMapping.isoToInstant(latestSubmittedAt),
        approveCount = approveCount,
        rejectCount = rejectCount,
        ratingAvg = ratingAvg,
        ratingCount = ratingCount,
        sourceUpdatedAt = latestSourceUpdatedAt?.let { runCatching { TimeMapping.isoToInstant(it) }.getOrNull() }
    )
}

@Serializable
internal data class FamilyVariantDto(
    @SerialName("family_id") val familyId: String,
    @SerialName("family_title") val familyTitle: String,
    @SerialName("variant_id") val variantId: String,
    @SerialName("title") val title: String,
    @SerialName("author_pseudo") val authorPseudo: String? = null,
    @SerialName("public_state") val publicState: String? = null,
    @SerialName("is_official") val isOfficial: Boolean = false,
    @SerialName("is_mine") val isMine: Boolean = false,
    @SerialName("rating_avg") val ratingAvg: Double? = null,
    @SerialName("rating_count") val ratingCount: Int = 0,
    @SerialName("image_path") val imagePath: String? = null,
    @SerialName("thumb_path") val thumbPath: String? = null,
    @SerialName("tags") val tags: List<String> = emptyList(),
    /** `same` (plat de la recette) ou `related` (plat proche) ; absent pour les variantes d'un plat. */
    @SerialName("match_kind") val matchKind: String? = null
) {
    fun toDomain() = FamilyVariant(
        familyId = UUID.fromString(familyId),
        familyTitle = familyTitle,
        variantId = UUID.fromString(variantId),
        title = title,
        authorPseudo = authorPseudo,
        verified = publicState == "VERIFIED",
        official = isOfficial,
        mine = isMine,
        ratingAvg = ratingAvg,
        ratingCount = ratingCount,
        imagePath = imagePath,
        thumbPath = thumbPath,
        tags = tags,
        related = matchKind == "related"
    )
}

@Serializable
internal data class PublishResponseDto(
    @SerialName("variant_id") val variantId: String,
    @SerialName("version_id") val versionId: String,
    @SerialName("status") val status: String,
    @SerialName("ai") val ai: AiReviewDto = AiReviewDto(),
    @SerialName("family") val family: PublishFamilyDto = PublishFamilyDto(),
    @SerialName("image") val image: Boolean = false,
    @SerialName("quota") val quota: QuotaDto = QuotaDto()
) {
    fun toDomain() = PublishOutcome(
        variantId = UUID.fromString(variantId),
        versionId = UUID.fromString(versionId),
        status = PublicationStatus.of(status),
        aiScore = ai.score,
        notes = reviewNotes(ai.reasons),
        familyTitle = family.title,
        familyIsNew = family.isNew,
        imageCopied = image,
        quota = quota.toDomain()
    )
}

@Serializable
internal data class AiReviewDto(
    @SerialName("score") val score: Double = 0.0,
    @SerialName("reasons") val reasons: JsonElement? = null
)

@Serializable
internal data class PublishFamilyDto(
    @SerialName("title") val title: String = "",
    @SerialName("is_new") val isNew: Boolean = false
)

/** Remarques de la revue IA : tableau `[{code, message}]`, toute autre forme est ignorée. */
internal fun reviewNotes(element: JsonElement?): List<ReviewNote> =
    (element as? JsonArray).orEmpty().mapNotNull { item ->
        val obj = item as? JsonObject ?: return@mapNotNull null
        val message = (obj["message"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        if (message.isEmpty()) return@mapNotNull null
        ReviewNote(code = (obj["code"] as? JsonPrimitive)?.contentOrNull ?: "OTHER", message = message)
    }

/** Erreurs : codes de `community-publish` et messages stables des RPC (« pseudo_taken »…). Pur. */
object CommunityErrorMapper {

    fun fromFunction(code: String?, hint: String?, retryAfterS: Int?): CommunityError = when (code) {
        "PSEUDO_REQUIRED" -> CommunityError.PseudoRequired
        "NOT_SYNCED" -> CommunityError.NotSynced
        "CONTENT_INCOMPLETE" -> CommunityError.ContentIncomplete(hint)
        "PUBLISH_LIMIT" -> CommunityError.PublishLimit(retryAfterS)
        "NOT_FOUND" -> CommunityError.NotFound
        "UNAUTHORIZED" -> CommunityError.Unauthorized
        "ACCOUNT_REQUIRED" -> CommunityError.AccountRequired
        "AI_UNAVAILABLE", "AI_TIMEOUT", "AI_INVALID_RESPONSE" -> CommunityError.AiUnavailable
        else -> CommunityError.Unknown
    }

    /** Message d'une exception levée par une fonction SQL (texte de l'erreur PostgREST). */
    fun fromDatabase(text: String?): CommunityError {
        val t = text.orEmpty()
        return when {
            "pseudo_invalid" in t -> CommunityError.PseudoInvalid
            "pseudo_reserved" in t -> CommunityError.PseudoReserved
            "pseudo_taken" in t -> CommunityError.PseudoTaken
            "not_authenticated" in t -> CommunityError.Unauthorized
            "not_eligible" in t -> CommunityError.NotEligible
            "own_recipe" in t -> CommunityError.OwnRecipe
            "already_reviewed" in t -> CommunityError.AlreadyReviewed
            "not_reviewable" in t -> CommunityError.NotReviewable
            "not_admin" in t -> CommunityError.NotAdmin
            "account_required" in t -> CommunityError.AccountRequired
            "not_found" in t -> CommunityError.NotFound
            else -> CommunityError.Unknown
        }
    }
}
