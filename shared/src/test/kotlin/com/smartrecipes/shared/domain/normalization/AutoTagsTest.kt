package com.smartrecipes.shared.domain.normalization

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Étiquettes déduites sans IA pour les recettes analysées sur le téléphone. */
class AutoTagsTest {

    @Test
    fun `plat et ingredients principaux, titre d abord`() {
        assertEquals(
            listOf("poulet", "porc"),
            AutoTags.derive("Poulet basquaise", listOf("1 poulet", "100 g de chorizo", "3 poivrons"))
        )
        assertEquals(listOf("fruits de mer", "riz"), AutoTags.derive("Risotto aux gambas", listOf("12 gambas", "riz")))
    }

    @Test
    fun `type de plat d apres le titre`() {
        assertEquals(listOf("dessert", "chocolat"), AutoTags.derive("Gâteau au chocolat", listOf("200 g de chocolat")))
        assertEquals(listOf("sauce"), AutoTags.derive("Sauce tomate maison", listOf("1 kg de tomates")))
    }

    @Test
    fun `pas de sauce ni de boisson pour un plat qui en contient`() {
        assertEquals(
            listOf("poulet"),
            AutoTags.derive("Poulet sauce moutarde", listOf("4 cuisses de poulet", "moutarde"))
        )
        assertEquals(
            listOf("petit-déjeuner"),
            AutoTags.derive("Pancakes au sirop d'érable", listOf("250 g de farine", "sirop d'érable"))
        )
    }

    @Test
    fun `rien de reconnu, rien d ajoute`() {
        assertEquals(emptyList<String>(), AutoTags.derive("Ratatouille", listOf("2 courgettes", "1 aubergine")))
    }
}
