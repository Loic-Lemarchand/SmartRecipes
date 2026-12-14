package com.smartrecipes.shared.data.remote

import com.smartrecipes.shared.domain.model.ImportError

/** Mappe un code d'erreur de l'Edge Function vers un [ImportError] (design §6.2). Pur et testable. */
object ImportErrorMapper {

    fun map(code: String, hint: String?, retryAfterS: Int?): ImportError = when (code) {
        "INVALID_INPUT" -> ImportError.InvalidInput
        "UNAUTHORIZED" -> ImportError.Unauthorized
        "PAYLOAD_TOO_LARGE" -> ImportError.PayloadTooLarge
        "SOURCE_INACCESSIBLE" -> ImportError.SourceInaccessible(screenshotHint = hint == "SCREENSHOT")
        "NO_RECIPE_FOUND" -> ImportError.NoRecipeFound
        "QUOTA_EXCEEDED" -> ImportError.QuotaExceeded(retryAfterS)
        "AI_INVALID_RESPONSE" -> ImportError.AiInvalidResponse
        "AI_UNAVAILABLE" -> ImportError.AiUnavailable
        "AI_TIMEOUT" -> ImportError.AiTimeout
        "ACCOUNT_REQUIRED" -> ImportError.AccountRequired
        else -> ImportError.Unknown
    }
}
