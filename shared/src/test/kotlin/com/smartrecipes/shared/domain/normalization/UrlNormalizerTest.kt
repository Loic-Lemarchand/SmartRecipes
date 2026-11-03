package com.smartrecipes.shared.domain.normalization

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource

/** Tests de normalisation d'URL (design §10.2). */
class UrlNormalizerTest {

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("cases")
    fun `normalise une url`(input: String, expected: String) {
        assertEquals(expected, UrlNormalizer.normalize(input))
    }

    @Test
    fun `rejette les schemas non http`() {
        assertNull(UrlNormalizer.normalize("ftp://example.com/x"))
        assertNull(UrlNormalizer.normalize("javascript:alert(1)"))
        assertFalse(UrlNormalizer.isValidHttpUrl("pas une url"))
        assertTrue(UrlNormalizer.isValidHttpUrl("https://example.com"))
    }

    companion object {
        @JvmStatic
        fun cases(): List<Arguments> = listOf(
            Arguments.of("https://WWW.Example.com/Recette/", "https://example.com/Recette"),
            Arguments.of("https://m.example.com/r?b=2&a=1", "https://example.com/r?a=1&b=2"),
            Arguments.of(
                "https://example.com/r?utm_source=x&id=5&fbclid=abc",
                "https://example.com/r?id=5",
            ),
            Arguments.of("https://example.com/page#section", "https://example.com/page"),
            Arguments.of("http://example.com/", "http://example.com/"),
            Arguments.of("https://example.com/a/b/?ref=home&igsh=zz", "https://example.com/a/b"),
        )
    }
}
