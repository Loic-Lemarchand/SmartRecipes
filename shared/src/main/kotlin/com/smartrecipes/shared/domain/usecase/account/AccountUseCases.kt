package com.smartrecipes.shared.domain.usecase.account

import com.smartrecipes.shared.domain.model.Profile
import com.smartrecipes.shared.domain.model.UserPreferences
import com.smartrecipes.shared.domain.repository.AuthRepository
import com.smartrecipes.shared.domain.repository.PreferencesRepository
import com.smartrecipes.shared.domain.repository.ProfileRepository
import kotlinx.coroutines.flow.Flow

/** Observe le profil de l'utilisateur (design §13.1). */
class ObserveProfile(private val repository: ProfileRepository) {
    operator fun invoke(): Flow<Profile?> = repository.observeProfile()
}

/** Observe les préférences synchronisées (design §13.1). */
class ObservePreferences(private val repository: PreferencesRepository) {
    operator fun invoke(): Flow<UserPreferences> = repository.observePreferences()
}

/** Met à jour les préférences (design §13.1). */
class UpdatePreferences(private val repository: PreferencesRepository) {
    suspend operator fun invoke(preferences: UserPreferences) = repository.update(preferences)
}

/** Déconnecte l'utilisateur (design §7.9). */
class SignOut(private val repository: AuthRepository) {
    suspend operator fun invoke() = repository.signOut()
}
