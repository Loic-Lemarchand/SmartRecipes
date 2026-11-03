package com.smartrecipes.shared.config

/**
 * Drapeaux de fonctionnalités de l'application.
 *
 * En V1, seule [com.smartrecipes.shared.domain.policy.VisibilityPolicy] consulte
 * [COMMUNITY_ENABLED] : aucun écran communautaire n'est compilé (design §2.4).
 */
object FeatureFlags {
    const val COMMUNITY_ENABLED = false
}
