package com.smartrecipes.shared.domain.normalization

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource

/** Tests de détection de minuteurs (design §10.2, §10.4). */
class TimerDetectorTest {

    @ParameterizedTest(name = "[{index}] \"{0}\" -> {1} s")
    @MethodSource("cases")
    fun `detecte une duree`(text: String, expectedSeconds: Int?) {
        val result = TimerDetector.detect(text)
        if (expectedSeconds == null) assertNull(result) else assertEquals(expectedSeconds, result)
    }

    companion object {
        @JvmStatic
        fun cases(): List<Arguments> = listOf(
            Arguments.of("Cuire 10 min au four", 600),
            Arguments.of("Laisser reposer 2 h", 7200),
            Arguments.of("Mélanger 30 s", 30),
            Arguments.of("Cuire 10 à 12 minutes", 720),
            Arguments.of("Cuire 2-3 heures", 10800),
            Arguments.of("Bake for 25 minutes", 1500),
            Arguments.of("Rest 1 h 30", 5400),
            Arguments.of("Cuisson 1h30", 5400),
            Arguments.of("Laisser 1 heure et demie", 5400),
            Arguments.of("Mélanger quelques instants", null),
            Arguments.of("Préchauffer le four", null),
            // Hors bornes : > 24 h ignoré.
            Arguments.of("Attendre 30 heures", null),
            Arguments.of("Première durée retenue : 5 min puis 10 min", 300),
        )
    }
}
