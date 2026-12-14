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

/** Recettes de chaque collection, pour les compteurs et le contenu (design §11.4). */
class ObserveCollectionMemberships(private val repository: CollectionRepository) {
    operator fun invoke(): Flow<Map<CollectionId, List<RecipeId>>> = repository.observeMemberships()
}

/** Crée une collection manuelle ; nom ramené à 1–60 caractères (contrainte serveur). */
class CreateCollection(private val repository: CollectionRepository) {
    suspend operator fun invoke(name: String, emoji: String?): RecipeCollection? {
        val clean = name.trim().take(MAX_NAME)
        if (clean.isEmpty()) return null
        return repository.create(clean, emoji?.takeIf { it.isNotBlank() }, color = null)
    }

    companion object {
        const val MAX_NAME = 60
    }
}

/** Renomme une collection (ou change son emoji). */
class RenameCollection(private val repository: CollectionRepository) {
    suspend operator fun invoke(collection: RecipeCollection, name: String, emoji: String?) {
        val clean = name.trim().take(CreateCollection.MAX_NAME)
        if (clean.isEmpty()) return
        repository.save(collection.copy(name = clean, emoji = emoji?.takeIf { it.isNotBlank() }))
    }
}

/** Supprime une collection ; les recettes sont conservées (design §11.4). */
class DeleteCollection(private val repository: CollectionRepository) {
    suspend operator fun invoke(id: CollectionId) = repository.softDelete(id)
}

/**
 * S32 : crée une collection et y range des recettes d'un coup (copie ponctuelle : depuis une
 * étiquette ou le filtre de la bibliothèque). Null si la collection n'a pas pu être créée (nom vide,
 * personne de connecté).
 */
class CreateCollectionWithRecipes(
    private val createCollection: CreateCollection,
    private val addRecipe: AddRecipeToCollection
) {
    suspend operator fun invoke(name: String, recipeIds: List<RecipeId>): RecipeCollection? {
        val collection = createCollection(name, emoji = null) ?: return null
        recipeIds.distinct().forEach { addRecipe(collection.id, it) }
        return collection
    }
}
