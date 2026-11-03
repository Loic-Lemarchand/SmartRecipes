package com.smartrecipes.shared.domain.usecase.recipe

import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.repository.RecipeRepository
import com.smartrecipes.shared.domain.repository.UserStateRepository
import kotlinx.coroutines.flow.Flow

/** Observe une recette par son identifiant (design §11.5). */
class ObserveRecipe(private val repository: RecipeRepository) {
    operator fun invoke(id: RecipeId): Flow<Recipe?> = repository.observeRecipe(id)
}

/** Crée ou met à jour une recette (origine inchangée à l'édition), design §10.5. */
class SaveRecipe(private val repository: RecipeRepository) {
    suspend operator fun invoke(recipe: Recipe) = repository.save(recipe)
}

/** Supprime (soft delete) une recette. */
class DeleteRecipe(private val repository: RecipeRepository) {
    suspend operator fun invoke(id: RecipeId) = repository.softDelete(id)
}

/** Bascule le statut favori d'une recette (design §11.3). */
class ToggleFavorite(private val repository: UserStateRepository) {
    suspend operator fun invoke(recipeId: RecipeId, favorite: Boolean) =
        repository.setFavorite(recipeId, favorite)
}

/** Enregistre la note personnelle (1..5 ou null), design §11.3. */
class SetPersonalRating(private val repository: UserStateRepository) {
    suspend operator fun invoke(recipeId: RecipeId, rating: Int?) =
        repository.setPersonalRating(recipeId, rating)
}

/** Enregistre les notes personnelles libres (design §11.3). */
class SetPersonalNotes(private val repository: UserStateRepository) {
    suspend operator fun invoke(recipeId: RecipeId, notes: String?) =
        repository.setPersonalNotes(recipeId, notes)
}

/**
 * Crée une recette manuelle (design §10.5, EX-07). Force `origin = CREATED` et
 * `visibility = PRIVATE` quelles que soient les valeurs du brouillon fourni.
 */
class CreateManualRecipe(private val repository: RecipeRepository) {
    suspend operator fun invoke(recipe: Recipe): Recipe {
        val created = recipe.copy(
            origin = com.smartrecipes.shared.domain.model.Origin.CREATED,
            visibility = com.smartrecipes.shared.domain.model.Visibility.PRIVATE,
        )
        repository.save(created)
        return created
    }
}

/**
 * Édite une recette existante (design §10.5, EX-43). L'`origin` d'une recette n'est JAMAIS modifié
 * par une édition : la valeur d'origine ([existingOrigin]) est toujours conservée. La visibilité
 * reste PRIVATE en V1.
 */
class EditRecipe(private val repository: RecipeRepository) {
    suspend operator fun invoke(
        edited: Recipe,
        existingOrigin: com.smartrecipes.shared.domain.model.Origin,
    ): Recipe {
        val preserved = edited.copy(
            origin = existingOrigin,
            visibility = com.smartrecipes.shared.domain.model.Visibility.PRIVATE,
        )
        repository.save(preserved)
        return preserved
    }
}
