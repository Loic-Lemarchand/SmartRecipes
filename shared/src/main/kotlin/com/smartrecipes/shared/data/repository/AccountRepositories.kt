package com.smartrecipes.shared.data.repository

import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.data.local.dao.PreferencesDao
import com.smartrecipes.shared.data.local.dao.ProfileDao
import com.smartrecipes.shared.data.local.entity.UserPreferencesEntity
import com.smartrecipes.shared.data.local.entity.WriteOp
import com.smartrecipes.shared.data.mapping.TimeMapping
import com.smartrecipes.shared.data.sync.LocalWriter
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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/** Préférences synchronisées (design §13.1). Écrites en UPSERT (registre SyncTable). */
class PreferencesRepositoryImpl(
    private val dao: PreferencesDao,
    private val localWriter: LocalWriter,
    private val currentUser: CurrentUserProvider,
    private val json: Json = Json { encodeDefaults = true }
) : PreferencesRepository {

    override fun observePreferences(): Flow<UserPreferences> = dao.observe().map { it?.toDomain() ?: defaultPrefs() }

    override suspend fun update(preferences: UserPreferences) {
        localWriter.write {
            val entity = preferences.toEntity(updatedAt)
            dao.upsert(entity)
            val payload = buildJsonObject {
                put("id", JsonPrimitive(preferences.ownerId.toString()))
                put("owner_id", JsonPrimitive(preferences.ownerId.toString()))
                put("unit_system", JsonPrimitive(preferences.unitSystem.name))
                preferences.language?.let { put("language", JsonPrimitive(it)) }
                put("default_servings", JsonPrimitive(preferences.defaultServings))
                put("smart_collections_enabled", JsonPrimitive(preferences.smartCollectionsEnabled))
                put("updated_at", JsonPrimitive(TimeMapping.millisToIso(updatedAt)))
            }
            enqueue(
                SyncTable.USER_PREFERENCES,
                preferences.ownerId.toString(),
                WriteOp.UPSERT,
                json.encodeToString(JsonObject.serializer(), payload)
            )
        }
    }

    private fun defaultPrefs(): UserPreferences {
        val owner = currentUser.currentUserId() ?: UUID(0, 0)
        return UserPreferences(
            ownerId = owner, unitSystem = UnitSystem.METRIC, language = "fr", defaultServings = 4,
            dietFlags = emptySet(), pantryStaples = emptySet(), smartCollectionsEnabled = false,
            clipboardImportEnabled = true, updatedAt = Instant.EPOCH
        )
    }

    private fun UserPreferences.toEntity(updatedAt: Long) = UserPreferencesEntity(
        ownerId = ownerId.toString(), unitSystem = unitSystem.name, language = language,
        defaultServings = defaultServings, dietFlags = dietFlags.map { it.name },
        pantryStaples = pantryStaples.toList(), smartCollectionsEnabled = smartCollectionsEnabled,
        clipboardImportEnabled = clipboardImportEnabled, updatedAt = updatedAt, deletedAt = null
    )

    private fun UserPreferencesEntity.toDomain() = UserPreferences(
        ownerId = UUID.fromString(ownerId),
        unitSystem = runCatching { UnitSystem.valueOf(unitSystem) }.getOrDefault(UnitSystem.METRIC),
        language = language, defaultServings = defaultServings,
        dietFlags = dietFlags.mapNotNull { runCatching { DietFlag.valueOf(it) }.getOrNull() }.toSet(),
        pantryStaples = pantryStaples.toSet(), smartCollectionsEnabled = smartCollectionsEnabled,
        clipboardImportEnabled = clipboardImportEnabled,
        updatedAt = TimeMapping.millisToInstant(updatedAt)
    )
}

/** Profil public minimal (design §13.1). Écrit en PATCH (jamais UPSERT, registre SyncTable). */
class ProfileRepositoryImpl(
    private val dao: ProfileDao,
    private val localWriter: LocalWriter,
    private val currentUser: CurrentUserProvider,
    private val json: Json = Json { encodeDefaults = true }
) : ProfileRepository {

    override fun observeProfile(): Flow<Profile?> = dao.observe().map { it?.toDomain() }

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
