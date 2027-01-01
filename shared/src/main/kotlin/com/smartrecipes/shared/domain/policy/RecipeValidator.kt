package com.smartrecipes.shared.domain.policy

import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.Step

/** Champ invalide (design §3.4). Le domaine valide pour afficher des messages clairs. */
data class ValidationError(val field: String, val message: String)

/**
 * Valide les bornes de saisie d'une recette (design §3.4). Les mêmes bornes sont dupliquées en
 * contraintes CHECK SQL ; ici la validation sert l'affichage.
 */
object RecipeValidator {

    private const val TITLE_MAX = 200
    private const val DESCRIPTION_MAX = 4000
    private const val RECIPE_NOTES_MAX = 4000
    private const val SERVINGS_MIN = 1
    private const val SERVINGS_MAX = 100
    private const val TIME_MAX = 10_080
    private const val INGREDIENTS_MAX = 150
    private const val INGREDIENT_NAME_MAX = 200
    private const val QUANTITY_MAX = 100_000.0
    private const val NOTE_MAX = 500
    private const val GROUP_MAX = 80
    private const val STEPS_MAX = 100
    private const val STEP_TEXT_MAX = 4000
    private const val TIMER_MIN = 1
    private const val TIMER_MAX = 86_400
    private const val TAGS_MAX = 30
    private const val TAG_MIN = 1
    private const val TAG_MAX = 40
    private const val SOURCE_URL_MAX = 2048
    private const val RATING_MIN = 1
    private const val RATING_MAX = 5

    /** Valide une recette complète ; renvoie la liste des erreurs (vide si valide). */
    fun validate(recipe: Recipe): List<ValidationError> {
        val errors = mutableListOf<ValidationError>()
        validateTitle(recipe.title)?.let { errors.add(it) }

        recipe.description?.let {
            if (it.length > DESCRIPTION_MAX) errors.add(ValidationError("description", "Description trop longue"))
        }
        recipe.notes?.let {
            if (it.length > RECIPE_NOTES_MAX) errors.add(ValidationError("notes", "Notes trop longues"))
        }
        recipe.servings?.let {
            if (it !in SERVINGS_MIN..SERVINGS_MAX) errors.add(ValidationError("servings", "Portions de 1 à 100"))
        }
        listOf(
            "prepTimeMin" to recipe.prepTimeMin,
            "cookTimeMin" to recipe.cookTimeMin,
            "totalTimeMin" to recipe.totalTimeMin
        )
            .forEach { (field, value) ->
                value?.let { if (it !in 0..TIME_MAX) errors.add(ValidationError(field, "Durée hors bornes")) }
            }

        if (recipe.ingredients.size > INGREDIENTS_MAX) {
            errors.add(ValidationError("ingredients", "Trop d'ingrédients (max 150)"))
        }
        recipe.ingredients.forEach { errors.addAll(validateIngredient(it)) }

        if (recipe.steps.size > STEPS_MAX) errors.add(ValidationError("steps", "Trop d'étapes (max 100)"))
        recipe.steps.forEach { errors.addAll(validateStep(it)) }

        if (recipe.tags.size > TAGS_MAX) errors.add(ValidationError("tags", "Trop de tags (max 30)"))
        recipe.tags.forEach {
            if (it.length !in TAG_MIN..TAG_MAX) errors.add(ValidationError("tags", "Tag de 1 à 40 caractères"))
        }

        recipe.sourceUrl?.let {
            if (it.length > SOURCE_URL_MAX) errors.add(ValidationError("sourceUrl", "URL trop longue"))
        }
        return errors
    }

    /** Vrai si le titre est valide (utilisé pour (dés)activer « Enregistrer », design §10.3). */
    fun isTitleValid(title: String): Boolean = validateTitle(title) == null

    /** Valide une note personnelle (1..5 ou null), design §11.3. */
    fun validatePersonalRating(rating: Int?): ValidationError? =
        if (rating == null || rating in RATING_MIN..RATING_MAX) {
            null
        } else {
            ValidationError("personalRating", "Note de 1 à 5")
        }

    private fun validateTitle(title: String): ValidationError? {
        val trimmed = title.trim()
        return when {
            trimmed.isEmpty() -> ValidationError("title", "Le titre est obligatoire")
            trimmed.length > TITLE_MAX -> ValidationError("title", "Titre trop long (max 200)")
            else -> null
        }
    }

    private fun validateIngredient(ingredient: Ingredient): List<ValidationError> {
        val errors = mutableListOf<ValidationError>()
        val name = ingredient.name.trim()
        if (name.isEmpty() || name.length > INGREDIENT_NAME_MAX) {
            errors.add(ValidationError("ingredient.name", "Nom d'ingrédient de 1 à 200 caractères"))
        }
        ingredient.quantity?.let {
            if (it < 0.0 || it > QUANTITY_MAX) errors.add(ValidationError("ingredient.quantity", "Quantité invalide"))
        }
        ingredient.note?.let {
            if (it.length > NOTE_MAX) errors.add(ValidationError("ingredient.note", "Note trop longue"))
        }
        ingredient.group?.let {
            if (it.length > GROUP_MAX) errors.add(ValidationError("ingredient.group", "Groupe trop long"))
        }
        return errors
    }

    private fun validateStep(step: Step): List<ValidationError> {
        val errors = mutableListOf<ValidationError>()
        val text = step.text.trim()
        if (text.isEmpty() || text.length > STEP_TEXT_MAX) {
            errors.add(ValidationError("step.text", "Étape de 1 à 4000 caractères"))
        }
        step.timerSeconds?.let {
            if (it !in TIMER_MIN..TIMER_MAX) errors.add(ValidationError("step.timerSeconds", "Minuteur hors bornes"))
        }
        return errors
    }
}
