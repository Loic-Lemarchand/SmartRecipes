package com.smartrecipes.shared.domain.normalization

import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.model.UnitSystem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Tests de formatage d'affichage des quantités (design §10.4). */
class QuantityFormatterTest {

    @Test
    fun `metric bascule g vers kg au dela de 1000`() {
        assertEquals("1,5 kg", QuantityFormatter.format(1500.0, UnitCode.G, UnitSystem.METRIC))
    }

    @Test
    fun `metric bascule ml vers l au dela de 1000`() {
        assertEquals("2 l", QuantityFormatter.format(2000.0, UnitCode.ML, UnitSystem.METRIC))
    }

    @Test
    fun `metric arrondi entier sous 100`() {
        assertEquals("45 g", QuantityFormatter.format(45.3, UnitCode.G, UnitSystem.METRIC))
    }

    @Test
    fun `metric arrondi au multiple de 5 au dela de 100`() {
        assertEquals("205 g", QuantityFormatter.format(203.0, UnitCode.G, UnitSystem.METRIC))
    }

    @Test
    fun `metric une decimale sous 10`() {
        assertEquals("2,5 g", QuantityFormatter.format(2.5, UnitCode.G, UnitSystem.METRIC))
    }

    @Test
    fun `mise a l'echelle par portions`() {
        // 100 g pour 4 portions, demandé pour 6 => 150 g.
        assertEquals("150 g", QuantityFormatter.format(100.0, UnitCode.G, UnitSystem.METRIC, 4, 6))
    }

    @Test
    fun `count piece arrondi au demi`() {
        assertEquals("2 ½", QuantityFormatter.format(2.4, UnitCode.PIECE, UnitSystem.METRIC))
    }

    @Test
    fun `imperial fractions au huitieme`() {
        assertEquals("1 ½ tasse", QuantityFormatter.format(1.5, UnitCode.CUP, UnitSystem.IMPERIAL))
    }

    @Test
    fun `quantite nulle donne chaine vide`() {
        assertEquals("", QuantityFormatter.format(null, UnitCode.G, UnitSystem.METRIC))
    }
}
