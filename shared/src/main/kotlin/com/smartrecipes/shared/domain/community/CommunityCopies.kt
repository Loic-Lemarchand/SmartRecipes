package com.smartrecipes.shared.domain.community

import com.smartrecipes.shared.domain.model.DietFlag
import com.smartrecipes.shared.domain.model.Difficulty
import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.model.Step
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.model.UserId
import com.smartrecipes.shared.domain.model.Visibility
import java.time.Instant
import java.util.UUID

/**
 * « Ajouter à mes recettes » (community.md §3.4) : copie privée (`origin = FORKED`) d'une version
 * publique, avec la mention « D'après @pseudo » (et la source d'origine d'une recette importée).
 * La photo est copiée à part (bucket privé). Pur et testable.
 */
object CommunityCopies {

    private const val MAX_SOURCE_NAME = 200

    fun attribution(authorPseudo: String?, originalSource: String?): String {
        val texts = com.smartrecipes.shared.i18n.ContentDefaults.current
        val author = authorPseudo?.let(texts.fromAuthor) ?: texts.fromCommunity
        return listOfNotNull(
            author,
            originalSource?.takeIf { it.isNotBlank() }
        ).joinToString(" · ").take(MAX_SOURCE_NAME)
    }

    fun toPrivateRecipe(
        copy: SavedCopy,
        recipeId: RecipeId,
        ownerId: UserId,
        now: Instant,
        newId: () -> UUID = UUID::randomUUID
    ): Recipe {
        val c = copy.content
        return Recipe(
            id = recipeId,
            ownerId = ownerId,
            visibility = Visibility.PRIVATE,
            origin = Origin.FORKED,
            forkedFromId = null,
            sourceUrl = c.sourceUrl,
            sourceName = attribution(copy.authorPseudo, c.sourceName),
            title = c.title.trim(),
            description = c.description,
            servings = c.servings,
            prepTimeMin = c.prepTimeMin,
            cookTimeMin = c.cookTimeMin,
            totalTimeMin = c.totalTimeMin,
            difficulty = c.difficulty?.let { runCatching { Difficulty.valueOf(it) }.getOrNull() },
            cuisine = c.cuisine,
            imagePath = null,
            thumbPath = null,
            tags = c.tags,
            dietFlags = c.dietFlags.mapNotNull { runCatching { DietFlag.valueOf(it) }.getOrNull() }.toSet(),
            language = c.language,
            ingredients = c.ingredients.mapIndexed { index, i ->
                val code = i.unit?.let { runCatching { UnitCode.valueOf(it) }.getOrNull() }
                Ingredient(
                    id = newId(),
                    position = index,
                    group = i.group,
                    quantity = i.quantity,
                    quantityMax = i.quantityMax,
                    unit = code,
                    name = i.name,
                    note = i.note,
                    originalText = null,
                    customUnit = i.unit?.takeIf { code == null && it.isNotBlank() }
                )
            },
            steps = c.steps.mapIndexed { index, s -> Step(newId(), index, s.text, s.timerSeconds) },
            cookedCount = 0,
            createdAt = now,
            updatedAt = now
        )
    }
}
