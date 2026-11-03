package com.smartrecipes.mobile.wear

import com.smartrecipes.shared.data.remote.DeviceSessionsDataSource
import com.smartrecipes.shared.logging.AppLogger
import com.smartrecipes.shared.wearauth.PhoneAuthResponder
import kotlinx.coroutines.CancellationException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Orchestration côté téléphone de l'authentification des montres (design §9.3, §9.5) :
 * réponse à `/auth/request`, connexion automatique des montres après une connexion téléphone ou
 * le deep link `from=wear`, révocation et `/auth/logout`.
 */
@Singleton
class WatchAuthCoordinator @Inject constructor(
    private val responder: PhoneAuthResponder,
    private val messenger: WearMessenger,
    private val deviceSessions: DeviceSessionsDataSource,
) {

    /**
     * Répond à un `/auth/request` reçu de [sourceNodeId]. Le nœud doit faire partie des nœuds
     * connectés (§9.1) ; sinon le message est ignoré (`wear_msg_invalid`).
     */
    suspend fun respondToRequest(sourceNodeId: String, requestId: String?) {
        if (sourceNodeId !in messenger.connectedNodeIds()) {
            AppLogger.warn("wear_msg_invalid")
            return
        }
        val reply = responder.respond(requestId, sourceNodeId)
        if (!messenger.sendToken(sourceNodeId, reply)) AppLogger.warn("wear_token_send_failed")
    }

    /**
     * Connexion automatique (§9.3, Ex. 10.1) : envoie un code non sollicité à chaque montre
     * joignable ayant l'app. Une montre déjà connectée l'ignore.
     */
    suspend fun pushCodesToReachableWatches() {
        for (nodeId in messenger.reachableWatchNodeIds()) {
            messenger.sendToken(nodeId, responder.respond(requestId = null, targetNodeId = nodeId))
        }
    }

    /**
     * Cas A (§9.5) : déconnexion du téléphone. Révoque côté serveur chaque montre active PUIS
     * envoie `/auth/logout` aux montres joignables (une montre hors de portée est ainsi déconnectée
     * à son prochain refresh). Renvoie false si la révocation a échoué (téléphone hors ligne) :
     * l'appelant avertit l'utilisateur.
     */
    suspend fun disconnectAllWatches(): Boolean {
        val revoked = runSafely {
            deviceSessions.listActive().forEach { deviceSessions.revoke(UUID.fromString(it.id)) }
        }
        messenger.reachableWatchNodeIds().forEach { messenger.sendLogout(it) }
        return revoked
    }

    /**
     * Cas B (§9.5) : « Déconnecter » une montre dans « Appareils connectés ». Le message Data Layer
     * ne désigne pas de montre : `/auth/logout` n'est envoyé que s'il ne reste aucune autre montre
     * active, sinon la montre révoquée le découvre à son prochain refresh ou sync.
     *
     * @return false si la RPC a échoué (la ligne reste affichée).
     */
    suspend fun disconnectWatch(deviceSessionId: UUID, otherActiveCount: Int): Boolean {
        val revoked = runSafely { deviceSessions.revoke(deviceSessionId) }
        if (revoked && otherActiveCount == 0) {
            messenger.reachableWatchNodeIds().forEach { messenger.sendLogout(it) }
        }
        return revoked
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun runSafely(block: suspend () -> Unit): Boolean = try {
        block()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLogger.warn("device_revoke_failed", e)
        false
    }
}
