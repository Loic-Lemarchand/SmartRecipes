package com.smartrecipes.wear.ui

import com.smartrecipes.shared.domain.model.Aisle
import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.RecipeCollection
import com.smartrecipes.shared.domain.model.ShoppingItem
import com.smartrecipes.shared.domain.model.Step
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.model.UserRecipeState
import com.smartrecipes.shared.domain.model.Visibility
import java.time.Instant
import java.util.UUID

/** Données d'exemple des tests de la montre. */
object WatchFixtures {
    private val owner = UUID.fromString("00000000-0000-0000-0000-0000000000ff")

    fun id(n: Int): UUID = UUID.fromString("00000000-0000-0000-0000-%012d".format(n))

    private fun ingredient(n: Int, name: String, quantity: Double?, unit: UnitCode?) = Ingredient(
        id = id(1_000 + n),
        position = n,
        group = null,
        quantity = quantity,
        quantityMax = null,
        unit = unit,
        name = name,
        note = null,
        originalText = null
    )

    fun recipe(n: Int, title: String, minutes: Int = 45, ingredients: List<Ingredient>, steps: List<String>) = Recipe(
        id = id(n),
        ownerId = owner,
        visibility = Visibility.PRIVATE,
        origin = Origin.CREATED,
        forkedFromId = null,
        sourceUrl = null,
        sourceName = null,
        title = title,
        description = null,
        servings = 4,
        prepTimeMin = null,
        cookTimeMin = null,
        totalTimeMin = minutes,
        difficulty = null,
        cuisine = null,
        imagePath = null,
        thumbPath = null,
        tags = emptyList(),
        dietFlags = emptySet(),
        language = "fr",
        ingredients = ingredients,
        steps = steps.mapIndexed { index, text -> Step(id(n * 100 + index), index, text, null) },
        cookedCount = 0,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH
    )

    val crepes = recipe(
        1,
        "Crêpes de la Chandeleur",
        minutes = 50,
        ingredients = listOf(
            ingredient(1, "farine", 250.0, UnitCode.G),
            ingredient(2, "lait", 500.0, UnitCode.ML),
            ingredient(3, "beurre", 50.0, UnitCode.G)
        ),
        steps = listOf(
            "Faire fondre le beurre à feu doux.",
            "Verser le lait sur la farine en fouettant, puis laisser reposer 30 minutes.",
            "Cuire chaque crêpe une minute par face dans une poêle bien chaude."
        )
    )

    private val simple = listOf("Tout mélanger.", "Servir.")
    val recipes = listOf(
        crepes,
        recipe(2, "Bœuf bourguignon", 180, listOf(ingredient(4, "carottes", 3.0, null)), simple),
        recipe(3, "Gratin dauphinois", 75, listOf(ingredient(5, "pommes de terre", 1.0, UnitCode.KG)), simple),
        recipe(4, "Velouté de potimarron", 35, listOf(ingredient(6, "crème", 20.0, UnitCode.CL)), simple)
    )

    fun state(recipe: Recipe, favorite: Boolean = false, cookedAt: Instant? = null, step: Int? = null) =
        UserRecipeState(
            id = UUID.randomUUID(),
            ownerId = owner,
            recipeId = recipe.id,
            isFavorite = favorite,
            personalRating = null,
            personalNotes = null,
            lastCookedAt = cookedAt,
            cookingActive = step != null,
            cookingStep = step,
            cookingServings = null,
            checkedIngredientIds = emptyList(),
            updatedAt = Instant.now()
        )

    fun collection(n: Int, name: String, position: Double) = RecipeCollection(
        id = id(n),
        ownerId = owner,
        name = name,
        emoji = null,
        color = null,
        coverRecipeId = null,
        position = position,
        smartFilter = null,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH
    )

    private fun item(n: Int, name: String, aisle: Aisle, checked: Boolean = false) = ShoppingItem(
        id = id(2_000 + n),
        listId = id(3_000),
        ownerId = owner,
        name = name,
        normalizedName = name,
        quantity = null,
        unit = null,
        aisle = aisle,
        isChecked = checked,
        isManual = true,
        inPantry = false,
        note = null,
        sourceRecipeIds = emptyList(),
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH
    )

    val shopping = listOf(
        item(1, "Carottes", Aisle.PRODUCE),
        item(2, "Potimarron", Aisle.PRODUCE),
        item(3, "Beurre demi-sel", Aisle.DAIRY),
        item(4, "Farine", Aisle.GROCERY, checked = true)
    )
}
