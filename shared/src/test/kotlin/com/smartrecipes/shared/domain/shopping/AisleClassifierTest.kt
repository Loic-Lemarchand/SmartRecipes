package com.smartrecipes.shared.domain.shopping

import com.smartrecipes.shared.domain.model.Aisle
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

/** Tests du classifieur de rayons (design §11.6, D-8). */
class AisleClassifierTest {

    private val classifier = AisleClassifier.fromResources()

    @ParameterizedTest(name = "[{index}] \"{0}\" -> {1}")
    @CsvSource(
        "tomate, PRODUCE",
        "pomme de terre, PRODUCE",
        "poulet, MEAT_FISH",
        "saumon, MEAT_FISH",
        "lait, DAIRY",
        "beurre, DAIRY",
        "farine, GROCERY",
        "riz, GROCERY",
        "poivre, SPICES",
        "eau, DRINKS",
        "pain, BAKERY",
        "eponge, HOUSEHOLD",
        "ingredient inconnu xyz, OTHER",
    )
    fun `classe un ingredient`(key: String, expected: Aisle) {
        assertEquals(expected, classifier.classify(key))
    }
}
