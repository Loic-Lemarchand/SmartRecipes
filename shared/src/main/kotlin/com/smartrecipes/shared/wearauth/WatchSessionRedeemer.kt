package com.smartrecipes.shared.wearauth

import com.smartrecipes.shared.data.remote.RedeemDeviceCodeResult
import com.smartrecipes.shared.logging.AppLogger
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.exception.PostgrestRestException
import kotlinx.coroutines.CancellationException

/** Issue de l'échange d'un code par la montre (design §9.2 : Redeeming → …). */
enum class WatchRedeemResult { SUCCESS, CODE_INVALID, OFFLINE }

/** Drapeau persistant `device_registration_pending` (design §9.4). */
interface RegistrationFlag {
    suspend fun isPending(): Boolean
    suspend fun setPending(pending: Boolean)
}

/**
 * Côté montre : échange un code reçu du téléphone contre une session NEUVE (design §9.3) :
 * `redeem-device-session` → `verifyOtp(email, token_hash)` → `register_device_session`.
 * Un échec de l'enregistrement ne bloque pas la connexion (§9.4). Aucun code ni token_hash
 * n'est journalisé.
 */
@Suppress("TooGenericExceptionCaught")
class WatchSessionRedeemer(
    private val redeemCode: suspend (code: String, nodeId: String) -> RedeemDeviceCodeResult,
    private val verifyOtp: suspend (tokenHash: String) -> Unit,
    private val register: suspend (deviceName: String) -> Unit,
    private val registrationFlag: RegistrationFlag,
) {

    suspend fun redeem(code: String, nodeId: String, deviceName: String): WatchRedeemResult {
        val tokenHash = when (val r = redeemCode(code, nodeId)) {
            is RedeemDeviceCodeResult.TokenHash -> r.tokenHash
            RedeemDeviceCodeResult.CodeInvalid -> return WatchRedeemResult.CODE_INVALID
            RedeemDeviceCodeResult.Offline -> return WatchRedeemResult.OFFLINE
            // Erreur serveur : traitée comme un code rejeté (nouveau code, au plus 3 essais, H7).
            RedeemDeviceCodeResult.Failed -> return WatchRedeemResult.CODE_INVALID
        }
        try {
            verifyOtp(tokenHash)
        } catch (e: CancellationException) {
            throw e
        } catch (e: RestException) {
            AppLogger.warn("watch_verify_otp_rejected", e)
            return WatchRedeemResult.CODE_INVALID
        } catch (e: Exception) {
            AppLogger.warn("watch_verify_otp_offline", e)
            return WatchRedeemResult.OFFLINE
        }
        registerOrFlag(deviceName)
        return WatchRedeemResult.SUCCESS
    }

    /** À appeler au début de chaque sync de la montre tant que le drapeau est levé (§9.4). */
    suspend fun retryPendingRegistration(deviceName: String) {
        if (registrationFlag.isPending()) registerOrFlag(deviceName)
    }

    private suspend fun registerOrFlag(deviceName: String) {
        try {
            register(deviceName)
            registrationFlag.setPending(false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: PostgrestRestException) {
            if (e.code in NON_RECOVERABLE_CODES) {
                AppLogger.error("device_register_failed", e)
                registrationFlag.setPending(false)
            } else {
                AppLogger.warn("device_register_retry", e)
                registrationFlag.setPending(true)
            }
        } catch (e: Exception) {
            AppLogger.warn("device_register_retry", e)
            registrationFlag.setPending(true)
        }
    }

    private companion object {
        /** JWT sans session_id (42501) ou entrée invalide (22023) : inutile de réessayer (§9.4). */
        val NON_RECOVERABLE_CODES = setOf("42501", "22023")
    }
}
