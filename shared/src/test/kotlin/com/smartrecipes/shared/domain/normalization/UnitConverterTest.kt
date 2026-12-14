package com.smartrecipes.shared.domain.normalization

import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.model.UnitSystem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Tests de conversion d'unités à l'import (design §10.4). */
class UnitConverterTest {

    @Test
    fun `metric convertit oz en grammes`() {
        val result = UnitConverter.convert(4.0, UnitCode.OZ, UnitSystem.METRIC)
        assertEquals(UnitCode.G, result.unit)
        assertEquals(113.398, result.quantity!!, 1e-3)
    }

    @Test
    fun `metric convertit cup en ml`() {
        val result = UnitConverter.convert(1.0, UnitCode.CUP, UnitSystem.METRIC)
        assertEquals(UnitCode.ML, result.unit)
        assertEquals(240.0, result.quantity!!, 1e-6)
    }

    @Test
    fun `metric conserve tsp et tbsp`() {
        assertEquals(UnitCode.TSP, UnitConverter.convert(2.0, UnitCode.TSP, UnitSystem.METRIC).unit)
        assertEquals(UnitCode.TBSP, UnitConverter.convert(1.0, UnitCode.TBSP, UnitSystem.METRIC).unit)
    }

    @Test
    fun `imperial convertit grammes en livres au dela du seuil`() {
        val result = UnitConverter.convert(1000.0, UnitCode.G, UnitSystem.IMPERIAL)
        assertEquals(UnitCode.LB, result.unit)
    }

    @Test
    fun `imperial convertit petits grammes en oz`() {
        val result = UnitConverter.convert(50.0, UnitCode.G, UnitSystem.IMPERIAL)
        assertEquals(UnitCode.OZ, result.unit)
    }

    @Test
    fun `count n'est jamais converti`() {
        val result = UnitConverter.convert(3.0, UnitCode.PIECE, UnitSystem.IMPERIAL)
        assertEquals(UnitCode.PIECE, result.unit)
        assertEquals(3.0, result.quantity!!, 1e-6)
    }

    @Test
    fun `quantite ou unite nulle inchangee`() {
        assertEquals(null, UnitConverter.convert(null, UnitCode.G, UnitSystem.METRIC).quantity)
        assertEquals(null, UnitConverter.convert(5.0, null, UnitSystem.METRIC).unit)
    }
}
