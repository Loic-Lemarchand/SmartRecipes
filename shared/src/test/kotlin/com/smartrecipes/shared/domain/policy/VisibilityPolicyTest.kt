package com.smartrecipes.shared.domain.policy

import com.smartrecipes.shared.domain.model.Difficulty
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.Visibility
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

/** Tests de la règle de visibilité et de droit d'auteur (design §3.2). */
class VisibilityPolicyTest {

    @Test
    fun `une recette importee n'est jamais eligible au public`() {
        assertFalse(VisibilityPolicy.isEligibleForPublic(recipe(Origin.IMPORTED), fork = null))
    }

    @Test
    fun `une recette creee est eligible au public`() {
        assertTrue(VisibilityPolicy.isEligibleForPublic(recipe(Origin.CREATED), fork = null))
    }

    @Test
    fun `un fork sans attribution n'est pas eligible`() {
        val fork = ForkEvidence(
            hasAttribution = false,
            originalIngredientNames = listOf("farine"),
            forkedIngredientNames = listOf("sucre", "beurre", "oeuf"),
            originalSteps = listOf("melanger"),
            forkedSteps = listOf("fouetter longuement", "cuire autrement"),
        )
        assertFalse(VisibilityPolicy.isEligibleForPublic(recipe(Origin.FORKED), fork))
    }

    @Test
    fun `un fork attribue et substantiellement modifie est eligible`() {
        val fork = ForkEvidence(
            hasAttribution = true,
            originalIngredientNames = listOf("farine", "sucre"),
            forkedIngredientNames = listOf("chocolat", "beurre", "oeuf", "levure"),
            originalSteps = listOf("melanger les ingredients"),
            forkedSteps = listOf("fondre le chocolat", "incorporer le beurre"),
        )
        assertTrue(VisibilityPolicy.isEligibleForPublic(recipe(Origin.FORKED), fork))
    }

    @Test
    fun `passer en prive est toujours autorise`() {
        val result = VisibilityPolicy.canChangeVisibility(recipe(Origin.CREATED), Visibility.PRIVATE, null)
        assertTrue(result.isSuccess)
    }

    @Test
    fun `passer en public est refuse quand le flag communautaire est faux`() {
        val result = VisibilityPolicy.canChangeVisibility(recipe(Origin.CREATED), Visibility.PUBLIC, null)
        assertTrue(result.isFailure)
        val error = (result.exceptionOrNull() as VisibilityException).error
        assertTrue(error is VisibilityError.CommunityDisabled)
    }

    private fun recipe(origin: Origin) = Recipe(
        id = UUID.randomUUID(), ownerId = UUID.randomUUID(),
        visibility = Visibility.PRIVATE, origin = origin, forkedFromId = null,
        sourceUrl = null, sourceName = null, title = "T", description = null, servings = 4,
        prepTimeMin = null, cookTimeMin = null, totalTimeMin = null, difficulty = Difficulty.EASY,
        cuisine = null, imagePath = null, thumbPath = null, tags = emptyList(),
        dietFlags = emptySet(), language = "fr", ingredients = emptyList(), steps = emptyList(),
        cookedCount = 0, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH,
    )
}
