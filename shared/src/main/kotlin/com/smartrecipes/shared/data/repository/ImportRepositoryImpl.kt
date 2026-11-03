package com.smartrecipes.shared.data.repository

import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.data.local.dao.RecipeDao
import com.smartrecipes.shared.data.mapping.ParsedRecipeMapper
import com.smartrecipes.shared.data.remote.FunctionsDataSource
import com.smartrecipes.shared.data.remote.dto.ParseRequestDto
import com.smartrecipes.shared.domain.model.ImportDraft
import com.smartrecipes.shared.domain.model.ImportError
import com.smartrecipes.shared.domain.model.ImportException
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.ParsedRecipe
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.model.UnitSystem
import com.smartrecipes.shared.domain.model.Visibility
import com.smartrecipes.shared.domain.normalization.RecipeNormalizer
import com.smartrecipes.shared.domain.normalization.TitleSimilarity
import com.smartrecipes.shared.domain.normalization.UrlNormalizer
import com.smartrecipes.shared.domain.repository.ImportRepository
import java.time.Instant
import java.util.UUID

/**
 * Pipeline d'import (design §10.1, §10.2) : appel de parse-recipe, normalisation sur l'appareil,
 * construction d'une recette IMPORTED/PRIVATE et détection de doublons (même URL normalisée ou
 * titre très proche).
 */
class ImportRepositoryImpl(
    private val functions: FunctionsDataSource,
    private val recipeDao: RecipeDao,
    private val currentUser: CurrentUserProvider,
    private val unitSystem: () -> UnitSystem = { UnitSystem.METRIC },
    private val locale: () -> String = { "fr" },
    private val now: () -> Instant = { Instant.now() },
    private val idProvider: () -> UUID = { UUID.randomUUID() },
) : ImportRepository {

    override suspend fun parseText(text: String): ImportDraft {
        val dto = functions.parseRecipe(
            ParseRequestDto(kind = "TEXT", text = text, locale = locale(), unitSystem = unitSystem().name),
        )
        return toDraft(ParsedRecipeMapper.toDomain(dto.recipe))
    }

    override suspend fun parseUrl(url: String): ImportDraft {
        val dto = functions.parseRecipe(
            ParseRequestDto(kind = "URL", url = url, locale = locale(), unitSystem = unitSystem().name),
        )
        return toDraft(ParsedRecipeMapper.toDomain(dto.recipe))
    }

    private suspend fun toDraft(parsed: ParsedRecipe): ImportDraft {
        val ownerId = currentUser.currentUserId() ?: throw ImportException(ImportError.Unauthorized)
        val content = RecipeNormalizer.normalize(parsed, unitSystem(), idProvider)
        val recipeId = idProvider()
        val timestamp = now()

        val recipe = Recipe(
            id = recipeId,
            ownerId = ownerId,
            visibility = Visibility.PRIVATE,
            origin = Origin.IMPORTED,
            forkedFromId = null,
            sourceUrl = parsed.sourceUrl,
            sourceName = parsed.sourceName,
            title = content.title,
            description = parsed.description,
            servings = parsed.servings,
            prepTimeMin = parsed.prepTimeMin,
            cookTimeMin = parsed.cookTimeMin,
            totalTimeMin = parsed.totalTimeMin,
            difficulty = parsed.difficulty,
            cuisine = parsed.cuisine,
            imagePath = null,
            thumbPath = null,
            tags = content.tags,
            dietFlags = emptySet(),
            language = parsed.language,
            ingredients = content.ingredients,
            steps = content.steps,
            cookedCount = 0,
            createdAt = timestamp,
            updatedAt = timestamp,
        )

        val duplicate = findDuplicate(parsed.sourceUrl, content.title)
        return ImportDraft(recipe = recipe, confidence = parsed.confidence, duplicateOfId = duplicate)
    }

    /** Doublon = même URL source normalisée, sinon titre très proche (Jaro-Winkler ≥ 0,85). */
    private suspend fun findDuplicate(sourceUrl: String?, title: String): RecipeId? {
        val existing = recipeDao.observeAllOnce()
        val normalizedUrl = sourceUrl?.let { UrlNormalizer.normalize(it) }
        if (normalizedUrl != null) {
            existing.firstOrNull { it.sourceUrlNormalized == normalizedUrl }?.let {
                return UUID.fromString(it.id)
            }
        }
        if (title.isNotBlank()) {
            existing.firstOrNull { TitleSimilarity.similarity(it.title, title) >= DUPLICATE_THRESHOLD }
                ?.let { return UUID.fromString(it.id) }
        }
        return null
    }

    companion object {
        const val DUPLICATE_THRESHOLD = 0.85
    }
}
