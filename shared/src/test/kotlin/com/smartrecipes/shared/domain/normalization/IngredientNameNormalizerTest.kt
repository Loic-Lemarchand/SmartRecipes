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
    )
    fun `normalise un nom`(input: String, expected: String) {
        assertEquals(expected, IngredientNameNormalizer.normalize(input))
    }
}
