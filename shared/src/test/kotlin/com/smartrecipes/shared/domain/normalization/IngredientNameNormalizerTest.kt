package com.smartrecipes.shared.domain.normalization

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

/** Tests de normalisation des noms d'ingrédients (design §10.4). */
class IngredientNameNormalizerTest {

    @ParameterizedTest(name = "[{index}] \"{0}\" -> \"{1}\"")
    @CsvSource(
        "Pommes de terre, pomme de terre",
        "Oignons rouges, oignon rouge",
        "Farine de blé, farine de ble",
        "Les tomates, tomate",
        "d'ail, ail",
        "Œufs, œuf",
        "Riz, riz",
        "Noix, noix",
        "Carottes, carotte",
        "The green onions, green onion",
        "Champignons de Paris, champignon de paris",
        "Fromage frais, fromage frais",
        "Piment doux, piment doux",
        "Beurre sans sel, beurre sans sel",
        "Gros sel, gros sel",
        "Radis, radis",
        "Maïs, mais",
        "Couscous, couscous"
    )
    fun `normalise un nom`(input: String, expected: String) {
        assertEquals(expected, IngredientNameNormalizer.normalize(input))
    }

    @ParameterizedTest(name = "[{index}] ancienne clé \"{0}\" -> \"{1}\"")
    @CsvSource(
        "champignon de pari, champignon de paris",
        "fromage frai, fromage frais",
        "piment dou, piment doux",
        "foie gra, foie gras",
        "carotte, carotte",
        "'', ''"
    )
    fun `répare une clé stockée avant la correction`(stored: String?, expected: String?) {
        assertEquals(expected.orEmpty(), IngredientNameNormalizer.repair(stored.orEmpty()))
        // Ancienne clé et nom brut se rejoignent.
        val fresh = IngredientNameNormalizer.normalize(expected.orEmpty())
        assertEquals(fresh, IngredientNameNormalizer.normalize(stored.orEmpty()))
    }
}
