package com.smartrecipes.mobile.auth

/**
 * Validation locale des identifiants avant tout appel réseau (design §8). Pure et testable
 * (pas d'`android.util.Patterns`). Les messages affichés sont choisis par l'UI, pas ici.
 */
object CredentialValidator {

    private val EMAIL_REGEX = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")

    const val MIN_PASSWORD = 8
    const val MAX_PASSWORD = 72

    fun isValidEmail(email: String): Boolean = EMAIL_REGEX.matches(email.trim())

    fun isValidPassword(password: String): Boolean = password.length in MIN_PASSWORD..MAX_PASSWORD

    /** Vrai si l'e-mail et le mot de passe sont valides localement. */
    fun canSubmit(email: String, password: String): Boolean =
        isValidEmail(email) && isValidPassword(password)
}
