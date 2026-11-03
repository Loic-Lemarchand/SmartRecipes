package com.smartrecipes.shared.domain.normalization

import com.smartrecipes.shared.domain.model.UnitCode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource

/** Tests paramétrés de l'analyse des quantités (design §10.4). */
class QuantityParserTest {

    @ParameterizedTest(name = "[{index}] \"{0}\" -> q={1} unit={2}")
    @MethodSource("quantityCases")
    fun `analyse une quantite`(
        input: String,
        expectedQuantity: Double?,
        expectedUnit: UnitCode?,
    ) {
        val result = QuantityParser.parse(input)
        if (expectedQuantity == null) {
            assertNull(result.quantity, "quantité pour « $input »")
        } else {
            assertEquals(expectedQuantity, result.quantity!!, 1e-6, "quantité pour « $input »")
        }
        assertEquals(expectedUnit, result.unit, "unité pour « $input »")
    }

    @ParameterizedTest(name = "[{index}] plage \"{0}\" -> {1}..{2}")
    @MethodSource("rangeCases")
    fun `analyse une plage`(input: String, low: Double, high: Double) {
        val result = QuantityParser.parse(input)
        assertEquals(low, result.quantity!!, 1e-6)
        assertEquals(high, result.quantityMax!!, 1e-6)
    }

    companion object {
        @JvmStatic
        fun quantityCases(): List<Arguments> = listOf(
            // Décimaux
            Arguments.of("200 g de farine", 200.0, UnitCode.G),
            Arguments.of("1,5 kg de sucre", 1.5, UnitCode.KG),
            Arguments.of("1.5 l d'eau", 1.5, UnitCode.L),
            Arguments.of("250 ml de lait", 250.0, UnitCode.ML),
            Arguments.of("3 cl de rhum", 3.0, UnitCode.CL),
            Arguments.of("30 g beurre", 30.0, UnitCode.G),
            // Fractions ASCII
            Arguments.of("1/2 cuillère à café de sel", 0.5, UnitCode.TSP),
            Arguments.of("1 1/2 tasse de riz", 1.5, UnitCode.CUP),
            Arguments.of("3/4 l de bouillon", 0.75, UnitCode.L),
            // Fractions Unicode
            Arguments.of("½ oignon", 0.5, null),
            Arguments.of("¼ de litre de creme", 0.25, UnitCode.L),
            Arguments.of("⅓ tasse de farine", 1.0 / 3.0, UnitCode.CUP),
            Arguments.of("1½ cuillère à soupe d'huile", 1.5, UnitCode.TBSP),
            // Nombres en lettres fr/en
            Arguments.of("deux oeufs", 2.0, null),
            Arguments.of("trois gousses d'ail", 3.0, UnitCode.CLOVE),
            Arguments.of("une pincée de sel", 1.0, UnitCode.PINCH),
            Arguments.of("one cup of flour", 1.0, UnitCode.CUP),
            Arguments.of("two tablespoons of oil", 2.0, UnitCode.TBSP),
            Arguments.of("a pinch of salt", 1.0, UnitCode.PINCH),
            Arguments.of("demi citron", 0.5, null),
            Arguments.of("half a lemon", 0.5, null),
            Arguments.of("une douzaine d'oeufs", 12.0, null),
            Arguments.of("a dozen eggs", 12.0, null),
            // Unités variées fr/en
            Arguments.of("2 c. à c. de levure", 2.0, UnitCode.TSP),
            Arguments.of("1 c. à s. de moutarde", 1.0, UnitCode.TBSP),
            Arguments.of("3 cuillères à soupe de sucre", 3.0, UnitCode.TBSP),
            Arguments.of("500 mg de safran", 500.0, UnitCode.MG),
            Arguments.of("4 oz of butter", 4.0, UnitCode.OZ),
            Arguments.of("1 lb de boeuf", 1.0, UnitCode.LB),
            Arguments.of("2 tranches de pain", 2.0, UnitCode.SLICE),
            Arguments.of("1 sachet de levure", 1.0, UnitCode.PACKET),
            Arguments.of("1 botte de persil", 1.0, UnitCode.BUNCH),
            Arguments.of("1 boîte de tomates", 1.0, UnitCode.CAN),
            Arguments.of("2 gousses d'ail", 2.0, UnitCode.CLOVE),
            Arguments.of("3 pièces", 3.0, UnitCode.PIECE),
            Arguments.of("1 fl oz of vanilla", 1.0, UnitCode.FL_OZ),
            Arguments.of("2 dl de vin", 2.0, UnitCode.DL),
            // Accents / casse
            Arguments.of("1 KG de pommes", 1.0, UnitCode.KG),
            Arguments.of("200G chocolat", 200.0, UnitCode.G),
            // Non quantifiable
            Arguments.of("sel selon le goût", null, null),
            Arguments.of("poivre to taste", null, null),
            Arguments.of("QS de farine", null, null),
            // Sans quantité ni unité
            Arguments.of("basilic frais", null, null),
            Arguments.of("quelques feuilles de menthe", null, null),
        )

        @JvmStatic
        fun rangeCases(): List<Arguments> = listOf(
            Arguments.of("2-3 oeufs", 2.0, 3.0),
            Arguments.of("2 à 3 carottes", 2.0, 3.0),
            Arguments.of("2 to 3 cups", 2.0, 3.0),
            Arguments.of("4 à 5 pommes de terre", 4.0, 5.0),
        )
    }
}
