package com.smartrecipes.shared.domain.usecase.collection

import com.smartrecipes.shared.domain.model.CollectionId
import com.smartrecipes.shared.domain.model.RecipeCollection
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.repository.CollectionRepository
import kotlinx.coroutines.flow.Flow

/** Observe les collections de l'utilisateur (design §11.4). */
class ObserveCollections(private val repository: CollectionRepository) {
    operator fun invoke(): Flow<List<RecipeCollection>> = repository.observeAll()
}

/** Crée ou met à jour une collection (design §11.4). */
class SaveCollection(private val repository: CollectionRepository) {
    suspend operator fun invoke(collection: RecipeCollection) = repository.save(collection)
}

/** Ajoute une recette à une collection (id déterministe, ré-ajout idempotent), design §11.4. */
class AddRecipeToCollection(private val repository: CollectionRepository) {
    suspend operator fun invoke(collectionId: CollectionId, recipeId: RecipeId) =
        repository.addRecipe(collectionId, recipeId)
}

/** Retire une recette d'une collection (soft delete du lien), design §11.4. */
class RemoveRecipeFromCollection(private val repository: CollectionRepository) {
    suspend operator fun invoke(collectionId: CollectionId, recipeId: RecipeId) =
        repository.removeRecipe(collectionId, recipeId)
}
