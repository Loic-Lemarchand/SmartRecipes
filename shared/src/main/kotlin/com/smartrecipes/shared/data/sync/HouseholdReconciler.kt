package com.smartrecipes.shared.data.sync

import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.logging.AppLogger
import java.util.concurrent.atomic.AtomicBoolean

/** Levé par le pull quand une appartenance à une famille ou un groupe arrive ou s'arrête (S28). */
class MembershipSignal {
    private val changed = AtomicBoolean(false)

    fun mark() = changed.set(true)

    /** Vrai une seule fois après [mark]. */
    fun consume(): Boolean = changed.getAndSet(false)
}

/**
 * Après le pull des membres (S28) : si une appartenance a changé, la liste et le planning d'une
 * famille quittée sont effacés de la copie locale, et les tables partagées sont relues depuis le
 * début (une famille rejointe a des lignes plus anciennes que nos curseurs).
 */
class HouseholdReconciler(
    private val signal: MembershipSignal,
    private val wiper: LocalDataWiper,
    private val cursors: SyncCursorStore,
    private val currentUser: CurrentUserProvider
) {
    suspend fun afterTable(table: String) {
        if (table != SyncTable.HOUSEHOLD_MEMBERS || !signal.consume()) return
        val me = currentUser.currentUserId()?.toString() ?: return
        val removed = wiper.purgeDepartedFamilies(me)
        SyncTable.FAMILY_SHARED.forEach { cursors.set(it, SyncCursor.initial()) }
        AppLogger.info("household_membership_changed purged=$removed")
    }
}
