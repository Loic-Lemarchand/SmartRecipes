package com.smartrecipes.mobile.wear

import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import com.smartrecipes.shared.logging.AppLogger
import com.smartrecipes.shared.wearauth.WearAuthCodec
import com.smartrecipes.shared.wearauth.WearAuthPaths

/**
 * Reçoit les messages Data Layer de la montre (design §9.1). Seul `/auth/request` est attendu ;
 * tout autre chemin ou message mal formé est ignoré (`wear_msg_invalid`, sans contenu).
 * Délègue immédiatement à [WatchAuthWorker].
 */
class AuthRequestListenerService : WearableListenerService() {

    override fun onMessageReceived(messageEvent: MessageEvent) {
        if (messageEvent.path != WearAuthPaths.REQUEST) {
            AppLogger.warn("wear_msg_invalid")
            return
        }
        val request = WearAuthCodec.decodeRequest(messageEvent.data)
        if (request == null) {
            AppLogger.warn("wear_msg_invalid")
            return
        }
        WatchAuthWorker.enqueue(applicationContext, messageEvent.sourceNodeId, request.requestId)
    }
}
