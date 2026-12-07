package com.smartrecipes.shared.config

/**
 * Drapeaux de fonctionnalités de l'application.
 *
 * En V1, seule [com.smartrecipes.shared.domain.policy.VisibilityPolicy] consulte
 * [COMMUNITY_ENABLED] : aucun écran communautaire n'est compilé (design §2.4).
 */
object FeatureFlags {
    const val COMMUNITY_ENABLED = false

    /**
     * Communauté visible dans l'application (onglet, pseudo, carte de la fiche, « Publier »).
     * Coupée du 2026-12-03 au 2026-12-07, puis rétablie à la demande du propriétaire. `false` la
     * masque de nouveau sans rien supprimer (le code et le serveur restent en place).
     */
    const val COMMUNITY_IN_APP = true
}
