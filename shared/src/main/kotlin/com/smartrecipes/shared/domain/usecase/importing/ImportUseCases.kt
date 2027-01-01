package com.smartrecipes.shared.domain.usecase.importing

import com.smartrecipes.shared.domain.model.ImportDraft
import com.smartrecipes.shared.domain.model.ImportReading
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.normalization.TagVocabulary
import com.smartrecipes.shared.domain.repository.ImportRepository
import com.smartrecipes.shared.domain.repository.RecipeRepository

/**
 * Recette analysée sur l'appareil, relue par l'IA ([ai]) : titre, ingrédients et étapes de l'IA,
 * ainsi que sa description, ses notes, ses personnes, ses temps et sa langue quand elle les donne ; photo,
 * visibilité, source et historique gardés ; difficulté et cuisine complétées seulement si elles
 * manquent ; étiquettes et régimes ajoutés sans rien retirer. Le titre lu sur le téléphone est
 * souvent faux (première ligne du texte) : celui de l'IA le remplace (demandé le 2026-12-03).
 */
fun Recipe.withAiReading(ai: Recipe): Recipe = copy(
    title = ai.title.trim().ifBlank { title },
    description = ai.description ?: description,
    notes = ai.notes ?: notes,
    servings = ai.servings ?: servings,
    prepTimeMin = ai.prepTimeMin ?: prepTimeMin,
    cookTimeMin = ai.cookTimeMin ?: cookTimeMin,
    totalTimeMin = ai.totalTimeMin ?: totalTimeMin,
    difficulty = difficulty ?: ai.difficulty,
    cuisine = cuisine ?: ai.cuisine,
    language = ai.language ?: language,
    tags = TagVocabulary.clean(tags + ai.tags),
    dietFlags = dietFlags + ai.dietFlags,
    ingredients = ai.ingredients,
    steps = ai.steps
)

/** Lance l'import d'une recette depuis un texte collé (design §10.1, §10.2). */
class StartTextImport(private val repository: ImportRepository) {
    suspend operator fun invoke(text: String, only: String? = null): ImportReading = repository.parseText(text, only)
}

/**
 * Premier essai des imports gratuits (2026-11-09) : analyse sur l'appareil, sans IA ni quota ;
 * null si elle n'est pas assez complète.
 */
class StartLocalTextImport(private val repository: ImportRepository) {
    suspend operator fun invoke(text: String, only: String? = null): ImportReading? =
        repository.parseTextLocally(text, only)
}

/** « Améliorer avec l'IA » : relit par l'IA le texte d'une recette analysée sur l'appareil. */
class ReanalyzeWithAi(private val repository: ImportRepository) {
    suspend operator fun invoke(text: String): ImportDraft = repository.parseTextWithAi(text)
}

/** Lance l'import d'une recette depuis une URL (design §10.1, §10.2). */
class StartUrlImport(private val repository: ImportRepository) {
    suspend operator fun invoke(url: String, only: String? = null): ImportReading = repository.parseUrl(url, only)
}

/** Lance l'import d'une recette depuis des photos ou captures d'écran JPEG (design §10.1). */
class StartImageImport(private val repository: ImportRepository) {
    suspend operator fun invoke(jpegs: List<ByteArray>, only: String? = null): ImportReading =
        repository.parseImages(jpegs, only)
}

/** Recette inventée avec les ingrédients disponibles (« Mon frigo »), mode IA avancée. */
class StartGeneratedRecipe(private val repository: ImportRepository) {
    suspend operator fun invoke(ingredients: List<String>, servings: Int): ImportDraft =
        repository.generateFromIngredients(ingredients, servings)
}

/** Enregistre une recette importée (origine IMPORTED, visibilité PRIVATE), design §10.3. */
class SaveImportedRecipe(private val repository: RecipeRepository) {
    suspend operator fun invoke(recipe: Recipe) = repository.save(recipe)
}
