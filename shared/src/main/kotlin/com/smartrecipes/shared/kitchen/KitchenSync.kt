package com.smartrecipes.shared.kitchen

import kotlinx.serialization.json.Json

/**
 * Cuisine partagée téléphone ↔ montre (Data Layer). Chaque appareil publie son état sous
 * [STATE] (un élément par appareil, remplacé à chaque changement) et adopte celui de l'autre
 * s'il est plus récent ([KitchenEngine.applyRemote]). Sans l'autre appareil, chacun cuisine seul ;
 * l'étape reste partagée par Supabase (`user_recipe_state`).
 */
object KitchenSyncPaths {
    const val STATE = "/kitchen/state"
    const val PREFIX = "/kitchen/"
    const val KEY_PAYLOAD = "payload"
}

object KitchenSnapshotCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(snapshot: KitchenSnapshot): ByteArray =
        json.encodeToString(KitchenSnapshot.serializer(), snapshot).toByteArray()

    fun decode(bytes: ByteArray?): KitchenSnapshot? = bytes?.let {
        runCatching { json.decodeFromString(KitchenSnapshot.serializer(), it.decodeToString()) }.getOrNull()
    }
}
