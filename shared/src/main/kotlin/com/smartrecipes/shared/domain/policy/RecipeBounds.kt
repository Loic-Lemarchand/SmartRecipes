package com.smartrecipes.shared.domain.policy

import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.Step

/**
 * Ramène une recette dans les bornes des contraintes CHECK de la base (migration
 * 20260301000003) avant tout enregistrement. Une valeur hors bornes faisait refuser la
 * synchronisation : la recette restait sur le téléphone seulement, sans le dire (essai sur
 * émulateur : titre de 250 caractères). Les textes trop longs sont coupés, les valeurs
 * impossibles retirées, le nombre de lignes limité ; une recette valide n'est pas modifiée.
 */
object RecipeBounds {
    private const val TITLE_MAX = 200
    private const val DESCRIPTION_MAX = 4000
    private const val RECIPE_NOTES_MAX = 4000
    private const val SERVINGS = 1
    private const val SERVINGS_MAX = 100
    private const val TIME_MAX = 10_080
    private const val CUISINE_MAX = 60
    private const val PATH_MAX = 512
    private const val TAGS_MAX = 30
    private const val TAG_MAX = 40
    private const val SOURCE_URL_MAX = 2048
    private const val SOURCE_NAME_MAX = 200
    private const val INGREDIENTS_MAX = 150
    private const val NAME_MAX = 200
    private const val GROUP_MAX = 80
    private const val UNIT_MAX = 20
    private const val NOTE_MAX = 500
    private const val QUANTITY_MAX = 100_000.0
    private const val STEPS_MAX = 100
    private const val STEP_MAX = 4000
    private const val TIMER_MAX = 86_400
    private val LANGUAGE = Regex("^[a-z]{2}$")

    fun clamp(recipe: Recipe): Recipe = recipe.copy(
        title = cut(recipe.title, TITLE_MAX) ?: com.smartrecipes.shared.i18n.ContentDefaults.current.untitled,
        description = cut(recipe.description, DESCRIPTION_MAX),
        notes = cut(recipe.notes, RECIPE_NOTES_MAX),
        servings = recipe.servings.within(SERVINGS, SERVINGS_MAX),
        prepTimeMin = recipe.prepTimeMin.within(0, TIME_MAX),
        cookTimeMin = recipe.cookTimeMin.within(0, TIME_MAX),
        totalTimeMin = recipe.totalTimeMin.within(0, TIME_MAX),
        cuisine = cut(recipe.cuisine, CUISINE_MAX),
        imagePath = recipe.imagePath?.takeIf { it.length <= PATH_MAX },
        thumbPath = recipe.thumbPath?.takeIf { it.length <= PATH_MAX },
        tags = recipe.tags.mapNotNull { cut(it, TAG_MAX) }.distinct().take(TAGS_MAX),
        sourceUrl = recipe.sourceUrl?.trim()?.takeIf {
            it.length <= SOURCE_URL_MAX && (it.startsWith("https://", true) || it.startsWith("http://", true))
        },
        sourceName = cut(recipe.sourceName, SOURCE_NAME_MAX),
        language = recipe.language?.takeIf { LANGUAGE.matches(it) },
        ingredients = recipe.ingredients.mapNotNull(::clamp).take(INGREDIENTS_MAX),
        steps = recipe.steps.mapNotNull(::clamp).take(STEPS_MAX)
    )

    private fun clamp(i: Ingredient): Ingredient? {
        val name = cut(i.name, NAME_MAX) ?: return null
        val quantity = i.quantity?.takeIf { it.isFinite() && it in 0.0..QUANTITY_MAX }
        return i.copy(
            name = name,
            group = cut(i.group, GROUP_MAX),
            quantity = quantity,
            quantityMax = i.quantityMax?.takeIf { quantity != null && it.isFinite() && it in quantity..QUANTITY_MAX },
            note = cut(i.note, NOTE_MAX),
            originalText = cut(i.originalText, NOTE_MAX),
            normalizedName = i.normalizedName?.take(NAME_MAX),
            customUnit = cut(i.customUnit, UNIT_MAX)
        )
    }

    private fun clamp(s: Step): Step? {
        val text = cut(s.text, STEP_MAX) ?: return null
        return s.copy(text = text, timerSeconds = s.timerSeconds.within(1, TIMER_MAX))
    }

    private fun cut(text: String?, max: Int): String? = text?.trim()?.take(max)?.trim()?.takeIf { it.isNotEmpty() }

    private fun Int?.within(min: Int, max: Int): Int? = this?.takeIf { it in min..max }
}
