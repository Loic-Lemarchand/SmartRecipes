package com.smartrecipes.shared.domain.usecase.importing

import com.smartrecipes.shared.domain.model.ImportDraft
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.repository.ImportRepository
import com.smartrecipes.shared.domain.repository.RecipeRepository

/** Lance l'import d'une recette depuis un texte collé (design §10.1, §10.2). */
class StartTextImport(private val repository: ImportRepository) {
    suspend operator fun invoke(text: String): ImportDraft = repository.parseText(text)
}

/** Lance l'import d'une recette depuis une URL (design §10.1, §10.2). */
class StartUrlImport(private val repository: ImportRepository) {
    suspend operator fun invoke(url: String): ImportDraft = repository.parseUrl(url)
}

/** Lance l'import d'une recette depuis des photos ou captures d'écran JPEG (design §10.1). */
class StartImageImport(private val repository: ImportRepository) {
    suspend operator fun invoke(jpegs: List<ByteArray>): ImportDraft = repository.parseImages(jpegs)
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
