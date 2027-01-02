package com.smartrecipes.mobile.photos

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Service qui demande de ralentir (HTTP 429) : on abandonne la recherche, sans réessayer. */
class TooManyRequestsException : IOException("http_429")

/**
 * Requêtes GET des recherches de photos libres (Openverse, Wikimedia), en série et identifiées.
 * Wikimedia (règles de 2026) accorde 200 requêtes/min à une application qui s'identifie avec un
 * lien de contact, 10 seulement sinon : le User-Agent donne le site du projet, jamais une adresse
 * e-mail.
 */
internal object PhotoHttp {
    const val USER_AGENT = "Faitout/1.0 (https://loic-lemarchand.github.io/; Android app)"
    private const val TIMEOUT_MILLIS = 10_000
    private const val TOO_MANY_REQUESTS = 429
    private val HTTP_OK = 200..299

    /** @throws IOException réseau, réponse en erreur ([TooManyRequestsException] pour 429). */
    fun get(url: String): ByteArray {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MILLIS
        connection.readTimeout = TIMEOUT_MILLIS
        connection.setRequestProperty("User-Agent", USER_AGENT)
        try {
            val code = connection.responseCode
            if (code == TOO_MANY_REQUESTS) throw TooManyRequestsException()
            if (code !in HTTP_OK) throw IOException("http_$code")
            return connection.inputStream.use { it.readBytes() }
        } finally {
            connection.disconnect()
        }
    }
}
