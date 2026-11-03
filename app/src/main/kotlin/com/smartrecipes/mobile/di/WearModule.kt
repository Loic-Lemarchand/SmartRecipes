package com.smartrecipes.mobile.di

import com.smartrecipes.mobile.wear.PlayServicesWearMessenger
import com.smartrecipes.mobile.wear.WearMessenger
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Data Layer montre côté téléphone (design §9.1). */
@Module
@InstallIn(SingletonComponent::class)
abstract class WearModule {

    @Binds
    @Singleton
    abstract fun bindWearMessenger(impl: PlayServicesWearMessenger): WearMessenger
}
