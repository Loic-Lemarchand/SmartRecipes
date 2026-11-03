package com.smartrecipes.shared.domain.policy

import com.smartrecipes.shared.config.FeatureFlags
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.Visibility

/** Erreurs de changement de visibilité (design §3.2). */
sealed interface VisibilityError {
    data object CommunityDisabled : VisibilityError
    data object CopyrightRestricted : VisibilityError
}

/**
 * Règle de visibilité et de droit d'auteur (design §3.2). Le domaine est propriétaire de la règle ;
 * la base applique une défense en profondeur (§4.3).
 */
object VisibilityPolicy {

    /** Règle permanente (droit d'auteur), indépendante du flag communautaire. */
    fun isEligibleForPublic(recipe: Recipe, fork: ForkEvidence?): Boolean = when (recipe.origin) {
        Origin.IMPORTED -> false // JAMAIS
        Origin.CREATED -> true
        Origin.FORKED -> fork != null && fork.hasAttribution && fork.isSubstantiallyModified()
    }

    /** Vérifie qu'un changement de visibilité vers [target] est autorisé. */
    fun canChangeVisibility(
        recipe: Recipe,
        target: Visibility,
        fork: ForkEvidence?,
    ): Result<Unit> = when {
        target == Visibility.PRIVATE -> Result.success(Unit)
        !FeatureFlags.COMMUNITY_ENABLED -> Result.failure(VisibilityException(VisibilityError.CommunityDisabled))
        target == Visibility.PUBLIC && !isEligibleForPublic(recipe, fork) ->
            Result.failure(VisibilityException(VisibilityError.CopyrightRestricted))
        else -> Result.success(Unit)
    }
}

/** Enveloppe une [VisibilityError] dans un `Result.failure`. */
class VisibilityException(val error: VisibilityError) : Exception(error.toString())
