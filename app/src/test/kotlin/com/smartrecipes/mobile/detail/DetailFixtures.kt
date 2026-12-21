package com.smartrecipes.mobile.detail

import com.smartrecipes.shared.domain.model.DietFlag
import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.Step
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.model.Visibility
import java.time.Instant
import java.util.UUID

/** Recette des tests de la fiche : contient du gluten et des œufs. */
internal fun detailRecipe(tags: List<String> = emptyList(), diets: Set<DietFlag> = emptySet()) = Recipe(
    id = UUID(0, 1), ownerId = UUID(0, 2), visibility = Visibility.PRIVATE, origin = Origin.CREATED,
    forkedFromId = null, sourceUrl = null, sourceName = "Marmiton", title = "Tarte aux pommes de mamie",
    description = "Une tarte fondante, à servir tiède.", servings = 4, prepTimeMin = 20, cookTimeMin = 35,
    totalTimeMin = null, difficulty = null, cuisine = null, imagePath = null, thumbPath = null,
    tags = tags, dietFlags = diets, language = "fr",
    ingredients = listOf(
        Ingredient(UUID(0, 3), 0, null, 250.0, null, UnitCode.G, "farine de blé", null, null),
        Ingredient(UUID(0, 4), 1, null, 3.0, null, null, "œufs", null, null)
    ),
    steps = listOf(Step(UUID(0, 5), 0, "Mélanger puis cuire.", null)),
    cookedCount = 3, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH
)
