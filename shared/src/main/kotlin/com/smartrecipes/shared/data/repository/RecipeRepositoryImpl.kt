package com.smartrecipes.shared.data.repository

import com.smartrecipes.shared.data.local.dao.RecipeDao
import com.smartrecipes.shared.data.local.dao.RecipeFtsDao
import com.smartrecipes.shared.data.local.entity.RecipeFtsEntity
import com.smartrecipes.shared.data.local.entity.WriteOp
import com.smartrecipes.shared.data.mapping.RecipeMappers
import com.smartrecipes.shared.data.mapping.TimeMapping
import com.smartrecipes.shared.data.remote.dto.IngredientDto
import com.smartrecipes.shared.data.remote.dto.RecipeDto
import com.smartrecipes.shared.data.remote.dto.StepDto
import com.smartrecipes.shared.data.sync.LocalWriter
import com.smartrecipes.shared.data.sync.SyncTable
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.policy.RecipeBounds
import com.smartrecipes.shared.domain.repository.RecipeRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

/**
 * Implémentation Room + file d'écritures du dépôt des recettes (design §2.2, §7.2). Les lectures
 * exposent des Flow Room (affichage instantané depuis le cache) ; les écritures passent par
 * [LocalWriter] (transaction + pending_writes) et réécrivent l'index FTS.
 */
class RecipeRepositoryImpl(
    private val recipeDao: RecipeDao,
    private val ftsDao: RecipeFtsDao,
    private val localWriter: LocalWriter,
    private val json: Json = Json {
        encodeDefaults = true
        explicitNulls = true
    }
) : RecipeRepository {

    override fun observeRecipe(id: RecipeId): Flow<Recipe?> = recipeDao.observeById(id.toString()).map { entity ->
        if (entity == null) return@map null
        val ingredients = recipeDao.ingredientsOf(id.toString())
        val steps = recipeDao.stepsOf(id.toString())
        RecipeMappers.toDomain(entity, ingredients, steps)
    }

    /** Trois requêtes en tout (2026-12-21), au lieu de deux par recette à chaque changement. */
    override fun observeAll(): Flow<List<Recipe>> = recipeDao.observeAll().map { entities ->
        if (entities.isEmpty()) return@map emptyList()
        val ingredients = recipeDao.allIngredients().groupBy { it.recipeId }
        val steps = recipeDao.allSteps().groupBy { it.recipeId }
        entities.map { RecipeMappers.toDomain(it, ingredients[it.id].orEmpty(), steps[it.id].orEmpty()) }
    }

    /**
     * Enregistre la recette ET ses enfants (design §7.2) : la recette est enfilée avant ses
     * ingrédients et étapes (ordre parent → enfant) ; un enfant retiré part en tombstone. La
     * recette est d'abord ramenée dans les bornes de la base ([RecipeBounds]) : le serveur ne peut
     * plus la refuser.
     */
    override suspend fun save(recipe: Recipe) = write(RecipeBounds.clamp(recipe))

    private suspend fun write(recipe: Recipe) {
        localWriter.write {
            val entity = RecipeMappers.toEntity(recipe, updatedAt)
            recipeDao.upsert(entity)
            refreshFts(entity.id, entity.title, recipe)
            enqueue(SyncTable.RECIPES, entity.id, WriteOp.UPSERT, recipePayload(recipe, updatedAt))

            val ingredients = recipe.ingredients.map { RecipeMappers.toEntity(it, recipe, updatedAt) }
            val steps = recipe.steps.map { RecipeMappers.toEntity(it, recipe, updatedAt) }

            val keptIngredientIds = ingredients.map { it.id }.toSet()
            recipeDao.ingredientsOf(entity.id).filter { it.id !in keptIngredientIds }.forEach { removed ->
                recipeDao.deleteIngredient(removed.id)
                enqueue(SyncTable.INGREDIENTS, removed.id, WriteOp.UPSERT, deletePayload(removed.id, updatedAt))
            }
            val keptStepIds = steps.map { it.id }.toSet()
            recipeDao.stepsOf(entity.id).filter { it.id !in keptStepIds }.forEach { removed ->
                recipeDao.deleteStep(removed.id)
                enqueue(SyncTable.STEPS, removed.id, WriteOp.UPSERT, deletePayload(removed.id, updatedAt))
            }

            recipeDao.upsertIngredients(ingredients)
            ingredients.forEach {
                val dto = RecipeMappers.toDto(it, entity.createdAt)
                enqueue(
                    SyncTable.INGREDIENTS,
                    it.id,
                    WriteOp.UPSERT,
                    json.encodeToString(IngredientDto.serializer(), dto)
                )
            }
            recipeDao.upsertSteps(steps)
            steps.forEach {
                val dto = RecipeMappers.toDto(it, entity.createdAt)
                enqueue(SyncTable.STEPS, it.id, WriteOp.UPSERT, json.encodeToString(StepDto.serializer(), dto))
            }
        }
    }

    override suspend fun softDelete(id: RecipeId) {
        localWriter.write {
            // Suppression physique locale (tombstone poussé) + enfants + FTS.
            recipeDao.deleteIngredientsOf(id.toString())
            recipeDao.deleteStepsOf(id.toString())
            ftsDao.deleteMap(id.toString())
            recipeDao.deleteRecipe(id.toString())
            enqueue(
                SyncTable.RECIPES,
                id.toString(),
                WriteOp.UPSERT,
                deletePayload(id.toString(), updatedAt)
            )
        }
    }

    private suspend fun refreshFts(recipeId: String, title: String, recipe: Recipe) {
        val rowId = ftsDao.ensureRowId(recipeId)
        ftsDao.upsertFts(
            RecipeFtsEntity(
                rowId = rowId,
                title = title,
                ingredients = recipe.ingredients.joinToString(" ") { it.name },
                tags = recipe.tags.joinToString(" ")
            )
        )
    }

    private fun recipePayload(recipe: Recipe, updatedAtMillis: Long): String {
        val dto = RecipeDto(
            id = recipe.id.toString(),
            ownerId = recipe.ownerId.toString(),
            visibility = recipe.visibility.name,
            origin = recipe.origin.name,
            forkedFromId = recipe.forkedFromId?.toString(),
            sourceUrl = recipe.sourceUrl,
            sourceName = recipe.sourceName,
            title = recipe.title,
            description = recipe.description,
            notes = recipe.notes,
            servings = recipe.servings,
            prepTime = recipe.prepTimeMin,
            cookTime = recipe.cookTimeMin,
            totalTime = recipe.totalTimeMin,
            difficulty = recipe.difficulty?.name,
            cuisine = recipe.cuisine,
            imagePath = recipe.imagePath,
            thumbPath = recipe.thumbPath,
            imageCredit = recipe.imageCredit?.encode(),
            tags = recipe.tags,
            dietFlags = recipe.dietFlags.map { it.name },
            language = recipe.language,
            cookedCount = recipe.cookedCount,
            createdAt = TimeMapping.millisToIso(TimeMapping.instantToMillis(recipe.createdAt)),
            updatedAt = TimeMapping.millisToIso(updatedAtMillis)
        )
        return json.encodeToString(RecipeDto.serializer(), dto)
    }

    private fun deletePayload(id: String, updatedAtMillis: Long): String {
        // Payload minimal pour un tombstone : id, updated_at, deleted_at.
        return """{"id":"$id","updated_at":"${TimeMapping.millisToIso(updatedAtMillis)}",""" +
            """"deleted_at":"${TimeMapping.millisToIso(updatedAtMillis)}"}"""
    }
}
