package com.smartrecipes.shared.domain.model

import java.time.Instant

/**
 * Recette (modèle de domaine immuable, design §3.1). Les temps sont en minutes,
 * `timerSeconds` en secondes.
 */
data class Recipe(
    val id: RecipeId,
    val ownerId: UserId,
    val visibility: Visibility,
    val origin: Origin,
    val forkedFromId: RecipeId?,
    val sourceUrl: String?,
    val sourceName: String?,
    val title: String,
    val description: String?,
    val servings: Int?,
    val prepTimeMin: Int?,
    val cookTimeMin: Int?,
    val totalTimeMin: Int?,
    val difficulty: Difficulty?,
    val cuisine: String?,
    val imagePath: String?,
    val thumbPath: String?,
    val tags: List<String>,
    val dietFlags: Set<DietFlag>,
    val language: String?,
    val ingredients: List<Ingredient>,
    val steps: List<Step>,
    val cookedCount: Int,
    val createdAt: Instant,
    val updatedAt: Instant,
    /** Origine de la photo (crédit d'une photo libre, photo d'un site) ; null : inconnue (ancienne photo). */
    val imageCredit: ImageCredit? = null,
    /**
     * Conseils, astuces, variantes, conservation : hors des étapes, une ligne par note. Elles suivent la recette
     * (partage, export), contrairement à [UserRecipeState.personalNotes].
     */
    val notes: String? = null
)

/** Ingrédient d'une recette (design §3.1). `quantityMax` renseigné pour les plages (« 2 à 3 »). */
data class Ingredient(
    val id: IngredientId,
    val position: Int,
    val group: String?,
    val quantity: Double?,
    val quantityMax: Double?,
    val unit: UnitCode?,
    val name: String,
    val note: String?,
    val originalText: String?,
    val normalizedName: String? = null,
    /** Unité hors catalogue gardée telle quelle (« pot », « verre », « poignée »), si [unit] est nul. */
    val customUnit: String? = null
)

/** Étape d'une recette (design §3.1). `timerSeconds` détecté par TimerDetector si absent. */
data class Step(
    val id: StepId,
    val position: Int,
    val text: String,
    val timerSeconds: Int?
)

/** Provenance de la photo d'une recette (préparation de la publication, 2026-11-08). */
enum class ImageSource {
    /** Photo de l'utilisateur (appareil photo, galerie, partage). */
    OWN,

    /** Photo trouvée sur la page web importée : usage privé seulement, jamais publiée. */
    WEB,

    /** Photo libre (Openverse : CC0, domaine public ; Wikimedia Commons : aussi CC BY, BY-SA), créditée. */
    FREE,

    /** Illustration générée par l'IA, signalée comme telle. */
    AI
}

/** Crédit d'une photo : source, auteur et licence (photos libres), page d'origine. */
@kotlinx.serialization.Serializable
data class ImageCredit(
    val source: ImageSource,
    val author: String? = null,
    val license: String? = null,
    val url: String? = null
) {
    fun encode(): String = CODEC.encodeToString(serializer(), bounded())

    private fun bounded() = copy(
        author = author?.take(TEXT_MAX),
        license = license?.take(TEXT_MAX),
        url = url?.takeIf { it.length <= URL_MAX }
    )

    companion object {
        private const val TEXT_MAX = 120
        private const val URL_MAX = 600
        private val CODEC = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

        fun decode(raw: String?): ImageCredit? = raw?.takeIf { it.isNotBlank() }?.let {
            runCatching {
                CODEC.decodeFromString(
                    serializer(),
                    it
                )
            }.getOrNull()
        }
    }
}
