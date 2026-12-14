package com.smartrecipes.shared.domain.model

/**
 * Erreur d'import mappée depuis les codes de l'Edge Function parse-recipe (design §6.2). Aucun
 * texte destiné à l'utilisateur ne vient du serveur : l'UI choisit le message à partir du type.
 */
sealed interface ImportError {
    /** Réessayable : réseau, source injoignable, IA indisponible/timeout. */
    val retryable: Boolean

    data object InvalidInput : ImportError {
        override val retryable = false
    }
    data object Unauthorized : ImportError {
        override val retryable = false
    }
    data object PayloadTooLarge : ImportError {
        override val retryable = false
    }

    /** Page injoignable ; [screenshotHint] = réseau social sans légende → proposer une capture. */
    data class SourceInaccessible(val screenshotHint: Boolean) : ImportError {
        override val retryable = true
    }

    data object NoRecipeFound : ImportError {
        override val retryable = false
    }
    data class QuotaExceeded(val retryAfterSeconds: Int?) : ImportError {
        override val retryable = false
    }
    data object AiInvalidResponse : ImportError {
        override val retryable = true
    }
    data object AiUnavailable : ImportError {
        override val retryable = true
    }
    data object AiTimeout : ImportError {
        override val retryable = true
    }
    data object Network : ImportError {
        override val retryable = true
    }

    /** Fonction réservée aux comptes (IA avancée) : un invité doit se connecter. */
    data object AccountRequired : ImportError {
        override val retryable = false
    }
    data object Unknown : ImportError {
        override val retryable = true
    }
}

/** Exception portant une [ImportError] (levée par la couche data, mappée par l'UI). */
class ImportException(val importError: ImportError) : Exception(importError::class.simpleName)
