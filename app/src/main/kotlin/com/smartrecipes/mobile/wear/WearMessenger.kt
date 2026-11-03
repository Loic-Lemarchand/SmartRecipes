package com.smartrecipes.mobile.wear

import android.content.Context
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.Wearable
import com.smartrecipes.shared.logging.AppLogger
import com.smartrecipes.shared.wearauth.AuthTokenMessage
import com.smartrecipes.shared.wearauth.WearAuthCodec
import com.smartrecipes.shared.wearauth.WearAuthPaths
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

/** Envoi Data Layer du téléphone vers les montres (design §9.1). Abstrait pour les tests. */
interface WearMessenger {
    /** Nœuds montre joignables ayant l'app SmartRecipes (capacité `smartrecipes_wear`). */
    suspend fun reachableWatchNodeIds(): Set<String>

    /** Nœuds actuellement connectés (pour vérifier le `sourceNodeId` d'un message reçu). */
    suspend fun connectedNodeIds(): Set<String>

    suspend fun sendToken(nodeId: String, message: AuthTokenMessage): Boolean

    suspend fun sendLogout(nodeId: String): Boolean
}

/** Implémentation MessageClient / CapabilityClient / NodeClient. */
@Singleton
class PlayServicesWearMessenger @Inject constructor(
    @ApplicationContext private val context: Context,
) : WearMessenger {

    private val capabilityClient by lazy { Wearable.getCapabilityClient(context) }
    private val messageClient by lazy { Wearable.getMessageClient(context) }
    private val nodeClient by lazy { Wearable.getNodeClient(context) }

    override suspend fun reachableWatchNodeIds(): Set<String> = safely(emptySet()) {
        capabilityClient
            .getCapability(WearAuthPaths.CAPABILITY_WEAR, CapabilityClient.FILTER_REACHABLE)
            .await()
            .nodes
            .mapTo(mutableSetOf()) { it.id }
    }

    override suspend fun connectedNodeIds(): Set<String> = safely(emptySet()) {
        nodeClient.connectedNodes.await().mapTo(mutableSetOf()) { it.id }
    }

    override suspend fun sendToken(nodeId: String, message: AuthTokenMessage): Boolean =
        send(nodeId, WearAuthPaths.TOKEN, WearAuthCodec.encodeToken(message))

    override suspend fun sendLogout(nodeId: String): Boolean =
        send(nodeId, WearAuthPaths.LOGOUT, WearAuthCodec.encodeLogout())

    private suspend fun send(nodeId: String, path: String, payload: ByteArray): Boolean = safely(false) {
        messageClient.sendMessage(nodeId, path, payload).await()
        true
    }

    /** Wear OS absent (pas de Play services Wearable) ou nœud perdu : jamais d'exception vers l'appelant. */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun <T> safely(fallback: T, block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLogger.warn("wear_data_layer_unavailable", e)
        fallback
    }
}
