package com.smartrecipes.shared.domain.normalization

import com.smartrecipes.shared.domain.model.Ingredient
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Ingrédients rappelés sous une étape (téléphone et montre). */
class StepIngredientsTest {

    private fun ingredients(vararg names: String) = names.mapIndexed { i, name ->
        Ingredient(UUID.randomUUID(), i, null, null, null, null, name, null, null)
    }

    private fun found(step: String, vararg names: String) =
        StepIngredients.inStep(step, ingredients(*names)).map { it.name }

    @Test
    fun `gratin - creme entiere, gousses d'ail, sel poivre muscade`() {
        val all = arrayOf(
            "pommes de terre",
            "crème entière",
            "lait",
            "gousses d'ail",
            "beurre",
            "sel, poivre, muscade"
        )
        assertEquals(listOf("gousses d'ail", "beurre"), found("Frotter le plat avec l'ail puis le beurrer.", *all))
        assertEquals(
            listOf("crème entière", "lait", "sel, poivre, muscade"),
            found("Chauffer le lait et la crème avec sel, poivre et muscade.", *all)
        )
        assertEquals(
            listOf("pommes de terre"),
            found("Éplucher et couper les pommes de terre en fines rondelles.", *all)
        )
    }

    @Test
    fun `quiche - pluriels, oe lie et adjectifs`() {
        val all = arrayOf("pâte brisée", "lardons fumés", "oeufs", "crème fraîche", "gruyère râpé")
        assertEquals(listOf("pâte brisée"), found("Foncer un moule avec la pâte.", *all))
        assertEquals(listOf("lardons fumés"), found("Faire revenir les lardons 5 minutes.", *all))
        assertEquals(listOf("oeufs", "crème fraîche"), found("Battre les œufs avec la crème.", *all))
        assertEquals(listOf("gruyère râpé"), found("Parsemer de gruyère.", *all))
    }

    @Test
    fun `un ingredient contenu dans un plus precis est ecarte, sauf s'il est aussi cite seul`() {
        assertEquals(listOf("lait de coco"), found("Verser le lait de coco.", "lait", "lait de coco"))
        assertEquals(
            listOf("lait", "lait de coco"),
            found("Verser le lait de coco puis le lait.", "lait", "lait de coco")
        )
        assertEquals(listOf("pommes de terre"), found("Cuire les pommes de terre.", "pommes", "pommes de terre"))
    }

    @Test
    fun `contenants et unites - le contenu compte`() {
        assertEquals(listOf("1 pincée de sel"), found("Ajouter le sel.", "1 pincée de sel"))
        assertEquals(listOf("huile d'olive"), found("Ajouter un filet d'huile.", "huile d'olive"))
        assertEquals(listOf("jaunes d'oeufs"), found("Fouetter les jaunes avec le sucre.", "jaunes d'oeufs"))
        assertEquals(listOf("cloves of garlic"), found("Add the garlic.", "cloves of garlic"))
    }

    @Test
    fun `pas de faux positif sur un mot partiel ou court`() {
        assertEquals(emptyList<String>(), found("Saler et poivrer.", "sel"))
        assertEquals(emptyList<String>(), found("Ajouter le sucre.", "sel"))
        assertEquals(emptyList<String>(), found("Remuer.", "petits pois"))
        assertEquals(emptyList<String>(), found("", "farine"))
    }
}
