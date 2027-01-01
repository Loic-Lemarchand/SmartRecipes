package com.smartrecipes.shared.data.repository

import com.smartrecipes.shared.domain.model.ParsedRecipe
import com.smartrecipes.shared.domain.model.RecipeChoice
import com.smartrecipes.shared.domain.normalization.TitleSimilarity

/**
 * Photos envoyées à l'IA par lots de [SIZE] (limite de `parse-recipe`), puis lectures rassemblées :
 * une recette commencée dans un lot et finie dans le suivant (même titre, ou suite sans titre) reste
 * une seule recette.
 */
internal object ImageBatches {
    const val SIZE = 6
    private const val SAME_TITLE = 0.92

    /** Lecture d'un lot : [images] (numéros dans l'import), et une recette ou plusieurs choix. */
    data class Part(val images: List<Int>, val recipe: ParsedRecipe?, val choices: List<RecipeChoice>)

    data class Merged(val recipe: ParsedRecipe? = null, val choices: List<RecipeChoice> = emptyList())

    private data class Found(val title: String?, val images: List<Int>)

    /** [single] : une recette précise était demandée, toutes les lectures en font partie. */
    fun merge(parts: List<Part>, single: Boolean): Merged {
        // Un seul lot : ses numéros d'images sont déjà les bons.
        if (parts.size == 1 && parts[0].images.firstOrNull() == 0) return Merged(parts[0].recipe, parts[0].choices)
        val recipes = parts.mapNotNull { it.recipe }
        val found = mutableListOf<Found>()
        parts.flatMap(::foundIn).forEach { next ->
            val last = found.lastOrNull()
            if (last != null && continues(last.title, next.title)) {
                found[found.lastIndex] = Found(last.title ?: next.title, (last.images + next.images).distinct())
            } else {
                found += next
            }
        }
        val oneRecipe = single || found.size == 1
        if (oneRecipe && recipes.isNotEmpty() && recipes.size == parts.size) {
            return Merged(recipe = recipes.reduce(::join))
        }
        return Merged(choices = found.map { RecipeChoice(it.title ?: label(it.images), images = it.images) })
    }

    private fun foundIn(part: Part): List<Found> {
        if (part.recipe != null) return listOf(Found(part.recipe.title?.takeIf { it.isNotBlank() }, part.images))
        return part.choices.map { choice ->
            val images = choice.images.orEmpty().mapNotNull(part.images::getOrNull)
            Found(choice.title, images.ifEmpty { part.images })
        }
    }

    private fun continues(previous: String?, next: String?): Boolean =
        next == null || (previous != null && TitleSimilarity.similarity(previous, next) >= SAME_TITLE)

    /** « Images 7–12 », pour une recette sans titre lisible (même mot en français et en anglais). */
    private fun label(images: List<Int>): String = "Images ${images.min() + 1}–${images.max() + 1}"

    private fun join(a: ParsedRecipe, b: ParsedRecipe): ParsedRecipe = a.copy(
        title = a.title ?: b.title,
        description = a.description ?: b.description,
        notes = listOfNotNull(a.notes, b.notes).flatMap { it.lines() }.distinct().joinToString("\n").ifBlank { null },
        servings = a.servings ?: b.servings,
        prepTimeMin = a.prepTimeMin ?: b.prepTimeMin,
        cookTimeMin = a.cookTimeMin ?: b.cookTimeMin,
        totalTimeMin = a.totalTimeMin ?: b.totalTimeMin,
        tags = (a.tags + b.tags).distinct(),
        ingredients = (a.ingredients + b.ingredients).distinct(),
        steps = (a.steps + b.steps).distinct(),
        dietFlags = a.dietFlags intersect b.dietFlags
    )
}
