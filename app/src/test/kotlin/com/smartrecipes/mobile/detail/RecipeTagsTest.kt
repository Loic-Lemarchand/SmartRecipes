package com.smartrecipes.mobile.detail

import com.smartrecipes.shared.domain.ai.RecipeEnrichment
import com.smartrecipes.shared.domain.ai.withEnrichment
import com.smartrecipes.shared.domain.ai.withoutEnrichment
import com.smartrecipes.shared.domain.model.DietFlag
import com.smartrecipes.shared.domain.model.Difficulty
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test

/** Étiquettes et nutrition de la fiche (refonte du 2026-12-21). */
class RecipeTagsTest {

    private val names = mapOf(DietFlag.VEGETARIAN to "Végétarien", DietFlag.GLUTEN_FREE to "Sans gluten")
    private fun name(flag: DietFlag) = names[flag] ?: flag.name

    @Test
    fun `un regime deja en etiquette n a qu une puce`() {
        val recipe = detailRecipe(tags = listOf("végétarien", "rapide"), diets = setOf(DietFlag.VEGETARIAN))
        assertEquals(listOf("végétarien", "rapide"), tagChips(recipe, ::name).map { it.text })
    }

    @Test
    fun `un regime contredit par un ingredient n est pas montre`() {
        // La recette contient de la farine de blé.
        val recipe = detailRecipe(diets = setOf(DietFlag.VEGETARIAN, DietFlag.GLUTEN_FREE))
        assertEquals(listOf(TagChip("Végétarien", diet = true)), tagChips(recipe, ::name))
    }

    @Test
    fun `liste repliee apres cinq puces, jamais pour une seule`() {
        assertEquals(3, collapsedCount(3))
        assertEquals(6, collapsedCount(6))
        assertEquals(5, collapsedCount(7))
    }

    @Test
    fun `annuler retire les ajouts de l IA et garde le reste`() {
        val before = detailRecipe(tags = listOf("Dessert"))
        val after = before.withEnrichment(
            RecipeEnrichment(listOf("dessert", "goûter"), setOf(DietFlag.VEGETARIAN), "française", Difficulty.EASY)
        )
        assertEquals(2, TagsChange(before, after).shownCount(::name))

        val editedSince = after.copy(tags = after.tags + "mamie")
        val undone = editedSince.withoutEnrichment(before, after)
        assertEquals(listOf("dessert", "mamie"), undone.tags)
        assertEquals(emptySet<DietFlag>(), undone.dietFlags)
        assertEquals(before.cuisine, undone.cuisine)
        assertEquals(before.difficulty, undone.difficulty)
    }

    @Test
    fun `la nutrition ne depend que des ingredients et des portions`() {
        val recipe = detailRecipe()
        val basis = nutritionBasis(recipe)
        assertEquals(basis, nutritionBasis(recipe.copy(tags = listOf("rapide"), updatedAt = Instant.now())))
        assertNotEquals(basis, nutritionBasis(recipe.copy(servings = 6)))
        assertNotEquals(basis, nutritionBasis(recipe.copy(ingredients = recipe.ingredients.drop(1))))
    }
}
