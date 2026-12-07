package com.smartrecipes.shared.kitchen

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Mains libres : phrases entendues → commandes. */
class VoiceCommandsTest {

    @Test
    fun `mots simples, accents et majuscules ignores`() {
        assertEquals(VoiceCommand.NEXT, VoiceCommands.parse("Suivant"))
        assertEquals(VoiceCommand.NEXT, VoiceCommands.parse("étape suivante s'il te plaît"))
        assertEquals(VoiceCommand.PREVIOUS, VoiceCommands.parse("Précédent"))
        assertEquals(VoiceCommand.PREVIOUS, VoiceCommands.parse("retour"))
        assertEquals(VoiceCommand.REPEAT, VoiceCommands.parse("Répète"))
        assertEquals(VoiceCommand.TIMER, VoiceCommands.parse("lance le minuteur"))
        assertEquals(VoiceCommand.NEXT, VoiceCommands.parse("next step"))
    }

    @Test
    fun `mot entier seulement, rien de reconnu`() {
        assertNull(VoiceCommands.parse("on mélange la pâte"))
        assertNull(VoiceCommands.parse("aprèsmidi"))
    }

    @Test
    fun `premiere hypothese utile`() {
        assertEquals(VoiceCommand.REPEAT, VoiceCommands.parse(listOf("bonjour", "relis", "suivant")))
        assertNull(VoiceCommands.parse(emptyList()))
    }
}
