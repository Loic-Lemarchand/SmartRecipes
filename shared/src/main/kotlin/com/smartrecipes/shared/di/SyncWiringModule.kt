package com.smartrecipes.shared.di

import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.data.local.SmartRecipesDatabase
import com.smartrecipes.shared.data.local.dao.PendingWriteDao
import com.smartrecipes.shared.data.sync.HouseholdReconciler
import com.smartrecipes.shared.data.sync.LocalDataWiper
import com.smartrecipes.shared.data.sync.MembershipSignal
import com.smartrecipes.shared.data.sync.MergeApplier
import com.smartrecipes.shared.data.sync.PostgrestRemoteGateway
import com.smartrecipes.shared.data.sync.PulledRowCache
import com.smartrecipes.shared.data.sync.PulledTables
import com.smartrecipes.shared.data.sync.PushRunner
import com.smartrecipes.shared.data.sync.Pusher
import com.smartrecipes.shared.data.sync.RemoteGateway
import com.smartrecipes.shared.data.sync.RemoteWriter
import com.smartrecipes.shared.data.sync.RoomMergeApplier
import com.smartrecipes.shared.data.sync.SupabaseRemoteWriter
import com.smartrecipes.shared.data.sync.SyncCoordinator
import com.smartrecipes.shared.data.sync.SyncCursorStore
import com.smartrecipes.shared.data.sync.SyncEngine
import com.smartrecipes.shared.data.sync.SyncStatusStore
import com.smartrecipes.shared.data.sync.SyncTable
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.jan.supabase.SupabaseClient
import javax.inject.Singleton

/** Branchement du push et du pull sur Supabase (design §7.3, §7.4). */
@Module
@InstallIn(SingletonComponent::class)
object SyncWiringModule {

    @Provides
    @Singleton
    fun provideRemoteWriter(client: SupabaseClient): RemoteWriter = SupabaseRemoteWriter(client)

    @Provides
    @Singleton
    fun providePushRunner(dao: PendingWriteDao, writer: RemoteWriter): PushRunner = PushRunner(dao, writer)

    @Provides
    @Singleton
    fun providePulledRowCache(): PulledRowCache = PulledRowCache()

    @Provides
    @Singleton
    fun provideRemoteGateway(client: SupabaseClient, cache: PulledRowCache): RemoteGateway =
        PostgrestRemoteGateway(client, cache)

    @Provides
    @Singleton
    fun provideMembershipSignal(): MembershipSignal = MembershipSignal()

    @Provides
    @Singleton
    fun provideMergeApplier(
        db: SmartRecipesDatabase,
        cache: PulledRowCache,
        membership: MembershipSignal
    ): MergeApplier = RoomMergeApplier(db, cache, membership = membership)

    @Provides
    @Singleton
    fun provideHouseholdReconciler(
        membership: MembershipSignal,
        wiper: LocalDataWiper,
        cursors: SyncCursorStore,
        currentUser: CurrentUserProvider
    ): HouseholdReconciler = HouseholdReconciler(membership, wiper, cursors, currentUser)

    @Provides
    @Singleton
    fun provideSyncEngine(
        gateway: RemoteGateway,
        applier: MergeApplier,
        cursors: SyncCursorStore,
        pushRunner: PushRunner,
        pulled: PulledTables,
        households: HouseholdReconciler
    ): SyncEngine = SyncEngine(
        gateway = gateway,
        applier = applier,
        cursors = cursors,
        pusher = Pusher { pushRunner.runOnce() },
        tables = SyncTable.pullOrder.filter { it in pulled.tables },
        afterTable = households::afterTable
    )

    @Provides
    @Singleton
    fun provideSyncCoordinator(
        engine: SyncEngine,
        pushRunner: PushRunner,
        dao: PendingWriteDao,
        currentUser: CurrentUserProvider,
        status: SyncStatusStore,
        cursors: SyncCursorStore
    ): SyncCoordinator = SyncCoordinator(
        engine,
        pushRunner,
        dao,
        currentUser,
        status,
        isFirstDownload = { cursors.get(SyncTable.RECIPES).syncedAtMillis == 0L }
    )
}
