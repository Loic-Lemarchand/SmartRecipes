package com.smartrecipes.shared.di

import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.data.household.SupabaseHouseholdRepository
import com.smartrecipes.shared.data.local.dao.HouseholdDao
import com.smartrecipes.shared.data.local.dao.ProfileDao
import com.smartrecipes.shared.data.sync.SyncCoordinator
import com.smartrecipes.shared.domain.household.HouseholdRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.jan.supabase.SupabaseClient
import javax.inject.Singleton

/** Familles et groupes (S28). */
@Module
@InstallIn(SingletonComponent::class)
object HouseholdModule {

    @Provides
    @Singleton
    fun provideHouseholdRepository(
        client: SupabaseClient,
        households: HouseholdDao,
        profiles: ProfileDao,
        currentUser: CurrentUserProvider,
        sync: SyncCoordinator
    ): HouseholdRepository = SupabaseHouseholdRepository(client, households, profiles, currentUser, sync)
}
