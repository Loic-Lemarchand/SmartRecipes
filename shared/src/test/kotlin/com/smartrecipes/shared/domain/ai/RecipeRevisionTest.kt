package com.smartrecipes.shared.domain.ai

import com.smartrecipes.shared.data.remote.dto.LineChangeDto
import com.smartrecipes.shared.data.remote.dto.ProposalDto
import com.smartrecipes.shared.data.repository.FunctionsRecipeAi
import com.smartrecipes.shared.domain.model.DietFlag
import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.Step
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.model.Visibility
import java.time.Instant
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Atelier de la recette : proposition de l'IA appliquée à un brouillon, comparée puis enregistrée. */
class RecipeRevisionTest {

    private val now = Instant.parse("2026-12-31T14:00:00Z")

    private fun ingredient(position: Int, quantity: Double, name: String, group: String? = null) = Ingredient(
        id = UUID.randomUUID(), position = position, group = group, quantity = quantity, quantityMax = null,
        unit = UnitCode.G, name = name, note = null, originalText = null
    )

    private val recipe = Recipe(
        id = UUID.randomUUID(), ownerId = UUID.randomUUID(), visibility = Visibility.PRIVATE,
        origin = Origin.IMPORTED, forkedFromId = null, sourceUrl = null, sourceName = null,
        title = "Tarte", description = null, servings = 4, prepTimeMin = 20, cookTimeMin = 35,
        totalTimeMin = 85, difficulty = null, cuisine = null, imagePath = "a/photo.webp", thumbPath = null,
        tags = listOf("dessert"), dietFlags = setOf(DietFlag.VEGETARIAN, DietFlag.LACTOSE_FREE), language = null,
        ingredients = listOf(
            ingredient(0, 250.0, "farine", "Pâte"),
            ingredient(1, 100.0, "margarine", "Pâte"),
            ingredient(2, 80.0, "sucre", "Garniture")
        ),
        steps = listOf(
            Step(UUID.randomUUID(), 0, "Mélanger 250 g de farine et la margarine.", null),
            Step(UUID.randomUUID(), 1, "Saupoudrer de 80 g de sucre.", null),
            Step(UUID.randomUUID(), 2, "Cuire 35 minutes.", 2100)
        ),
        cookedCount = 3, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH
    )

    private fun ingredientChange(op: LineOp, number: Int, text: String = "") =
        LineChange(LineTarget.INGREDIENT, op, number, text)

    private fun stepChange(op: LineOp, number: Int, text: String = "") = LineChange(LineTarget.STEP, op, number, text)

    private fun revised(vararg changes: LineChange): Recipe? =
        RecipeRevisions.apply(recipe, RevisionProposal(changes = changes.toList()), now)

    @Test
    fun `lignes modifiee, ajoutee et retiree - les autres gardent leur id`() {
        val draft = revised(
            ingredientChange(LineOp.EDIT, 2, "80 g de beurre"),
            ingredientChange(LineOp.ADD, 2, "1 pincée de sel"),
            ingredientChange(LineOp.REMOVE, 3),
            stepChange(LineOp.REMOVE, 2)
        )!!
        assertEquals(listOf("farine", "beurre"), draft.ingredients.take(2).map { it.name })
        assertEquals(3, draft.ingredients.size)
        assertEquals(listOf(0, 1, 2), draft.ingredients.map { it.position })
        assertEquals(recipe.ingredients.take(2).map { it.id }, draft.ingredients.take(2).map { it.id })
        // L'ajout rejoint la section de la ligne qui précède.
        assertEquals("Pâte", draft.ingredients[2].group)
        assertEquals(listOf(recipe.steps[0].id, recipe.steps[2].id), draft.steps.map { it.id })
        assertEquals(listOf(0, 1), draft.steps.map { it.position })
    }

    @Test
    fun `une ligne inconnue ou citee deux fois refuse toute la proposition`() {
        val good = ingredientChange(LineOp.EDIT, 1, "250 g de farine complète")
        assertNull(revised(good, ingredientChange(LineOp.REMOVE, 4)))
        assertNull(revised(good, ingredientChange(LineOp.EDIT, 0, "sel")))
        assertNull(revised(good, ingredientChange(LineOp.REMOVE, 1)))
        assertNull(revised(good, stepChange(LineOp.EDIT, 1, "  ")))
    }

    @Test
    fun `quantite changee - l etape non reecrite suit la liste`() {
        val draft = revised(ingredientChange(LineOp.EDIT, 3, "60 g de sucre"))!!
        assertEquals("Saupoudrer de 60 g de sucre.", draft.steps[1].text)
    }

    @Test
    fun `autre nombre de personnes - quantites recalculees, etapes comprises`() {
        val draft = RecipeRevisions.apply(recipe, RevisionProposal(servings = 8), now)!!
        assertEquals(8, draft.servings)
        assertEquals(listOf(500.0, 200.0, 160.0), draft.ingredients.map { it.quantity })
        assertEquals("Mélanger 500 g de farine et la margarine.", draft.steps[0].text)
    }

    @Test
    fun `minuteur relu dans l etape reecrite, duree totale decalee`() {
        val proposal = RevisionProposal(
            cookTimeMin = 25,
            changes = listOf(stepChange(LineOp.EDIT, 3, "Cuire 25 minutes."))
        )
        val draft = RecipeRevisions.apply(recipe, proposal, now)!!
        assertEquals(1500, draft.steps[2].timerSeconds)
        assertEquals(25, draft.cookTimeMin)
        // 30 minutes de repos gardées : 20 + 25 + 30.
        assertEquals(75, draft.totalTimeMin)
        assertNull(revised(stepChange(LineOp.EDIT, 3, "Cuire jusqu'à ce que ce soit doré."))!!.steps[2].timerSeconds)
    }

    @Test
    fun `comparaison - ajout, retrait et modification dans l ordre`() {
        val draft = revised(
            ingredientChange(LineOp.EDIT, 2, "80 g de beurre"),
            stepChange(LineOp.REMOVE, 2),
            stepChange(LineOp.ADD, 3, "Laisser tiédir.")
        )!!
        val diff = RecipeRevisions.diff(recipe, draft)
        assertEquals(listOf(DiffField.INGREDIENT, DiffField.STEP, DiffField.STEP), diff.map { it.field })
        assertEquals("Saupoudrer de 80 g de sucre.", diff[1].before)
        assertNull(diff[1].after)
        assertEquals(DiffLine(DiffField.STEP, null, "Laisser tiédir.", 3), diff[2])
        assertTrue(RecipeRevisions.sameContent(recipe, recipe.copy(tags = emptyList())))
    }

    @Test
    fun `enregistrer garde la photo et retire un regime contredit`() {
        val draft = revised(ingredientChange(LineOp.EDIT, 2, "80 g de beurre"))!!
        val saved = RecipeRevisions.merge(recipe.copy(tags = listOf("goûter")), draft, now)
        assertEquals("a/photo.webp", saved.imagePath)
        assertEquals(listOf("goûter"), saved.tags)
        assertEquals(setOf(DietFlag.VEGETARIAN), saved.dietFlags)
        assertEquals(now, saved.updatedAt)

        val copy = RecipeRevisions.copy(draft, "Tarte (variante)", now)
        assertNotEquals(recipe.id, copy.id)
        assertNull(copy.imagePath)
        assertEquals(setOf(DietFlag.VEGETARIAN), copy.dietFlags)
        assertTrue(copy.steps.none { step -> recipe.steps.any { it.id == step.id } })
    }

    @Test
    fun `reponse du serveur - types convertis, type inconnu refuse en entier`() {
        val known = LineChangeDto("step", "add", 0, "Préchauffer le four.")
        assertEquals(
            RevisionProposal(servings = 6, changes = listOf(stepChange(LineOp.ADD, 0, "Préchauffer le four."))),
            FunctionsRecipeAi.toProposal(ProposalDto(servings = 6, changes = listOf(known)))
        )
        assertNull(FunctionsRecipeAi.toProposal(ProposalDto(changes = listOf(known, known.copy(op = "swap")))))
    }
}
