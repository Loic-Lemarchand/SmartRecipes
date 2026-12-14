package com.smartrecipes.shared.di

import android.content.Context
import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.data.auth.InstallationId
import com.smartrecipes.shared.data.remote.DeviceSessionsDataSource
import com.smartrecipes.shared.data.remote.FunctionsDataSource
import com.smartrecipes.shared.data.sync.LocalDataWiper
import com.smartrecipes.shared.wearauth.DataStoreRegistrationFlag
import com.smartrecipes.shared.wearauth.PhoneAuthResponder
import com.smartrecipes.shared.wearauth.WatchSession
import com.smartrecipes.shared.wearauth.WatchSessionRedeemer
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.OtpType
import io.github.jan.supabase.auth.auth
import javax.inject.Singleton

/**
 * Authentification de la montre via le téléphone (design §9). Le téléphone n'utilise que
 * [PhoneAuthResponder] et [DeviceSessionsDataSource] ; la montre que [WatchSessionRedeemer] et
 * [WatchSession] (Hilt ne construit que les liaisons demandées par chaque application).
 */
@Module
@InstallIn(SingletonComponent::class)
object WearAuthModule {

    @Provides
    @Singleton
    fun provideDeviceSessionsDataSource(client: SupabaseClient): DeviceSessionsDataSource =
        DeviceSessionsDataSource(client)

    @Provides
    @Singleton
    fun providePhoneAuthResponder(
        currentUser: CurrentUserProvider,
        functions: FunctionsDataSource
    ): PhoneAuthResponder = PhoneAuthResponder(
        // Invité (sans compte) : la montre demande un compte, comme si le téléphone était déconnecté.
        isSignedIn = { currentUser.currentUserId() != null && !currentUser.isGuest() },
        createCode = functions::createDeviceSession
    )

    @Provides
    @Singleton
    fun provideWatchSessionRedeemer(
        @ApplicationContext context: Context,
        client: SupabaseClient,
        functions: FunctionsDataSource,
        deviceSessions: DeviceSessionsDataSource,
        installationId: InstallationId
    ): WatchSessionRedeemer = WatchSessionRedeemer(
        redeemCode = functions::redeemDeviceSession,
        verifyOtp = { tokenHash -> client.auth.verifyEmailOtp(OtpType.Email.EMAIL, tokenHash = tokenHash) },
        register = { name -> deviceSessions.register(installationId.get(), name) },
        registrationFlag = DataStoreRegistrationFlag(context)
    )

    @Provides
    @Singleton
    fun provideWatchSession(client: SupabaseClient, wiper: LocalDataWiper): WatchSession =
        WatchSession(client.auth, wiper)
}
