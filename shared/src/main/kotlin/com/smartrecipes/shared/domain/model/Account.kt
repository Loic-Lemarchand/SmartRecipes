package com.smartrecipes.shared.domain.model

import java.time.Instant

/** Profil public minimal de l'utilisateur (design §13.1). */
data class Profile(
    val id: UserId,
    val username: String,
    val avatarUrl: String?,
    val createdAt: Instant,
    val updatedAt: Instant
)

/** Préférences synchronisées de l'utilisateur (design §13.1). */
data class UserPreferences(
    val ownerId: UserId,
    val unitSystem: UnitSystem,
    val language: String?,
    val defaultServings: Int,
    val dietFlags: Set<DietFlag>,
    val pantryStaples: Set<String>,
    val smartCollectionsEnabled: Boolean,
    val clipboardImportEnabled: Boolean,
    val updatedAt: Instant,
    /** « Mon frigo », dans l'ordre de saisie : suit le compte d'un appareil à l'autre. */
    val fridgeItems: List<String> = emptyList()
)

/** Session d'un appareil lié (téléphone ou montre), design §3.3, §4.6. */
data class DeviceSession(
    val id: DeviceSessionId,
    val ownerId: UserId,
    val deviceName: String?,
    val device: CookDevice,
    val lastSeenAt: Instant?,
    val revokedAt: Instant?,
    val createdAt: Instant,
    val updatedAt: Instant
)
