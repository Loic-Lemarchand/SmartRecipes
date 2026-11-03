package com.smartrecipes.shared.wearauth

import com.smartrecipes.shared.data.remote.CreateDeviceCodeResult

/**
 * Côté téléphone : construit la réponse `/auth/token` à une demande de la montre (design §9.1,
 * §9.3). Pur hormis [createCode] ; le code n'est jamais journalisé.
 *
 * @param isSignedIn vrai si une session téléphone existe.
 * @param createCode appel à `create-device-session` pour le nœud montre ciblé.
 */
class PhoneAuthResponder(
    private val isSignedIn: () -> Boolean,
    private val createCode: suspend (targetNodeId: String) -> CreateDeviceCodeResult,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {

    suspend fun respond(requestId: String?, targetNodeId: String): AuthTokenMessage {
        if (!isSignedIn()) return error(requestId, AuthTokenStatus.NOT_SIGNED_IN)
        return when (val result = createCode(targetNodeId)) {
            is CreateDeviceCodeResult.Created -> AuthTokenMessage(
                requestId = requestId,
                status = AuthTokenStatus.OK,
                code = result.code,
                expiresAt = nowMillis() + result.expiresInS * MILLIS_PER_SECOND,
            )
            is CreateDeviceCodeResult.RateLimited ->
                error(requestId, AuthTokenStatus.RATE_LIMITED, result.retryAfterS)
            // JWT refusé : la session téléphone n'est plus valable.
            CreateDeviceCodeResult.Unauthorized -> error(requestId, AuthTokenStatus.NOT_SIGNED_IN)
            CreateDeviceCodeResult.Offline -> error(requestId, AuthTokenStatus.PHONE_OFFLINE)
            CreateDeviceCodeResult.Failed -> error(requestId, AuthTokenStatus.ERROR)
        }
    }

    private fun error(requestId: String?, status: AuthTokenStatus, retryAfterS: Int? = null) =
        AuthTokenMessage(requestId = requestId, status = status, retryAfterS = retryAfterS)

    private companion object {
        const val MILLIS_PER_SECOND = 1_000L
    }
}
