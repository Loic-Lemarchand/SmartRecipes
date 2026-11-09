package com.smartrecipes.shared.kitchen

import android.content.Context
import android.net.Uri
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataItem
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.PutDataRequest
import com.google.android.gms.wearable.Wearable
import com.smartrecipes.shared.logging.AppLogger
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/**
 * Relie la cuisine de cet appareil à celle de l'autre (téléphone ↔ montre) par la Data Layer :
 * publie l'état local à chaque changement de recette, d'étape ou de minuteur (jamais à chaque
 * seconde : les minuteurs sont en temps absolu) et adopte l'état de l'autre appareil s'il est plus
 * récent. Sans l'autre appareil, l'élément reste local : coût négligeable.
 */
class KitchenDataLayerBridge(
    private val context: Context,
    private val engine: KitchenEngine,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
) {
    private val started = AtomicBoolean(false)

    @Volatile
    private var localNodeId: String? = null

    /** Révision reçue de l'autre appareil : inutile de la lui renvoyer. */
    @Volatile
    private var lastRemoteRevision = -1L

    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            refresh()
            engine.state
                .map { it.snapshot() }
                .distinctUntilChangedBy { it.revision }
                .filter { it.revision > 0 && it.revision != lastRemoteRevision }
                .collect(::publish)
        }
    }

    /**
     * Relit l'état publié (ouverture de l'application, retour au premier plan) et adopte le plus
     * récent des deux appareils, LE NÔTRE COMPRIS (2026-11-09). Au redémarrage, l'état d'ici repart
     * de zéro : en ignorant notre dernier état publié (« cuisine terminée »), l'ancienne cuisine
     * encore publiée par l'autre appareil semblait plus récente et revenait à chaque ouverture.
     */
    suspend fun refresh() {
        safely("kitchen_refresh_failed") {
            localNode()
            val uri = Uri.Builder().scheme(PutDataRequest.WEAR_URI_SCHEME).path(KitchenSyncPaths.STATE).build()
            val items = Wearable.getDataClient(context).getDataItems(uri, DataClient.FILTER_LITERAL).await()
            try {
                newest(items.mapNotNull(::decode))?.let(::adopt)
            } finally {
                items.release()
            }
        }
    }

    /** Événements reçus par le `WearableListenerService` de l'application. */
    fun onDataChanged(events: DataEventBuffer) {
        val self = localNodeId
        events.forEach { event ->
            val item = event.dataItem
            if (event.type != DataEvent.TYPE_CHANGED || item.uri.path != KitchenSyncPaths.STATE) return@forEach
            if (self != null && item.uri.host == self) return@forEach
            decode(item)?.let(::adopt) ?: AppLogger.warn("wear_msg_invalid")
        }
    }

    private fun adopt(snapshot: KitchenSnapshot) {
        if (engine.applyRemote(snapshot)) lastRemoteRevision = snapshot.revision
    }

    private fun decode(item: DataItem): KitchenSnapshot? =
        DataMapItem.fromDataItem(item).dataMap.getByteArray(KitchenSyncPaths.KEY_PAYLOAD)
            .let(KitchenSnapshotCodec::decode)

    private suspend fun publish(snapshot: KitchenSnapshot) {
        safely("kitchen_publish_failed") {
            val request = PutDataMapRequest.create(KitchenSyncPaths.STATE).apply {
                dataMap.putByteArray(KitchenSyncPaths.KEY_PAYLOAD, KitchenSnapshotCodec.encode(snapshot))
            }.asPutDataRequest().setUrgent()
            Wearable.getDataClient(context).putDataItem(request).await()
        }
    }

    private suspend fun localNode(): String? = localNodeId
        ?: Wearable.getNodeClient(context).localNode.await().id.also { localNodeId = it }

    private suspend fun safely(code: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            AppLogger.warn("$code type=${e::class.simpleName}")
        }
    }

    internal companion object {
        /** État le plus récent parmi ceux publiés par les deux appareils. */
        fun newest(snapshots: List<KitchenSnapshot>): KitchenSnapshot? = snapshots.maxByOrNull { it.revision }
    }
}
