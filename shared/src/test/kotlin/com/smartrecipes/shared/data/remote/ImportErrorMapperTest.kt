package com.smartrecipes.shared.data.remote

import com.smartrecipes.shared.domain.model.ImportError
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ImportErrorMapperTest {

    @Test
    fun `codes mappes vers les types attendus`() {
        assertEquals(ImportError.InvalidInput, ImportErrorMapper.map("INVALID_INPUT", null, null))
        assertEquals(ImportError.NoRecipeFound, ImportErrorMapper.map("NO_RECIPE_FOUND", null, null))
        assertEquals(ImportError.AiTimeout, ImportErrorMapper.map("AI_TIMEOUT", null, null))
    }

    @Test
    fun `SOURCE_INACCESSIBLE avec hint SCREENSHOT`() {
        val err = ImportErrorMapper.map("SOURCE_INACCESSIBLE", "SCREENSHOT", null)
        assertTrue(err is ImportError.SourceInaccessible && err.screenshotHint)
    }

    @Test
    fun `QUOTA_EXCEEDED porte retry_after`() {
        val err = ImportErrorMapper.map("QUOTA_EXCEEDED", null, 3600)
        assertTrue(err is ImportError.QuotaExceeded && err.retryAfterSeconds == 3600)
    }

    @Test
    fun `code inconnu → Unknown`() {
        assertEquals(ImportError.Unknown, ImportErrorMapper.map("WAT", null, null))
    }
}
