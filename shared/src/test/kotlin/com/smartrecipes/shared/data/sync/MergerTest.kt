package com.smartrecipes.shared.data.sync

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Couverture exhaustive de la règle LWW du Merger (design §7.4). */
class MergerTest {

    @Test
    fun `pas d'ecriture en attente, distant vivant - applique le distant`() {
        assertEquals(
            Merger.Decision.ApplyRemoteUpsert,
            Merger.decide(remoteUpdatedAt = 100, remoteDeleted = false, pendingUpdatedAt = null),
        )
    }

    @Test
    fun `pas d'ecriture en attente, distant supprime - applique la suppression`() {
        assertEquals(
            Merger.Decision.ApplyRemoteDelete,
            Merger.decide(remoteUpdatedAt = 100, remoteDeleted = true, pendingUpdatedAt = null),
        )
    }

    @Test
    fun `ecriture locale plus recente - conserve le local`() {
        assertEquals(
            Merger.Decision.KeepLocal,
            Merger.decide(remoteUpdatedAt = 100, remoteDeleted = false, pendingUpdatedAt = 200),
        )
    }

    @Test
    fun `ecriture locale plus ancienne - applique le distant`() {
        assertEquals(
            Merger.Decision.ApplyRemoteUpsert,
            Merger.decide(remoteUpdatedAt = 200, remoteDeleted = false, pendingUpdatedAt = 100),
        )
    }

    @Test
    fun `egalite - le serveur gagne (applique le distant)`() {
        assertEquals(
            Merger.Decision.ApplyRemoteUpsert,
            Merger.decide(remoteUpdatedAt = 150, remoteDeleted = false, pendingUpdatedAt = 150),
        )
    }

    @Test
    fun `suppression distante avec ecriture en attente plus ancienne - applique la suppression`() {
        assertEquals(
            Merger.Decision.ApplyRemoteDelete,
            Merger.decide(remoteUpdatedAt = 300, remoteDeleted = true, pendingUpdatedAt = 100),
        )
    }

    @Test
    fun `ecriture en attente sur une ligne supprimee a distance mais plus recente - conserve le local`() {
        // Le local (ex. recréation/édition) est plus récent que le tombstone distant : on le garde,
        // il sera poussé et tranché par le serveur.
        assertEquals(
            Merger.Decision.KeepLocal,
            Merger.decide(remoteUpdatedAt = 100, remoteDeleted = true, pendingUpdatedAt = 500),
        )
    }
}
