package com.smartrecipes.shared.domain.usecase.cooking

import com.smartrecipes.shared.domain.model.IngredientId
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.model.UserRecipeState
import com.smartrecipes.shared.domain.repository.UserStateRepository
import kotlinx.coroutines.flow.Flow

/** Marque une recette comme réalisée (insère un cook_event + last_cooked_at), design §11.3. */
class MarkCooked(private val repository: UserStateRepository) {
    suspend operator fun invoke(recipeId: RecipeId) = repository.markCooked(recipeId)
}

/**
 * Met à jour la progression en mode cuisine (design §12.1). L'anti-rebond de 2 s est géré côté
 * ViewModel ; ce use case écrit l'état au moment où il est appelé.
 */
class UpdateCookingProgress(private val repository: UserStateRepository) {
    suspend operator fun invoke(recipeId: RecipeId, active: Boolean, step: Int?, servings: Int?) {
        require(step == null || step >= 0) { "L'étape doit être positive." }
        repository.setCookingProgress(recipeId, active, step, servings)
    }
}

/** Démarre le mode cuisine « en cours » (envoyé au cloud → repris par la montre), design §12.1. */
class StartCookingOnWatch(private val repository: UserStateRepository) {
    suspend operator fun invoke(recipeId: RecipeId, step: Int, servings: Int?) =
        repository.setCookingProgress(recipeId, active = true, step = step, servings = servings)
}

/** Coche/décoche les ingrédients préparés (design §12.1). */
class ToggleIngredientChecked(private val repository: UserStateRepository) {
    suspend operator fun invoke(recipeId: RecipeId, checked: List<IngredientId>) =
        repository.setCheckedIngredients(recipeId, checked)
}

/** État personnel d'une recette (progression de cuisson, favori…), design §11.3, §12.1. */
class ObserveRecipeState(private val repository: UserStateRepository) {
    operator fun invoke(recipeId: RecipeId): Flow<UserRecipeState?> = repository.observe(recipeId)
}
