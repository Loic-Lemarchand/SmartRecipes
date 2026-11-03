package com.smartrecipes.shared.data.sync

import com.smartrecipes.shared.data.local.dao.PendingWriteDao
import kotlinx.coroutines.withTimeout

/** Efface les données locales (implémenté par [LocalDataWiper]). */
fun interface Wiper {
    suspend fun wipe()
}

/**
 * Orchestration de la déconnexion sans perte silencieuse (design §7.9, D-17). Tente un push borné
 * dans le temps, puis dépose les écritures restantes dans l'[UnsentWritesVault] avant l'effacement
 * complet via [Wiper]. Aucun écran ni dialogue ajouté.
 */
class SignOutCoordinator(
    private val pendingWriteDao: PendingWriteDao,
    private val pusher: Pusher,
    private val vault: UnsentWritesVault,
    private val wiper: Wiper,
    private val nowMillis: () -> Long,
) {

    /**
     * @param userId utilisateur qui se déconnecte (clé du coffre).
     * @param attemptPush false pour une déconnexion subie (session invalide) : on saute le push.
     * @param pushTimeoutMillis délai maximal du push (10 s par défaut, §7.9).
     */
    suspend fun signOut(
        userId: String,
        attemptPush: Boolean = true,
        pushTimeoutMillis: Long = DEFAULT_PUSH_TIMEOUT,
    ) {
        if (attemptPush) {
            // Échec ou dépassement du délai : on continue (les écritures iront au coffre).
            runCatching { withTimeout(pushTimeoutMillis) { pusher.push() } }
        }

        // Déposer les écritures restantes dans le coffre.
        val remaining = pendingWriteDao.allOrdered()
        if (remaining.isNotEmpty()) {
            vault.store(
                userId,
                remaining.map {
                    VaultEntry(
                        tableName = it.tableName,
                        rowId = it.rowId,
                        op = it.op.name,
                        payload = it.payload,
                        updatedAt = it.updatedAt,
                        seq = it.seq,
                    )
                },
            )
        }

        wiper.wipe()
    }

    companion object {
        const val DEFAULT_PUSH_TIMEOUT = 10_000L
    }
}
