package com.smartrecipes.shared.domain.normalization

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Tests de similarité de titres (Jaro-Winkler), design §10.2. */
class TitleSimilarityTest {

    @Test
    fun `titres identiques apres normalisation`() {
        val score = TitleSimilarity.similarity("Tarte aux Pommes", "tarte aux pommes")
        assertTrue(score >= 0.99, "score=$score")
    }

    @Test
    fun `titres proches au-dessus du seuil de doublon`() {
        val score = TitleSimilarity.similarity("Gâteau au chocolat", "Gateau au chocolat !")
        assertTrue(score >= 0.90, "score=$score")
    }

    @Test
    fun `titres differents en dessous du seuil`() {
        val score = TitleSimilarity.similarity("Tarte aux pommes", "Soupe de poisson")
        assertTrue(score < 0.90, "score=$score")
    }

    @Test
    fun `jaro winkler borne entre 0 et 1`() {
        val score = TitleSimilarity.jaroWinkler("martha", "marhta")
        assertTrue(score in 0.0..1.0)
        assertTrue(score > 0.9, "score=$score")
    }
}
