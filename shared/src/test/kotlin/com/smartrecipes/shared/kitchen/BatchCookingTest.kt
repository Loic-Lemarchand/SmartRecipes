package com.smartrecipes.shared.kitchen

import com.smartrecipes.shared.domain.model.Difficulty
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.Step
import com.smartrecipes.shared.domain.model.Visibility
import java.time.Instant
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Séance de batch cooking : un seul ordre de préparation pour plusieurs recettes. */
class BatchCookingTest {

    private fun recipe(title: String, vararg steps: String) = Recipe(
        id = UUID.randomUUID(), ownerId = UUID.randomUUID(), visibility = Visibility.PRIVATE, origin = Origin.CREATED,
        forkedFromId = null, sourceUrl = null, sourceName = null, title = title, description = null, servings = 4,
        prepTimeMin = null, cookTimeMin = null, totalTimeMin = null, difficulty = Difficulty.EASY, cuisine = null,
        imagePath = null, thumbPath = null, tags = emptyList(), dietFlags = emptySet(), language = "fr",
        ingredients = emptyList(),
        steps = steps.mapIndexed { i, text -> Step(UUID.randomUUID(), i, text, null) },
        cookedCount = 0, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH
    )

    private val ratatouille = recipe(
        "Ratatouille",
        "Laver et couper les légumes en dés.",
        "Faire revenir les oignons 5 min.",
        "Ajouter le reste et laisser mijoter 45 min.",
        "Conserver en boîte au réfrigérateur."
    )
    private val gratin = recipe(
        "Gratin",
        "Préchauffer le four à 180 °C.",
        "Éplucher les pommes de terre.",
        "Enfourner 60 min.",
        "Laisser tiédir et servir."
    )
    private val riz = recipe("Riz", "Rincer le riz.", "Cuire 12 min dans l'eau bouillante.")

    @Test
    fun `phases reconnues`() {
        assertEquals(BatchPhase.PREHEAT, BatchCooking.phaseOf("Préchauffez le four à 200 °C", null))
        assertEquals(BatchPhase.PREP, BatchCooking.phaseOf("Émincer les oignons", null))
        assertEquals(BatchPhase.LONG_COOK, BatchCooking.phaseOf("Laisser mijoter", null))
        assertEquals(BatchPhase.LONG_COOK, BatchCooking.phaseOf("Laisser reposer", 30 * 60))
        assertEquals(BatchPhase.COOK, BatchCooking.phaseOf("Faire dorer le poulet", null))
        assertEquals(BatchPhase.STORE, BatchCooking.phaseOf("Conserver au frigo 3 jours", null))
        assertEquals(BatchPhase.ASSEMBLE, BatchCooking.phaseOf("Servir chaud", null))
    }

    @Test
    fun `prechauffage, preparations, cuissons longues d abord, puis le reste`() {
        val plan = BatchCooking.plan(listOf(ratatouille, gratin, riz))
        assertEquals(
            listOf(
                "Préchauffer le four à 180 °C.",
                "Laver et couper les légumes en dés.",
                "Éplucher les pommes de terre.",
                "Rincer le riz.",
                "Enfourner 60 min.",
                "Faire revenir les oignons 5 min.",
                "Ajouter le reste et laisser mijoter 45 min.",
                "Cuire 12 min dans l'eau bouillante.",
                "Laisser tiédir et servir.",
                "Conserver en boîte au réfrigérateur."
            ),
            plan.map { it.text }
        )
    }

    @Test
    fun `chaque recette garde l ordre de ses etapes`() {
        val plan = BatchCooking.plan(listOf(ratatouille, gratin, riz))
        for (recipe in listOf(ratatouille, gratin, riz)) {
            val order = plan.filter { it.recipe.id == recipe.id && it.phase != BatchPhase.PREHEAT }.map { it.stepIndex }
            assertEquals(order.sorted(), order, recipe.title)
        }
    }

    @Test
    fun `un seul prechauffage pour deux recettes au four`() {
        val a = recipe("A", "Préchauffer le four à 180 °C.", "Enfourner 20 min.")
        val b = recipe("B", "Préchauffer le four à 200 °C.", "Enfourner 30 min.")
        val plan = BatchCooking.plan(listOf(a, b))
        assertEquals(1, plan.count { it.phase == BatchPhase.PREHEAT })
        assertTrue(plan.first().phase == BatchPhase.PREHEAT)
    }
}
