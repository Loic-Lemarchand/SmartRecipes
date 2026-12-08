package com.smartrecipes.shared.data.repository

import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.data.local.dao.PreferencesDao
import com.smartrecipes.shared.data.local.dao.ProfileDao
import com.smartrecipes.shared.data.local.entity.UserPreferencesEntity
import com.smartrecipes.shared.data.local.entity.WriteOp
import com.smartrecipes.shared.data.mapping.TimeMapping
import com.smartrecipes.shared.data.sync.LocalWriter
import com.smartrecipes.shared.data.sync.SyncCursor
import com.smartrecipes.shared.data.sync.SyncCursorStore
import com.smartrecipes.shared.data.sync.SyncTable
import com.smartrecipes.shared.domain.model.DietFlag
import com.smartrecipes.shared.domain.model.Profile
import com.smartrecipes.shared.domain.model.UnitSystem
import com.smartrecipes.shared.domain.model.UserPreferences
import com.smartrecipes.shared.domain.repository.PreferencesRepository
import com.smartrecipes.shared.domain.repository.ProfileRepository
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * Préférences synchronisées (design §13.1), « Mon frigo » compris. Écrites en UPSERT (registre
 * SyncTable). La file ne garde que le dernier UPSERT d'une ligne : chaque écriture reprend donc les
 * valeurs de la ligne locale qu'elle ne change pas (le frigo pour [update], le reste pour
 * [updateFridge]), sinon l'une effacerait l'autre avant l'envoi.
 */
class PreferencesRepositoryImpl(
    private val dao: PreferencesDao,
    private val localWriter: LocalWriter,
    private val currentUser: CurrentUserProvider,
    private val cursors: SyncCursorStore,
    private val json: Json = Json { encodeDefaults = true }
) : PreferencesRepository {

    override fun observePreferences(): Flow<UserPreferences> = dao.observeAll().map { rows ->
        val me = currentUser.currentUserId()
        rows.firstOrNull { it.ownerId == me?.toString() }?.toDomain() ?: defaultPrefs(me ?: UUID(0, 0))
    }

    override suspend fun update(preferences: UserPreferences) {
        localWriter.write {
            val stored = dao.find(preferences.ownerId.toString())
            val entity = preferences.toEntity(updatedAt)
                .copy(fridgeItems = stored?.fridgeItems ?: preferences.fridgeItems)
            dao.upsert(entity)
            enqueue(
                SyncTable.USER_PREFERENCES,
                entity.ownerId,
                WriteOp.UPSERT,
                payload(entity, allColumns = true)
            )
        }
    }

    override suspend fun updateFridge(transform: (List<String>) -> List<String>): List<String>? {
        val owner = currentUser.currentUserId() ?: return null
        return localWriter.write {
            val stored = dao.find(owner.toString())
            val base = stored ?: defaultPrefs(owner).toEntity(updatedAt)
            val items = transform(base.fridgeItems).map { it.take(MAX_FRIDGE_ITEM_LENGTH) }.take(MAX_FRIDGE_ITEMS)
            if (stored == null || items != stored.fridgeItems) {
                val entity = base.copy(fridgeItems = items, updatedAt = updatedAt)
                dao.upsert(entity)
                // Ligne pas encore tirée : n'envoyer que le frigo, pour ne pas écraser les
                // préférences du compte par les valeurs par défaut.
                enqueue(SyncTable.USER_PREFERENCES, entity.ownerId, WriteOp.UPSERT, payload(entity, stored != null))
            }
            items
        }
    }

    override suspend fun clearLocalCopy() {
        // Curseur d'abord : quoi qu'il arrive ensuite, le prochain pull relit la ligne du compte.
        cursors.set(SyncTable.USER_PREFERENCES, SyncCursor.initial())
        dao.clear()
    }

    private fun payload(entity: UserPreferencesEntity, allColumns: Boolean): String {
        val obj = buildJsonObject {
            put("id", JsonPrimitive(entity.ownerId))
            put("owner_id", JsonPrimitive(entity.ownerId))
            if (allColumns) {
                put("unit_system", JsonPrimitive(entity.unitSystem))
                entity.language?.let { put("language", JsonPrimitive(it)) }
                put("default_servings", JsonPrimitive(entity.defaultServings))
                put("smart_collections_enabled", JsonPrimitive(entity.smartCollectionsEnabled))
            }
            put("fridge_items", JsonArray(entity.fridgeItems.map(::JsonPrimitive)))
            put("updated_at", JsonPrimitive(TimeMapping.millisToIso(entity.updatedAt)))
        }
        return json.encodeToString(JsonObject.serializer(), obj)
    }

    private fun defaultPrefs(owner: UUID) = UserPreferences(
        ownerId = owner, unitSystem = UnitSystem.METRIC, language = "fr", defaultServings = 4,
        dietFlags = emptySet(), pantryStaples = emptySet(), smartCollectionsEnabled = false,
        clipboardImportEnabled = true, updatedAt = Instant.EPOCH
    )

    private fun UserPreferences.toEntity(updatedAt: Long) = UserPreferencesEntity(
        ownerId = ownerId.toString(), unitSystem = unitSystem.name, language = language,
        defaultServings = defaultServings, dietFlags = dietFlags.map { it.name },
        pantryStaples = pantryStaples.toList(), smartCollectionsEnabled = smartCollectionsEnabled,
        clipboardImportEnabled = clipboardImportEnabled, updatedAt = updatedAt, deletedAt = null,
        fridgeItems = fridgeItems
    )

    private fun UserPreferencesEntity.toDomain() = UserPreferences(
        ownerId = UUID.fromString(ownerId),
        unitSystem = runCatching { UnitSystem.valueOf(unitSystem) }.getOrDefault(UnitSystem.METRIC),
        language = language, defaultServings = defaultServings,
        dietFlags = dietFlags.mapNotNull { runCatching { DietFlag.valueOf(it) }.getOrNull() }.toSet(),
        pantryStaples = pantryStaples.toSet(), smartCollectionsEnabled = smartCollectionsEnabled,
        clipboardImportEnabled = clipboardImportEnabled,
        updatedAt = TimeMapping.millisToInstant(updatedAt),
        fridgeItems = fridgeItems
    )

    companion object {
        /** Limites de la base (`user_preferences.fridge_items`) : 200 aliments, 16 000 caractères. */
        const val MAX_FRIDGE_ITEMS = 200
        const val MAX_FRIDGE_ITEM_LENGTH = 80
    }
}

/** Profil public minimal (design §13.1). Écrit en PATCH (jamais UPSERT, registre SyncTable). */
class ProfileRepositoryImpl(
    private val dao: ProfileDao,
    private val localWriter: LocalWriter,
    private val currentUser: CurrentUserProvider,
    private val json: Json = Json { encodeDefaults = true }
) : ProfileRepository {

    /** Le sien : les profils des membres de sa famille ou de ses groupes sont aussi dans la table (S28). */
    override fun observeProfile(): Flow<Profile?> = dao.observeAll().map { rows ->
        val me = currentUser.currentUserId()?.toString()
        rows.firstOrNull { it.id == me }?.toDomain()
    }

    override suspend fun updateUsername(username: String) {
        val ownerId = currentUser.currentUserId() ?: return
        localWriter.write {
            dao.find(ownerId.toString())?.let { dao.upsert(it.copy(username = username, updatedAt = updatedAt)) }
            val payload = buildJsonObject {
                put("id", JsonPrimitive(ownerId.toString()))
                put("pseudo", JsonPrimitive(username))
                put("updated_at", JsonPrimitive(TimeMapping.millisToIso(updatedAt)))
            }
            enqueue(
                SyncTable.PROFILES,
                ownerId.toString(),
                WriteOp.PATCH,
                json.encodeToString(JsonObject.serializer(), payload)
            )
        }
    }

    private fun com.smartrecipes.shared.data.local.entity.ProfileEntity.toDomain() = Profile(
        id = UUID.fromString(id),
        username = username,
        avatarUrl = avatarUrl,
        createdAt = TimeMapping.millisToInstant(createdAt),
        updatedAt = TimeMapping.millisToInstant(updatedAt)
    )
}
