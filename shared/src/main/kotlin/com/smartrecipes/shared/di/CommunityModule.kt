package com.smartrecipes.shared.di

import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.data.community.SupabaseCommunityRepository
import com.smartrecipes.shared.data.local.dao.ProfileDao
import com.smartrecipes.shared.data.remote.FunctionsDataSource
import com.smartrecipes.shared.data.sync.SyncCoordinator
import com.smartrecipes.shared.domain.community.CommunityRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.jan.supabase.SupabaseClient
import javax.inject.Singleton

/** Communauté (community.md) : en ligne, sans base locale. */
@Module
@InstallIn(SingletonComponent::class)
object CommunityModule {

    @Provides
    @Singleton
    fun provideCommunityRepository(
        client: SupabaseClient,
        functions: FunctionsDataSource,
        sync: SyncCoordinator,
        profiles: ProfileDao,
        currentUser: CurrentUserProvider
    ): CommunityRepository = SupabaseCommunityRepository(client, functions, sync, profiles, currentUser)
}
