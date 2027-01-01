package com.smartrecipes.shared.data.community

import com.smartrecipes.shared.data.mapping.TimeMapping
import com.smartrecipes.shared.domain.community.AdminReport
import com.smartrecipes.shared.domain.community.CategoryRow
import com.smartrecipes.shared.domain.community.CommunityCard
import com.smartrecipes.shared.domain.community.CommunityMe
import com.smartrecipes.shared.domain.community.DiscoverFeed
import com.smartrecipes.shared.domain.community.PublicContent
import com.smartrecipes.shared.domain.community.PublicIngredient
import com.smartrecipes.shared.domain.community.PublicRecipe
import com.smartrecipes.shared.domain.community.PublicStep
import com.smartrecipes.shared.domain.community.PublicationStatus
import com.smartrecipes.shared.domain.community.Rating
import com.smartrecipes.shared.domain.community.ReviewItem
import com.smartrecipes.shared.domain.community.SavedCopy
import java.util.UUID
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

// Réponses des RPC de recherche, Découvrir, fiche publique, « À vérifier » et administrateur.

/** Ligne de `community_search`, `community_browse` (catégorie) ou `community_discover` (section). */
@Serializable
internal data class CardDto(
    @SerialName("family_id") val familyId: String,
    @SerialName("family_title") val familyTitle: String,
    @SerialName("variant_count") val variantCount: Int = 1,
    @SerialName("variant_id") val variantId: String,
    @SerialName("title") val title: String,
    @SerialName("author_pseudo") val authorPseudo: String? = null,
    @SerialName("verified") val verified: Boolean = false,
    @SerialName("official") val official: Boolean = false,
    @SerialName("rating_avg") val ratingAvg: Double? = null,
    @SerialName("rating_count") val ratingCount: Int = 0,
    @SerialName("image_path") val imagePath: String? = null,
    @SerialName("thumb_path") val thumbPath: String? = null,
    @SerialName("tags") val tags: List<String> = emptyList(),
    @SerialName("total_time") val totalTime: Int? = null,
    @SerialName("difficulty") val difficulty: String? = null,
    @SerialName("category_key") val categoryKey: String? = null,
    @SerialName("category_label") val categoryLabel: String? = null,
    @SerialName("category_tag") val categoryTag: String? = null,
    @SerialName("section") val section: String? = null
) {
    fun toDomain() = CommunityCard(
        familyId = UUID.fromString(familyId),
        familyTitle = familyTitle,
        variantCount = variantCount,
        variantId = UUID.fromString(variantId),
        title = title,
        authorPseudo = authorPseudo,
        verified = verified,
        official = official,
        ratingAvg = ratingAvg,
        ratingCount = ratingCount,
        imagePath = imagePath,
        thumbPath = thumbPath,
        tags = tags,
        totalTimeMin = totalTime,
        difficulty = difficulty
    )
}

/** Catégories dans l'ordre reçu (déjà triées par le serveur). */
internal fun categoryRows(rows: List<CardDto>): List<CategoryRow> = rows.filter { it.categoryKey != null }
    .groupBy { it.categoryKey!! }
    .map { (key, cards) ->
        val first = cards.first()
        CategoryRow(key, first.categoryLabel ?: key, first.categoryTag ?: key, cards.map { it.toDomain() })
    }

internal fun discoverFeed(rows: List<CardDto>): DiscoverFeed {
    val bySection = rows.groupBy { it.section }.mapValues { (_, cards) -> cards.map { it.toDomain() } }
    return DiscoverFeed(
        forYou = bySection["for_you"].orEmpty(),
        popularToday = bySection["popular_day"].orEmpty(),
        popularWeek = bySection["popular_week"].orEmpty(),
        newest = bySection["new"].orEmpty()
    )
}

@Serializable
internal data class PublicRecipeDto(
    @SerialName("variant_id") val variantId: String,
    @SerialName("family_id") val familyId: String,
    @SerialName("family_title") val familyTitle: String,
    @SerialName("variant_count") val variantCount: Int = 1,
    @SerialName("version_id") val versionId: String,
    @SerialName("version_number") val versionNumber: Int = 1,
    @SerialName("status") val status: String? = null,
    @SerialName("official") val official: Boolean = false,
    @SerialName("mine") val mine: Boolean = false,
    @SerialName("content") val content: JsonElement? = null,
    @SerialName("image_path") val imagePath: String? = null,
    @SerialName("author_pseudo") val authorPseudo: String? = null,
    @SerialName("rating_avg") val ratingAvg: Double? = null,
    @SerialName("rating_count") val ratingCount: Int = 0,
    @SerialName("my_stars") val myStars: Int? = null,
    @SerialName("saved") val saved: Boolean = false,
    @SerialName("can_rate") val canRate: Boolean = false,
    @SerialName("reported") val reported: Boolean = false,
    @SerialName("published_at") val publishedAt: String? = null
) {
    fun toDomain() = PublicRecipe(
        variantId = UUID.fromString(variantId),
        familyId = UUID.fromString(familyId),
        familyTitle = familyTitle,
        variantCount = variantCount,
        versionId = UUID.fromString(versionId),
        versionNumber = versionNumber,
        status = PublicationStatus.of(status),
        official = official,
        mine = mine,
        content = publicContent(content, fallbackTitle = familyTitle),
        imagePath = imagePath,
        authorPseudo = authorPseudo,
        ratingAvg = ratingAvg,
        ratingCount = ratingCount,
        myStars = myStars,
        saved = saved,
        canRate = canRate,
        reported = reported,
        publishedAt = publishedAt?.let { runCatching { TimeMapping.isoToInstant(it) }.getOrNull() }
    )
}

@Serializable
internal data class SavedCopyDto(
    @SerialName("content") val content: JsonElement? = null,
    @SerialName("image_path") val imagePath: String? = null,
    @SerialName("author_pseudo") val authorPseudo: String? = null
) {
    fun toDomain(fallbackTitle: String) = SavedCopy(publicContent(content, fallbackTitle), imagePath, authorPseudo)
}

@Serializable
internal data class RatingDto(
    @SerialName("rating_avg") val ratingAvg: Double? = null,
    @SerialName("rating_count") val ratingCount: Int = 0
) {
    fun toDomain() = Rating(ratingAvg, ratingCount)
}

@Serializable
internal data class MeDto(
    @SerialName("is_admin") val isAdmin: Boolean = false,
    @SerialName("can_review") val canReview: Boolean = false,
    @SerialName("trust") val trust: Double = DEFAULT_TRUST,
    @SerialName("pseudo") val pseudo: String? = null,
    @SerialName("pending_reviews") val pendingReviews: Int = 0
) {
    fun toDomain() = CommunityMe(isAdmin, canReview, trust, pseudo, pendingReviews)
}

private const val DEFAULT_TRUST = 0.3

@Serializable
internal data class ReviewItemDto(
    @SerialName("version_id") val versionId: String,
    @SerialName("variant_id") val variantId: String,
    @SerialName("family_title") val familyTitle: String,
    @SerialName("version_number") val versionNumber: Int = 1,
    @SerialName("title") val title: String,
    @SerialName("content") val content: JsonElement? = null,
    @SerialName("image_path") val imagePath: String? = null,
    @SerialName("ai_score") val aiScore: Double? = null,
    @SerialName("approve_count") val approveCount: Int = 0,
    @SerialName("reject_count") val rejectCount: Int = 0
) {
    fun toDomain() = ReviewItem(
        versionId = UUID.fromString(versionId),
        variantId = UUID.fromString(variantId),
        familyTitle = familyTitle,
        versionNumber = versionNumber,
        title = title,
        content = publicContent(content, fallbackTitle = title),
        imagePath = imagePath,
        aiScore = aiScore,
        approveCount = approveCount,
        rejectCount = rejectCount
    )
}

@Serializable
internal data class AdminReportDto(
    @SerialName("variant_id") val variantId: String,
    @SerialName("family_id") val familyId: String,
    @SerialName("family_title") val familyTitle: String,
    @SerialName("title") val title: String,
    @SerialName("author_pseudo") val authorPseudo: String? = null,
    @SerialName("hidden") val hidden: Boolean = false,
    @SerialName("open_reports") val openReports: Int = 0,
    @SerialName("reasons") val reasons: List<String> = emptyList(),
    @SerialName("last_note") val lastNote: String? = null
) {
    fun toDomain() = AdminReport(
        variantId = UUID.fromString(variantId),
        familyId = UUID.fromString(familyId),
        familyTitle = familyTitle,
        title = title,
        authorPseudo = authorPseudo,
        hidden = hidden,
        openReports = openReports,
        reasons = reasons,
        lastNote = lastNote
    )
}

private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

private fun publicIngredient(item: JsonElement): PublicIngredient? = when (item) {
    is JsonObject -> item["name"].text()?.let { name ->
        PublicIngredient(
            group = item["group_name"].text(),
            quantity = item["quantity"].text()?.toDoubleOrNull(),
            quantityMax = item["quantity_max"].text()?.toDoubleOrNull(),
            unit = item["unit"].text(),
            name = name,
            note = item["note"].text()
        )
    }
    is JsonPrimitive -> item.text()?.let { PublicIngredient(null, null, null, null, it, null) }
    else -> null
}

private fun publicStep(item: JsonElement): PublicStep? = when (item) {
    is JsonObject -> item["text"].text()?.let { PublicStep(it, item["timer_seconds"].text()?.toIntOrNull()) }
    is JsonPrimitive -> item.text()?.let { PublicStep(it, null) }
    else -> null
}

/** Contenu figé d'une version (JSON écrit par community-publish), lu avec tolérance. */
internal fun publicContent(element: JsonElement?, fallbackTitle: String): PublicContent {
    val obj = element as? JsonObject ?: JsonObject(emptyMap())
    fun int(key: String): Int? = obj[key].text()?.toDoubleOrNull()?.toInt()
    fun strings(key: String): List<String> = (obj[key] as? JsonArray).orEmpty().mapNotNull { it.text() }
    return PublicContent(
        title = obj["title"].text() ?: fallbackTitle,
        description = obj["description"].text(),
        notes = obj["notes"].text(),
        servings = int("servings"),
        prepTimeMin = int("prep_time"),
        cookTimeMin = int("cook_time"),
        totalTimeMin = int("total_time"),
        difficulty = obj["difficulty"].text(),
        cuisine = obj["cuisine"].text(),
        tags = strings("tags"),
        dietFlags = strings("diet_flags"),
        language = obj["language"].text(),
        origin = obj["origin"].text(),
        sourceUrl = obj["source_url"].text(),
        sourceName = obj["source_name"].text(),
        ingredients = (obj["ingredients"] as? JsonArray).orEmpty().mapNotNull(::publicIngredient),
        steps = (obj["steps"] as? JsonArray).orEmpty().mapNotNull(::publicStep),
        thumbPath = obj["thumb_path"].text(),
        imageCredit = (obj["image_credit"] as? JsonObject)?.let { credit ->
            com.smartrecipes.shared.domain.model.ImageCredit(
                source = com.smartrecipes.shared.domain.model.ImageSource.FREE,
                author = credit["author"].text(),
                license = credit["license"].text(),
                url = credit["url"].text()
            )
        }
    )
}
