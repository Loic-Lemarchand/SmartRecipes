package com.smartrecipes.shared.data.account

import com.smartrecipes.shared.data.sync.Wiper

/** Résultat d'une tentative de suppression de compte (design §13.2). */
sealed interface DeleteAccountResult {
    data object Success : DeleteAccountResult
    data object InvalidConfirmation : DeleteAccountResult
    data class ServerError(val retryable: Boolean) : DeleteAccountResult
}

/**
 * Orchestration de la suppression de compte (design §6.5, §13.2, EX-63). Exige la confirmation
 * exacte « SUPPRIMER ». N'efface le cache local (via [Wiper] + signOut) QU'APRÈS le succès serveur :
 * un échec laisse les données locales intactes.
 */
class DeleteAccountCoordinator(
    private val deleteAccountOnServer: suspend () -> Boolean,
    private val wiper: Wiper,
    private val signOut: suspend () -> Unit,
) {

    suspend fun deleteAccount(confirmation: String): DeleteAccountResult {
        if (confirmation.trim() != CONFIRMATION_WORD) return DeleteAccountResult.InvalidConfirmation

        val serverOk = runCatching { deleteAccountOnServer() }.getOrDefault(false)
        if (!serverOk) return DeleteAccountResult.ServerError(retryable = true)

        // Succès serveur uniquement : effacer le cache local puis se déconnecter.
        wiper.wipe()
        signOut()
        return DeleteAccountResult.Success
    }

    companion object {
        const val CONFIRMATION_WORD = "SUPPRIMER"
    }
}
