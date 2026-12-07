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
     * Coupée sur la branche de publication (2026-12) ; `true` sur la branche `communautaire`.
     * Le code et le serveur restent en place : on ne fait que masquer les entrées.
     */
    const val COMMUNITY_IN_APP = false
}
