package com.smartrecipes.mobile.wear

import android.content.Context
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.WearableListenerService
import com.smartrecipes.mobile.cooking.CookingSessionManager
import com.smartrecipes.shared.data.sync.PulledTables
import com.smartrecipes.shared.data.sync.SyncTable
import com.smartrecipes.shared.kitchen.KitchenDataLayerBridge
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object PhoneKitchenSyncModule {

    /** Cuisine du téléphone partagée avec la montre (recette, étape, minuteurs). */
    @Provides
    @Singleton
    fun provideKitchenBridge(
        @ApplicationContext context: Context,
        kitchen: CookingSessionManager
    ): KitchenDataLayerBridge = KitchenDataLayerBridge(context, kitchen)

    /** `device_sessions` n'est pas tirée : l'écran « Appareils connectés » la lit en direct. */
    @Provides
    @Singleton
    fun providePulledTables(): PulledTables = PulledTables(SyncTable.pullOrder - SyncTable.DEVICE_SESSIONS)
}

/** Cuisine publiée par la montre (`/kitchen/state`) : adoptée si elle est plus récente. */
@AndroidEntryPoint
class KitchenListenerService : WearableListenerService() {

    @Inject lateinit var bridge: KitchenDataLayerBridge

    override fun onCreate() {
        super.onCreate()
        bridge.start()
    }

    override fun onDataChanged(dataEvents: DataEventBuffer) = bridge.onDataChanged(dataEvents)
}
