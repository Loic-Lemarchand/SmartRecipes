package com.smartrecipes.wear.cooking

import android.content.Context
import android.net.Uri
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.PutDataRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import com.smartrecipes.shared.logging.AppLogger
import com.smartrecipes.shared.wearcooking.WearCookingCodec
import com.smartrecipes.shared.wearcooking.WearCookingCommand
import com.smartrecipes.shared.wearcooking.WearCookingPaths
import com.smartrecipes.shared.wearcooking.WearCookingState
import com.smartrecipes.wear.auth.PlayServicesPhoneMessenger
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await

/**
 * Cuisine en cours sur le téléphone, vue de la montre (tâche 56) : dernier état publié dans la Data
 * Layer (`/cooking/state`), relu à l'ouverture de l'application et mis à jour par
 * [CookingDataListenerService]. Les commandes partent vers le téléphone (`/cooking/command`).
 */
@Singleton
class WatchCookingRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val messenger: PlayServicesPhoneMessenger
) {
    private val _state = MutableStateFlow(WearCookingState.IDLE)
    val state: StateFlow<WearCookingState> = _state.asStateFlow()

    fun update(state: WearCookingState) {
        _state.value = state
    }

    /** Relit l'élément publié par le téléphone (application ouverte après le début de la cuisine). */
    suspend fun refresh() {
        val uri = Uri.Builder().scheme(PutDataRequest.WEAR_URI_SCHEME).path(WearCookingPaths.STATE).build()
        safely {
            val items = Wearable.getDataClient(context).getDataItems(uri).await()
            try {
                items.firstOrNull()
                    ?.let { DataMapItem.fromDataItem(it).dataMap.getByteArray(WearCookingPaths.KEY_PAYLOAD) }
                    ?.let(WearCookingCodec::decodeState)
                    ?.let(::update)
            } finally {
                items.release()
            }
        }
    }

    /** Envoie une commande au téléphone ; faux s'il est injoignable. */
    suspend fun send(command: WearCookingCommand): Boolean {
        val node = messenger.phoneNode() ?: return false
        return safely {
            Wearable.getMessageClient(context)
                .sendMessage(node.id, WearCookingPaths.COMMAND, WearCookingCodec.encodeCommand(command))
                .await()
            true
        } ?: false
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun <T> safely(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLogger.warn("wear_cooking_unavailable type=${e::class.simpleName}")
        null
    }
}

/** Reçoit les mises à jour de `/cooking/state` publiées par le téléphone. */
@AndroidEntryPoint
class CookingDataListenerService : WearableListenerService() {

    @Inject lateinit var repository: WatchCookingRepository

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        dataEvents.forEach { event ->
            if (event.dataItem.uri.path != WearCookingPaths.STATE) return@forEach
            val state = if (event.type == DataEvent.TYPE_DELETED) {
                WearCookingState.IDLE
            } else {
                DataMapItem.fromDataItem(event.dataItem).dataMap
                    .getByteArray(WearCookingPaths.KEY_PAYLOAD)
                    .let(WearCookingCodec::decodeState)
            }
            if (state == null) AppLogger.warn("wear_msg_invalid") else repository.update(state)
        }
    }
}
