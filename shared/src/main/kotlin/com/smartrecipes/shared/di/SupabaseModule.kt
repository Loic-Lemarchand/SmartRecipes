package com.smartrecipes.shared.di

import android.content.Context
import com.google.crypto.tink.Aead
import com.smartrecipes.shared.config.SupabaseConfig
import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.data.auth.DataStoreSessionBlobStore
import com.smartrecipes.shared.data.auth.EncryptedSessionManager
import com.smartrecipes.shared.data.auth.InstallationId
import com.smartrecipes.shared.data.auth.SessionBlobStore
import com.smartrecipes.shared.data.auth.SupabaseCurrentUserProvider
import com.smartrecipes.shared.data.auth.TinkAeadProvider
import com.smartrecipes.shared.data.remote.FunctionsDataSource
import com.smartrecipes.shared.data.remote.PostgrestDataSource
import com.smartrecipes.shared.data.remote.RealtimeDataSource
import com.smartrecipes.shared.data.remote.StorageDataSource
import com.smartrecipes.shared.data.remote.SupabaseClientFactory
import com.smartrecipes.shared.domain.ai.AiQuotaMeter
import com.smartrecipes.shared.domain.ai.AiQuotaStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.SessionManager
import io.github.jan.supabase.auth.auth
import javax.inject.Singleton

/** Fournit l'accès Supabase et la session chiffrée (design §2.5, §8). */
@Module
@InstallIn(SingletonComponent::class)
object SupabaseModule {

    @Provides
    @Singleton
    fun provideSupabaseConfig(): SupabaseConfig = SupabaseConfig.fromBuildConfig()

    @Provides
    @Singleton
    fun provideAead(@ApplicationContext context: Context): Aead = TinkAeadProvider(context).aead()

    @Provides
    @Singleton
    fun provideSessionBlobStore(@ApplicationContext context: Context): SessionBlobStore =
        DataStoreSessionBlobStore(context)

    @Provides
    @Singleton
    fun provideSessionManager(aead: Aead, store: SessionBlobStore): SessionManager =
        EncryptedSessionManager(aead, store)

    @Provides
    @Singleton
    fun provideInstallationId(@ApplicationContext context: Context): InstallationId = InstallationId(context)

    @Provides
    @Singleton
    fun provideSupabaseClient(config: SupabaseConfig, sessionManager: SessionManager): SupabaseClient =
        SupabaseClientFactory.create(config, sessionManager)

    @Provides
    @Singleton
    fun providePostgrestDataSource(client: SupabaseClient): PostgrestDataSource = PostgrestDataSource(client)

    @Provides
    @Singleton
    fun provideFunctionsDataSource(client: SupabaseClient, quota: AiQuotaMeter): FunctionsDataSource =
        FunctionsDataSource(client, quota = quota)

    /** Quota d'IA du jour, gardé dans les préférences de l'appareil. */
    @Provides
    @Singleton
    fun provideAiQuotaMeter(@ApplicationContext context: Context): AiQuotaMeter {
        val prefs = context.getSharedPreferences("ai_quota", Context.MODE_PRIVATE)
        return AiQuotaMeter(
            object : AiQuotaStore {
                override fun load(): String? = prefs.getString("state", null)
                override fun save(value: String) = prefs.edit().putString("state", value).apply()
            }
        )
    }

    @Provides
    @Singleton
    fun provideStorageDataSource(client: SupabaseClient): StorageDataSource = StorageDataSource(client)

    @Provides
    @Singleton
    fun provideRealtimeDataSource(client: SupabaseClient): RealtimeDataSource = RealtimeDataSource(client)

    @Provides
    @Singleton
    fun provideCurrentUserProvider(client: SupabaseClient): CurrentUserProvider =
        SupabaseCurrentUserProvider(client.auth)
}
