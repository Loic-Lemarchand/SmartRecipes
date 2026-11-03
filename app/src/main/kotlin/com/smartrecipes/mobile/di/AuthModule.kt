package com.smartrecipes.mobile.di

import com.smartrecipes.mobile.auth.AuthRepositoryImpl
import com.smartrecipes.shared.domain.repository.AuthRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import javax.inject.Singleton

/** Fournit les dépendances propres au téléphone (auth) — design §8. */
@Module
@InstallIn(SingletonComponent::class)
object AuthProvidesModule {

    @Provides
    @Singleton
    fun provideAuth(client: SupabaseClient): Auth = client.auth
}

/** Lie l'implémentation d'authentification à l'interface du domaine. */
@Module
@InstallIn(SingletonComponent::class)
abstract class AuthBindsModule {

    @Binds
    @Singleton
    abstract fun bindAuthRepository(impl: AuthRepositoryImpl): AuthRepository
}
