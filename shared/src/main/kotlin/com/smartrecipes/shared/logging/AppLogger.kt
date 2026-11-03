package com.smartrecipes.shared.logging

import android.util.Log

/**
 * Point de journalisation unique (design §2.6). N'accepte qu'un `code` et une [Throwable]
 * optionnelle dont le message est tronqué. INTERDIT : tokens, codes de session, token_hash,
 * charges utiles Data Layer, e-mails, textes de recettes. En release, seuls WARN et ERROR sont
 * émis.
 *
 * Les appels sont tolérants aux environnements sans Android (tests JVM) : `android.util.Log`
 * y lève « not mocked », capturé silencieusement.
 */
object AppLogger {

    private const val TAG = "SmartRecipes"
    private const val MAX_CAUSE = 120

    fun warn(code: String, cause: Throwable? = null) {
        emit { Log.w(TAG, format(code, cause)) }
    }

    fun error(code: String, cause: Throwable? = null) {
        emit { Log.e(TAG, format(code, cause)) }
    }

    private fun format(code: String, cause: Throwable?): String {
        val suffix = cause?.message?.take(MAX_CAUSE)?.let { " cause=$it" }.orEmpty()
        return "code=$code$suffix"
    }

    private inline fun emit(block: () -> Unit) {
        runCatching { block() }
    }
}
