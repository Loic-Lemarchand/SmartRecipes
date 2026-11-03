package com.smartrecipes.shared.wearauth

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Contrat Data Layer montre ↔ téléphone (design §9.1). La Data Layer ne transporte QUE
 * l'authentification : trois chemins MessageClient, aucune donnée métier. Charges utiles JSON
 * UTF-8 < 1 Ko.
 */
object WearAuthPaths {
    const val REQUEST = "/auth/request"
    const val TOKEN = "/auth/token"
    const val LOGOUT = "/auth/logout"

    const val CAPABILITY_PHONE = "smartrecipes_phone"
    const val CAPABILITY_WEAR = "smartrecipes_wear"

    const val PROTOCOL_VERSION = 1
}

/** Statut d'une réponse `/auth/token` (design §9.1). */
enum class AuthTokenStatus { OK, NOT_SIGNED_IN, RATE_LIMITED, PHONE_OFFLINE, ERROR }

/** montre → téléphone : demande de connexion. */
@Serializable
data class AuthRequestMessage(
    @SerialName("v") val version: Int = WearAuthPaths.PROTOCOL_VERSION,
    @SerialName("request_id") val requestId: String,
    @SerialName("device_name") val deviceName: String
)

/** téléphone → montre : réponse (code si OK, sinon statut d'erreur). */
@Serializable
data class AuthTokenMessage(
    @SerialName("v") val version: Int = WearAuthPaths.PROTOCOL_VERSION,
    @SerialName("request_id") val requestId: String? = null,
    @SerialName("status") val status: AuthTokenStatus,
    @SerialName("code") val code: String? = null,
    @SerialName("expires_at") val expiresAt: Long? = null,
    @SerialName("retry_after_s") val retryAfterS: Int? = null
)

/** téléphone → montre : déconnexion. */
@Serializable
data class AuthLogoutMessage(
    @SerialName("v") val version: Int = WearAuthPaths.PROTOCOL_VERSION
)

/**
 * (Dé)sérialisation des messages Data Layer (kotlinx.serialization). Un message mal formé, de
 * version inconnue ou de chemin inconnu est ignoré (renvoie null) ; l'appelant journalise
 * `wear_msg_invalid` sans contenu (design §9.1).
 */
object WearAuthCodec {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encodeRequest(msg: AuthRequestMessage): ByteArray =
        json.encodeToString(AuthRequestMessage.serializer(), msg).toByteArray(Charsets.UTF_8)

    fun encodeToken(msg: AuthTokenMessage): ByteArray =
        json.encodeToString(AuthTokenMessage.serializer(), msg).toByteArray(Charsets.UTF_8)

    fun encodeLogout(msg: AuthLogoutMessage = AuthLogoutMessage()): ByteArray =
        json.encodeToString(AuthLogoutMessage.serializer(), msg).toByteArray(Charsets.UTF_8)

    fun decodeRequest(bytes: ByteArray): AuthRequestMessage? = decode(bytes, AuthRequestMessage.serializer())
    fun decodeToken(bytes: ByteArray): AuthTokenMessage? = decode(bytes, AuthTokenMessage.serializer())
    fun decodeLogout(bytes: ByteArray): AuthLogoutMessage? = decode(bytes, AuthLogoutMessage.serializer())

    private fun <T> decode(bytes: ByteArray, serializer: kotlinx.serialization.KSerializer<T>): T? =
        runCatching { json.decodeFromString(serializer, String(bytes, Charsets.UTF_8)) }
            .getOrNull()
            ?.takeIf { versionOf(it) == WearAuthPaths.PROTOCOL_VERSION }

    private fun versionOf(msg: Any?): Int = when (msg) {
        is AuthRequestMessage -> msg.version
        is AuthTokenMessage -> msg.version
        is AuthLogoutMessage -> msg.version
        else -> -1
    }
}
