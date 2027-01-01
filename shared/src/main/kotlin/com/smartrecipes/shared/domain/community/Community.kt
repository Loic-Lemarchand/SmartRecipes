package com.smartrecipes.shared.domain.community

import com.smartrecipes.shared.domain.model.RecipeId
import java.time.Instant
import java.util.UUID

/** Statut d'une version publiée (community.md §3.2). */
enum class PublicationStatus {
    AI_REVIEW,
    AI_REJECTED,
    UNVERIFIED,
    VERIFIED,
    REJECTED,
    HIDDEN,
    SUPERSEDED,
    UNKNOWN;

    companion object {
        fun of(value: String?): PublicationStatus = entries.firstOrNull { it.name == value } ?: UNKNOWN
    }
}

/** Remarque de la revue IA, adressée à l'auteur (« Indiquez la quantité de farine. »). */
data class ReviewNote(val code: String, val message: String)

/** Limite de publication de l'utilisateur (paliers selon la confiance, community.md §3.1). */
data class PublishQuota(
    val allowed: Boolean,
    val maxCount: Int?,
    val used: Int,
    val windowHours: Int?,
    val unlimited: Boolean,
    /** Limite atteinte : quand une publication se libère. */
    val nextAt: Instant?
) {
    val remaining: Int? get() = if (unlimited) null else maxCount?.let { (it - used).coerceAtLeast(0) }
}

/** État de la publication d'une recette privée (null : jamais publiée). */
data class MyPublication(
    val variantId: UUID,
    val familyId: UUID,
    val familyTitle: String,
    val variantCount: Int,
    val hidden: Boolean,
    /** Numéro de la version vérifiée montrée à tous, s'il y en a une. */
    val currentNumber: Int?,
    val latestNumber: Int,
    val latestStatus: PublicationStatus,
    val aiScore: Double?,
    val notes: List<ReviewNote>,
    val submittedAt: Instant,
    val approveCount: Int,
    val rejectCount: Int,
    val ratingAvg: Double?,
    val ratingCount: Int,
    /** Date de modification de la recette privée au moment de la publication (horloge du téléphone). */
    val sourceUpdatedAt: Instant?
) {
    /** La recette a changé depuis la dernière version envoyée. */
    fun outdatedBy(recipeUpdatedAt: Instant): Boolean = recipeUpdatedAt.isAfter(sourceUpdatedAt ?: submittedAt)
}

/** Réponse de `community-publish`. */
data class PublishOutcome(
    val variantId: UUID,
    val versionId: UUID,
    val status: PublicationStatus,
    val aiScore: Double,
    val notes: List<ReviewNote>,
    val familyTitle: String,
    val familyIsNew: Boolean,
    val imageCopied: Boolean,
    val quota: PublishQuota
)

/** Une variante publique du plat d'une recette (sous-menu « Variantes »). */
data class FamilyVariant(
    val familyId: UUID,
    val familyTitle: String,
    val variantId: UUID,
    val title: String,
    /** Null : auteur supprimé. */
    val authorPseudo: String?,
    val verified: Boolean,
    val official: Boolean,
    val mine: Boolean,
    val ratingAvg: Double?,
    val ratingCount: Int,
    /** Chemins dans le bucket public `community-images`. */
    val imagePath: String?,
    val thumbPath: String?,
    val tags: List<String>,
    /** Variante d'un plat proche (même premier mot), et non du plat de la recette. */
    val related: Boolean = false
)

/** Erreurs de la communauté, traduites en message par l'app. */
sealed interface CommunityError {
    data object PseudoRequired : CommunityError

    /** Invité (sans compte) : publier, noter, vérifier, signaler demandent un compte. */
    data object AccountRequired : CommunityError
    data object PseudoInvalid : CommunityError
    data object PseudoReserved : CommunityError
    data object PseudoTaken : CommunityError

    /** La recette n'a pas pu être envoyée au serveur avant la publication. */
    data object NotSynced : CommunityError

    /** Il manque des ingrédients (3 au moins) ou des étapes (2 au moins). */
    data class ContentIncomplete(val missing: String?) : CommunityError
    data class PublishLimit(val retryAfterS: Int?) : CommunityError
    data object NotFound : CommunityError

    /** Noter avant d'avoir ajouté ou cuisiné la recette, relire sans en avoir le droit. */
    data object NotEligible : CommunityError
    data object OwnRecipe : CommunityError
    data object AlreadyReviewed : CommunityError

    /** La version n'est plus en attente (vérifiée, refusée ou remplacée entre-temps). */
    data object NotReviewable : CommunityError
    data object NotAdmin : CommunityError
    data object AiUnavailable : CommunityError
    data object Unauthorized : CommunityError
    data object Network : CommunityError
    data object Unknown : CommunityError
}

class CommunityException(val error: CommunityError) : Exception(error.toString())

/** Accès à la communauté (en ligne : rien n'est gardé dans la base locale, community.md §5). */
interface CommunityRepository {
    suspend fun myQuota(): PublishQuota

    suspend fun myPublication(recipeId: RecipeId): MyPublication?

    /**
     * Publie [recipeId] (ou une nouvelle version) : envoie d'abord les modifications en attente,
     * puis appelle `community-publish` avec [updatedAt] pour que le serveur publie bien cette version.
     */
    suspend fun publish(recipeId: RecipeId, updatedAt: Instant, forkedFromVariant: UUID? = null): PublishOutcome

    /**
     * Variantes publiques du plat de [recipeId], puis des plats proches ([FamilyVariant.related]).
     * [title] : titre actuel sur le téléphone (recette pas encore envoyée, ou renommée depuis).
     */
    suspend fun recipeVariants(recipeId: RecipeId, title: String? = null): List<FamilyVariant>

    /** Pseudo public (vérifié sur le serveur), recopié dans le profil local. */
    suspend fun setPseudo(pseudo: String): String

    /** URL publique d'une image de `community-images`. */
    fun publicImageUrl(path: String): String

    // --- Rechercher, Découvrir (C4, C5) ---

    suspend fun search(filters: SearchFilters, limit: Int = 30, offset: Int = 0): List<CommunityCard>

    /** Accueil de la recherche : catégories non vides, chacune avec ses meilleurs plats. */
    suspend fun browse(includeUnverified: Boolean, perCategory: Int = 10): List<CategoryRow>

    suspend fun discover(perSection: Int = 10): DiscoverFeed

    /** Fiche publique (compte une vue). */
    suspend fun variant(variantId: UUID): PublicRecipe

    suspend fun familyVariants(familyId: UUID): List<FamilyVariant>

    /** « Ajouter à mes recettes » : enregistre l'ajout et le lien avec la copie [recipeId]. */
    suspend fun save(variantId: UUID, recipeId: RecipeId): SavedCopy

    suspend fun rate(variantId: UUID, stars: Int): Rating

    /** Signale la variante ; vrai si elle est maintenant masquée. */
    suspend fun report(variantId: UUID, reason: ReportReason, note: String?): Boolean

    suspend fun me(): CommunityMe

    suspend fun reviewQueue(limit: Int = 10): List<ReviewItem>

    /** Avis sur une version en attente ; renvoie son nouveau statut. */
    suspend fun review(versionId: UUID, approve: Boolean, reasons: List<String>): PublicationStatus

    // --- Administrateur (C6) ---

    suspend fun adminReports(): List<AdminReport>

    suspend fun adminSetHidden(variantId: UUID, hidden: Boolean)

    suspend fun adminMoveVariant(variantId: UUID, familyTitle: String)
}

/** Filtres de la recherche (community.md §4) ; « Non vérifiées » désactivé par défaut. */
data class SearchFilters(
    val query: String? = null,
    val tag: String? = null,
    val maxMinutes: Int? = null,
    val difficulty: String? = null,
    val minStars: Double? = null,
    val includeUnverified: Boolean = false
) {
    val isEmpty: Boolean get() = query.isNullOrBlank() && tag == null && maxMinutes == null && difficulty == null &&
        minStars == null
}

/** Carte d'un plat dans les listes : sa meilleure variante et le nombre de variantes. */
data class CommunityCard(
    val familyId: UUID,
    val familyTitle: String,
    val variantCount: Int,
    val variantId: UUID,
    val title: String,
    val authorPseudo: String?,
    val verified: Boolean,
    val official: Boolean,
    val ratingAvg: Double?,
    val ratingCount: Int,
    val imagePath: String?,
    val thumbPath: String?,
    val tags: List<String>,
    val totalTimeMin: Int?,
    val difficulty: String?
)

data class CategoryRow(val key: String, val label: String, val tag: String, val cards: List<CommunityCard>)

data class DiscoverFeed(
    val forYou: List<CommunityCard>,
    val popularToday: List<CommunityCard>,
    val popularWeek: List<CommunityCard>,
    val newest: List<CommunityCard>
)

data class PublicIngredient(
    val group: String?,
    val quantity: Double?,
    val quantityMax: Double?,
    /** Code d'unité (« G ») ou unité libre (« pot »). */
    val unit: String?,
    val name: String,
    val note: String?
)

data class PublicStep(val text: String, val timerSeconds: Int?)

/** Contenu figé d'une version publique. */
data class PublicContent(
    val title: String,
    val description: String?,
    val servings: Int?,
    val prepTimeMin: Int?,
    val cookTimeMin: Int?,
    val totalTimeMin: Int?,
    val difficulty: String?,
    val cuisine: String?,
    val tags: List<String>,
    val dietFlags: List<String>,
    val language: String?,
    val origin: String?,
    val sourceUrl: String?,
    val sourceName: String?,
    val ingredients: List<PublicIngredient>,
    val steps: List<PublicStep>,
    val thumbPath: String?,
    /** Crédit de la photo libre (auteur, licence, lien), null pour une photo de l'auteur. */
    val imageCredit: com.smartrecipes.shared.domain.model.ImageCredit? = null,
    /** Notes de la recette (conseils, variantes), hors des étapes. */
    val notes: String? = null
)

/** Fiche publique d'une variante. */
data class PublicRecipe(
    val variantId: UUID,
    val familyId: UUID,
    val familyTitle: String,
    val variantCount: Int,
    val versionId: UUID,
    val versionNumber: Int,
    val status: PublicationStatus,
    val official: Boolean,
    val mine: Boolean,
    val content: PublicContent,
    val imagePath: String?,
    val authorPseudo: String?,
    val ratingAvg: Double?,
    val ratingCount: Int,
    val myStars: Int?,
    val saved: Boolean,
    val canRate: Boolean,
    val reported: Boolean,
    val publishedAt: Instant?
)

/** Contenu reçu à l'ajout, que l'app copie dans la bibliothèque privée. */
data class SavedCopy(val content: PublicContent, val imagePath: String?, val authorPseudo: String?)

data class Rating(val average: Double?, val count: Int)

enum class ReportReason { COPYRIGHT, INAPPROPRIATE, DANGEROUS, SPAM, OTHER }

data class CommunityMe(
    val isAdmin: Boolean,
    val canReview: Boolean,
    val trust: Double,
    val pseudo: String?,
    val pendingReviews: Int
)

/** Version à relire (« À vérifier ») ; l'auteur n'est pas montré. */
data class ReviewItem(
    val versionId: UUID,
    val variantId: UUID,
    val familyTitle: String,
    val versionNumber: Int,
    val title: String,
    val content: PublicContent,
    val imagePath: String?,
    val aiScore: Double?,
    val approveCount: Int,
    val rejectCount: Int
)

/** Variante signalée ou masquée (file de l'administrateur). */
data class AdminReport(
    val variantId: UUID,
    val familyId: UUID,
    val familyTitle: String,
    val title: String,
    val authorPseudo: String?,
    val hidden: Boolean,
    val openReports: Int,
    val reasons: List<String>,
    val lastNote: String?
)
