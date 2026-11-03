package com.smartrecipes.shared.data.sync

/**
 * Règle de fusion last-write-wins, pure et testée unitairement (design §7.4). Décide, pour une
 * ligne distante reçue (pull ou Realtime), s'il faut conserver la version locale en attente ou
 * appliquer la version distante.
 *
 * Règles :
 * 1. S'il existe une écriture en attente `p` et `p.updatedAt > remote.updatedAt` → conserver le
 *    local (il sera poussé et gagnera côté serveur).
 * 2. Sinon (`p.updatedAt <= remote.updatedAt`, ou pas d'écriture en attente) → appliquer le
 *    distant et supprimer l'écriture en attente sans l'envoyer. À égalité, le serveur gagne
 *    (même départage que le trigger).
 * 3. Application : `remote.deletedAt != null` → suppression physique locale ; sinon upsert.
 */
object Merger {

    /** Décision de fusion pour une ligne. */
    sealed interface Decision {
        /** Appliquer la version distante (upsert local + maj FTS si recette). */
        data object ApplyRemoteUpsert : Decision

        /** Appliquer la suppression distante (suppression physique locale + enfants/FTS). */
        data object ApplyRemoteDelete : Decision

        /** Conserver la version locale en attente (ne rien faire du distant). */
        data object KeepLocal : Decision
    }

    /**
     * @param remoteUpdatedAt `updated_at` de la ligne distante (millisecondes epoch).
     * @param remoteDeleted vrai si la ligne distante porte un `deleted_at`.
     * @param pendingUpdatedAt `updated_at` de l'écriture locale en attente sur cette ligne, ou null.
     */
    fun decide(
        remoteUpdatedAt: Long,
        remoteDeleted: Boolean,
        pendingUpdatedAt: Long?,
    ): Decision {
        // Règle 1 : écriture locale strictement plus récente → on garde le local.
        if (pendingUpdatedAt != null && pendingUpdatedAt > remoteUpdatedAt) {
            return Decision.KeepLocal
        }
        // Règle 2+3 : le distant gagne (ou égalité → serveur gagne).
        return if (remoteDeleted) Decision.ApplyRemoteDelete else Decision.ApplyRemoteUpsert
    }
}
