package com.smartrecipes.wear.auth

import android.content.Context
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.Node
import com.google.android.gms.wearable.Wearable
import com.smartrecipes.shared.logging.AppLogger
import com.smartrecipes.shared.wearauth.AuthRequestMessage
import com.smartrecipes.shared.wearauth.WearAuthCodec
import com.smartrecipes.shared.wearauth.WearAuthPaths
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** [PhoneMessenger] sur MessageClient / CapabilityClient / NodeClient (design §9.1, §9.2). */
@Singleton
class PlayServicesPhoneMessenger @Inject constructor(
    @ApplicationContext private val context: Context,
) : PhoneMessenger {

    private val capabilityClient by lazy { Wearable.getCapabilityClient(context) }
    private val messageClient by lazy { Wearable.getMessageClient(context) }
    private val nodeClient by lazy { Wearable.getNodeClient(context) }

    override suspend fun phoneCapabilityState(): PhoneReachability {
        val connected = safely(emptyList()) { nodeClient.connectedNodes.await() }
        if (connected.isEmpty()) return PhoneReachability.NO_NODE
        return if (phoneNode() == null) PhoneReachability.NODE_WITHOUT_CAPABILITY else PhoneReachability.REACHABLE
    }

    override suspend fun sendAuthRequest(deviceName: String): Boolean {
        val node = phoneNode() ?: return false
        val payload = WearAuthCodec.encodeRequest(
            AuthRequestMessage(requestId = UUID.randomUUID().toString(), deviceName = deviceName),
        )
        return safely(false) {
            messageClient.sendMessage(node.id, WearAuthPaths.REQUEST, payload).await()
            true
        }
    }

    /** Nœud téléphone joignable ayant l'app (préférence au nœud proche), ou null. */
    suspend fun phoneNode(): Node? = safely(null) {
        val nodes = capabilityClient
            .getCapability(WearAuthPaths.CAPABILITY_PHONE, CapabilityClient.FILTER_REACHABLE)
            .await()
            .nodes
        nodes.firstOrNull { it.isNearby } ?: nodes.firstOrNull()
    }

    /** Premier nœud connecté, même sans l'app (pour ouvrir le Play Store sur le téléphone). */
    suspend fun anyConnectedNode(): Node? = safely(null) { nodeClient.connectedNodes.await().firstOrNull() }

    /** Id du nœud de cette montre, envoyé à `redeem-device-session` (§9.3). */
    suspend fun localNodeId(): String? = safely(null) { nodeClient.localNode.await().id }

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
