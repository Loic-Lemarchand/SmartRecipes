package com.smartrecipes.shared.domain.usecase.sync

import com.smartrecipes.shared.domain.model.SyncStatus
import com.smartrecipes.shared.domain.repository.SyncRepository
import kotlinx.coroutines.flow.Flow

/** Déclenche une synchronisation immédiate (design §7.7). */
class SyncNow(private val repository: SyncRepository) {
    suspend operator fun invoke() = repository.syncNow()
}

/** Observe l'état de synchronisation exposé à l'UI (design §7.7). */
class ObserveSyncStatus(private val repository: SyncRepository) {
    operator fun invoke(): Flow<SyncStatus> = repository.observeStatus()
}
