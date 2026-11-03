package com.smartrecipes.shared.data.remote

import com.smartrecipes.shared.data.remote.dto.DeviceSessionDto
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID

/**
 * Accès distant à `device_sessions` (design §4.6, §9.4, §9.5). Lecture directe (l'écran
 * « Appareils connectés » nécessite le réseau pour révoquer de toute façon) ; écritures
 * UNIQUEMENT via les RPC `register_device_session` / `revoke_device_session`.
 */
class DeviceSessionsDataSource(private val client: SupabaseClient) {

    /** Sessions actives de l'utilisateur courant, `last_seen_at` décroissant (§9.5). */
    suspend fun listActive(): List<DeviceSessionDto> =
        client.from(TABLE).select(Columns.list(RemoteColumns.DEVICE_SESSION)) {
            filter {
                exact("revoked_at", null)
                exact("deleted_at", null)
            }
            order("last_seen_at", Order.DESCENDING)
        }.decodeList<DeviceSessionDto>()

    /** Révoque une session de montre (revoked_at + suppression de sa session Auth), §9.5 cas B. */
    suspend fun revoke(deviceSessionId: UUID) {
        client.postgrest.rpc(
            "revoke_device_session",
            buildJsonObject { put("p_device_session_id", deviceSessionId.toString()) },
        )
    }

    /** Montre : enregistre ou réactive sa ligne après `verifyOtp` (§9.4). */
    suspend fun register(deviceId: UUID, deviceName: String) {
        client.postgrest.rpc(
            "register_device_session",
            buildJsonObject {
                put("p_device_id", deviceId.toString())
                put("p_device_name", deviceName.trim().take(MAX_DEVICE_NAME))
            },
        )
    }

    companion object {
        const val TABLE = "device_sessions"

        /** Limite imposée par la contrainte SQL `char_length(device_name) between 1 and 80`. */
        const val MAX_DEVICE_NAME = 80
    }
}
