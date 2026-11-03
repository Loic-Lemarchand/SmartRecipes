package com.smartrecipes.shared.data.sync

import com.smartrecipes.shared.data.local.dao.PendingWriteDao
import com.smartrecipes.shared.data.local.entity.PendingWriteEntity

/** Classe d'échec d'un envoi (design §7.3). */
enum class PushFailureClass { TRANSIENT, SESSION, DEFINITIVE }

/** Résultat de l'envoi d'une ligne ou d'un lot. */
sealed interface PushResult {
    data object Success : PushResult
    data class Failure(val failureClass: PushFailureClass, val code: String) : PushResult
}

/**
 * Écrivain distant abstrait (PostgREST). Un envoi de lot est UNE instruction : en cas d'échec
 * définitif, l'appelant isole ligne par ligne (design §7.3). Implémenté en data.
 */
interface RemoteWriter {
    /** Envoie un lot d'écritures de même table et même op. */
    suspend fun sendBatch(table: String, op: String, rows: List<PendingWriteEntity>): PushResult

    /** Envoie une seule écriture (utilisé pour l'isolement d'un rejet de lot). */
    suspend fun sendOne(row: PendingWriteEntity): PushResult

    /** Tente un rafraîchissement de session (HTTP 401). */
    suspend fun refreshSession(): Boolean
}

/** Issue d'un passage de push. */
data class PushOutcome(val pushed: Int, val rejected: Int, val retry: Boolean, val sessionExpired: Boolean)

/**
 * Logique d'envoi de la file (design §7.3), pure et testable. Lots de 100 par (table, op) dans
 * l'ordre `seq` ; isolement d'un rejet dans un lot (renvoi ligne par ligne) ; classification des
 * erreurs ; un 401 déclenche un refresh puis un nouvel essai.
 */
class PushRunner(
    private val dao: PendingWriteDao,
    private val writer: RemoteWriter,
    private val batchSize: Int = BATCH_SIZE
) {

    suspend fun runOnce(): PushOutcome {
        var pushed = 0
        var rejected = 0

        val all = dao.allOrdered()
        if (all.isEmpty()) return PushOutcome(0, 0, retry = false, sessionExpired = false)

        // Regrouper en lots consécutifs de même (table, op), max batchSize, en conservant l'ordre seq.
        var index = 0
        while (index < all.size) {
            val first = all[index]
            val batch = mutableListOf(first)
            var j = index + 1
            while (j < all.size && batch.size < batchSize && sameBatch(first, all[j])) {
                batch.add(all[j])
                j++
            }
            index = j

            when (val result = sendWithIsolation(first.tableName, first.op.name, batch)) {
                is BatchOutcome.AllOk -> pushed += result.count
                is BatchOutcome.PartialReject -> {
                    pushed += result.pushed
                    rejected += result.rejected
                }
                is BatchOutcome.Transient -> return PushOutcome(pushed, rejected, retry = true, sessionExpired = false)
                is BatchOutcome.SessionExpired -> return PushOutcome(
                    pushed,
                    rejected,
                    retry = true,
                    sessionExpired = true
                )
            }
        }
        return PushOutcome(pushed, rejected, retry = false, sessionExpired = false)
    }

    private sealed interface BatchOutcome {
        data class AllOk(val count: Int) : BatchOutcome
        data class PartialReject(val pushed: Int, val rejected: Int) : BatchOutcome
        data object Transient : BatchOutcome
        data object SessionExpired : BatchOutcome
    }

    private suspend fun sendWithIsolation(table: String, op: String, batch: List<PendingWriteEntity>): BatchOutcome {
        when (val r = writer.sendBatch(table, op, batch)) {
            is PushResult.Success -> {
                batch.forEach { dao.deleteBySeq(it.seq) }
                return BatchOutcome.AllOk(batch.size)
            }
            is PushResult.Failure -> when (r.failureClass) {
                PushFailureClass.TRANSIENT -> return BatchOutcome.Transient
                PushFailureClass.SESSION -> {
                    val refreshed = writer.refreshSession()
                    return if (refreshed) sendWithIsolation(table, op, batch) else BatchOutcome.SessionExpired
                }
                PushFailureClass.DEFINITIVE -> Unit // isoler ci-dessous
            }
        }

        // Lot de plus d'une ligne échouant définitivement : renvoyer ligne par ligne (§7.3).
        if (batch.size == 1) {
            dao.deleteBySeq(batch.first().seq)
            return BatchOutcome.PartialReject(pushed = 0, rejected = 1)
        }
        var pushed = 0
        var rejected = 0
        for (row in batch) {
            when (sendIsolated(row)) {
                RowOutcome.PUSHED -> pushed++
                RowOutcome.REJECTED -> rejected++
                RowOutcome.TRANSIENT -> return BatchOutcome.Transient
                RowOutcome.SESSION_EXPIRED -> return BatchOutcome.SessionExpired
            }
        }
        return BatchOutcome.PartialReject(pushed, rejected)
    }

    private enum class RowOutcome { PUSHED, REJECTED, TRANSIENT, SESSION_EXPIRED }

    /**
     * Envoi d'une ligne isolée. Succès → supprimée de la file ; rejet définitif (ou échec après
     * refresh de session) → supprimée et comptée rejetée ; transitoire → laissée en file.
     */
    private suspend fun sendIsolated(row: PendingWriteEntity): RowOutcome {
        val result = when (val one = writer.sendOne(row)) {
            is PushResult.Success -> one
            is PushResult.Failure -> when (one.failureClass) {
                PushFailureClass.TRANSIENT -> return RowOutcome.TRANSIENT
                PushFailureClass.SESSION ->
                    if (writer.refreshSession()) writer.sendOne(row) else return RowOutcome.SESSION_EXPIRED
                PushFailureClass.DEFINITIVE -> one
            }
        }
        dao.deleteBySeq(row.seq)
        return if (result is PushResult.Success) RowOutcome.PUSHED else RowOutcome.REJECTED
    }

    /** Deux écritures consécutives partent dans le même lot si elles visent la même (table, op). */
    private fun sameBatch(first: PendingWriteEntity, next: PendingWriteEntity): Boolean =
        next.tableName == first.tableName && next.op == first.op

    companion object {
        const val BATCH_SIZE = 100
    }
}
