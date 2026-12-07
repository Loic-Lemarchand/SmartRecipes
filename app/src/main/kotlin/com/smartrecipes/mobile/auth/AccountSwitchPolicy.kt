package com.smartrecipes.mobile.auth

/**
 * Que faire de la copie locale après une connexion réussie ? (2026-12-07, « changer de compte sans
 * se déconnecter garde, et peut envoyer, les recettes du compte précédent »)
 */
internal enum class AccountChange {
    /** Même utilisateur qu'avant (reconnexion), ou aucun utilisateur avant : rien à effacer. */
    SAME_USER,

    /** L'invité devient un compte : ses données sont fusionnées dans le compte (`merge-guest`). */
    GUEST_MERGE,

    /** Un compte remplace un autre compte : les données locales du précédent quittent le téléphone. */
    OTHER_ACCOUNT
}

internal object AccountSwitchPolicy {

    /**
     * @param previousId utilisateur connecté avant la connexion (null : aucune session).
     * @param previousWasGuest l'utilisateur précédent était un invité.
     * @param currentId utilisateur connecté après la connexion.
     * @param currentIsGuest l'utilisateur actuel est un invité (connexion sans effet).
     */
    fun classify(
        previousId: String?,
        previousWasGuest: Boolean,
        currentId: String?,
        currentIsGuest: Boolean
    ): AccountChange = when {
        previousId == null || currentId == null || previousId == currentId || currentIsGuest -> AccountChange.SAME_USER
        previousWasGuest -> AccountChange.GUEST_MERGE
        else -> AccountChange.OTHER_ACCOUNT
    }
}
