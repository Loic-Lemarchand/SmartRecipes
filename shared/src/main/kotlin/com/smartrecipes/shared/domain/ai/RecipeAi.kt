package com.smartrecipes.shared.domain.ai

import com.smartrecipes.shared.domain.model.DietFlag
import com.smartrecipes.shared.domain.model.Difficulty
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.normalization.TagVocabulary

/** Étiquettes, régimes, cuisine et difficulté proposés par l'IA pour une recette. */
data class RecipeEnrichment(
    val tags: List<String>,
    val dietFlags: Set<DietFlag>,
    val cuisine: String?,
    val difficulty: Difficulty?
)

/** Valeurs nutritionnelles estimées, par personne. */
data class NutritionEstimate(
    val servings: Int,
    val kcal: Int,
    val proteinG: Int,
    val carbsG: Int,
    val fatG: Int,
    val fiberG: Int,
    val confidence: Double,
    val note: String?
)

/** Aliment reconnu sur une photo ; [sure] faux s'il est mal visible ou deviné (à vérifier). */
data class PantryFinding(val name: String, val sure: Boolean)

/** Image produite par l'IA : octets et type MIME, ou dessin [svg] (repli du modèle texte). */
class GeneratedImage(val bytes: ByteArray?, val mime: String?, val svg: String? = null)

/**
 * Fonctions IA lourdes du mode IA avancée (Edge Function `recipe-ai`). Chaque appel consomme une
 * unité du quota IA ; un échec lève `ImportException` avec l'erreur mappée.
 */
interface RecipeAi {
    /** Dessin simple, façon logo, pour une recette sans photo. */
    suspend fun illustrate(recipe: Recipe): GeneratedImage

    /**
     * Réponse courte de l'assistant du mode cuisine et gestes proposés (minuteurs) ; [history] :
     * échanges précédents de la conversation, du plus ancien au plus récent.
     */
    suspend fun ask(
        recipe: Recipe,
        question: String,
        stepIndex: Int?,
        history: List<AssistantExchange> = emptyList()
    ): AssistantReply

    /**
     * Atelier de la recette : avis de l'IA sur [recipe] ou changements proposés en réponse à
     * [message] ; rien n'est appliqué ([RecipeRevisions.apply]).
     */
    suspend fun revise(
        recipe: Recipe,
        message: String,
        history: List<AssistantExchange> = emptyList()
    ): RecipeRevision

    /** Étiquettes (filtres de la bibliothèque), régimes, cuisine ; [knownTags] : déjà employées, à reprendre. */
    suspend fun enrich(recipe: Recipe, knownTags: List<String> = emptyList()): RecipeEnrichment

    suspend fun nutrition(recipe: Recipe): NutritionEstimate

    /** Aliments vus sur des photos du frigo ou des placards (JPEG), sans doublon. */
    suspend fun scanPantry(jpegs: List<ByteArray>): List<PantryFinding>

    /**
     * Requêtes anglaises (de la plus précise à la plus générale) pour chercher une photo libre de
     * droits du plat : le catalogue Openverse est indexé en anglais.
     */
    suspend fun imageKeywords(recipe: Recipe): List<String>
}

/**
 * Applique une proposition d'étiquettes à une recette sans rien perdre : étiquettes ajoutées à
 * celles existantes, régimes ajoutés, cuisine et difficulté seulement si absentes.
 */
fun Recipe.withEnrichment(enrichment: RecipeEnrichment): Recipe = copy(
    tags = TagVocabulary.clean(tags + enrichment.tags),
    dietFlags = dietFlags + enrichment.dietFlags,
    cuisine = cuisine ?: enrichment.cuisine,
    difficulty = difficulty ?: enrichment.difficulty
)

/**
 * Retire d'une recette ce qu'une proposition de l'IA y a ajouté (« Annuler ») : [before] et [after],
 * la recette avant et après l'ajout. Ce qui a été modifié depuis est gardé.
 */
fun Recipe.withoutEnrichment(before: Recipe, after: Recipe): Recipe {
    val added = after.tags.filterNot { TagVocabulary.has(before.tags, it) }
    return copy(
        tags = tags.filterNot { TagVocabulary.has(added, it) },
        dietFlags = dietFlags - (after.dietFlags - before.dietFlags),
        cuisine = if (cuisine == after.cuisine) before.cuisine else cuisine,
        difficulty = if (difficulty == after.difficulty) before.difficulty else difficulty
    )
}
