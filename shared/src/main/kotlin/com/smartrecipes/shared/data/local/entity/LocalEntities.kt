package com.smartrecipes.shared.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Opération d'écriture en attente (design §7.2).
 * - [UPSERT] : ligne complète (création ou édition).
 * - [PATCH] : sous-ensemble de colonnes d'une ligne déjà présente côté serveur.
 * - [ENSURE_THEN_PATCH] : réservé à `user_recipe_state` (crée la ligne par défaut si absente,
 *   puis applique les colonnes).
 */
enum class WriteOp { UPSERT, PATCH, ENSURE_THEN_PATCH }

/**
 * File des écritures en attente (design §7.2). Une seule ligne par `(table_name, row_id)`
 * (coalescence), `seq` conservé pour préserver l'ordre parent → enfant.
 */
@Entity(
    tableName = "pending_writes",
    indices = [Index(value = ["table_name", "row_id"], unique = true)]
)
data class PendingWriteEntity(
    @PrimaryKey(autoGenerate = true) val seq: Long = 0,
    @ColumnInfo(name = "table_name") val tableName: String,
    @ColumnInfo(name = "row_id") val rowId: String,
    val op: WriteOp,
    val payload: String,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    val attempts: Int = 0,
    @ColumnInfo(name = "next_attempt_at") val nextAttemptAt: Long = 0,
    @ColumnInfo(name = "last_error") val lastError: String? = null,
    /**
     * Compte qui a fait l'écriture (S28) : un article de la liste de la famille garde l'`owner_id`
     * du membre qui l'a ajouté. Null pour les écritures d'avant la version 4 (lu alors dans le JSON).
     */
    @ColumnInfo(name = "account_id") val accountId: String? = null
)

/**
 * Fichier image à téléverser avant les écritures qui le référencent (design §7.1, §10.6).
 */
@Entity(tableName = "pending_uploads")
data class PendingUploadEntity(
    @PrimaryKey @ColumnInfo(name = "storage_path") val storagePath: String,
    @ColumnInfo(name = "local_file") val localFile: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "attempts") val attempts: Int = 0
)

/** Curseur de synchronisation incrémentale par table (design §7.1, §7.4). */
@Entity(tableName = "sync_cursors")
data class SyncCursorEntity(
    @PrimaryKey @ColumnInfo(name = "table_name") val tableName: String,
    @ColumnInfo(name = "cursor_synced_at") val cursorSyncedAt: Long,
    @ColumnInfo(name = "cursor_id") val cursorId: String,
    @ColumnInfo(name = "last_full_sync_at") val lastFullSyncAt: Long?
)

/** Travail d'import en arrière-plan (téléphone uniquement, jamais synchronisé, design §7.1, §10.1). */
@Entity(tableName = "import_jobs")
data class ImportJobEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "source_type") val sourceType: String,
    @ColumnInfo(name = "status") val status: String,
    @ColumnInfo(name = "input_ref") val inputRef: String?,
    @ColumnInfo(name = "error_code") val errorCode: String?,
    @ColumnInfo(name = "result_recipe_id") val resultRecipeId: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)

/** Minuteur local à l'appareil, jamais synchronisé (design §7.1, §12). */
@Entity(tableName = "timers")
data class TimerEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "recipe_id") val recipeId: String?,
    @ColumnInfo(name = "step_position") val stepPosition: Int?,
    @ColumnInfo(name = "label") val label: String?,
    @ColumnInfo(name = "total_seconds") val totalSeconds: Int,
    @ColumnInfo(name = "ends_at") val endsAt: Long,
    @ColumnInfo(name = "paused_remaining_seconds") val pausedRemainingSeconds: Int?,
    @ColumnInfo(name = "state") val state: String,
    @ColumnInfo(name = "created_at") val createdAt: Long
)
