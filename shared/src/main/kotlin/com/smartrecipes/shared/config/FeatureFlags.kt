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

    /**
     * Offre payante « Faitout Premium » (offre-payante.md) : abonnement Google Play, écran d'offre, et
     * IA avancée réservée aux abonnés. `false` tant que l'abonnement n'existe pas dans Play Console :
     * l'application reste entièrement gratuite (IA avancée pour tout compte connecté, comme avant).
     * À passer à `true` en même temps que le secret `AI_ADVANCED_ACCESS=premium` de `recipe-ai`.
     */
    const val PREMIUM_BILLING = false
}
