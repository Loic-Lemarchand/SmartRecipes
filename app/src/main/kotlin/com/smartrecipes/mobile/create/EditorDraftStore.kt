package com.smartrecipes.mobile.create

import androidx.lifecycle.SavedStateHandle
import java.util.UUID

/**
 * Saisie de l'éditeur dans l'état sauvegardé de l'écran ([SavedStateHandle]) : elle survit à l'arrêt
 * du processus par Android quand l'application est en arrière-plan. Les lignes gardent l'identifiant
 * de l'ingrédient ou de l'étape d'origine (modification d'une recette).
 */
internal object EditorDraftStore {
    private const val PRESENT = "draft_present"
    private const val TITLE = "draft_title"
    private const val DESCRIPTION = "draft_description"
    private const val PEOPLE = "draft_people"
    private const val INGREDIENTS = "draft_ingredients"
    private const val INGREDIENT_IDS = "draft_ingredient_ids"
    private const val STEPS = "draft_steps"
    private const val STEP_IDS = "draft_step_ids"
    private const val NOTES = "draft_notes"
    private const val TAGS = "draft_tags"
    private const val INGREDIENT_INPUT = "draft_ingredient_input"
    private const val STEP_INPUT = "draft_step_input"
    private const val TAG_INPUT = "draft_tag_input"

    fun save(handle: SavedStateHandle, s: EditorUiState) {
        handle[PRESENT] = true
        handle[TITLE] = s.title
        handle[DESCRIPTION] = s.description
        handle[PEOPLE] = s.people
        handle[INGREDIENTS] = ArrayList(s.ingredients.map { it.text })
        handle[INGREDIENT_IDS] = ArrayList(s.ingredients.map { it.sourceId?.toString().orEmpty() })
        handle[STEPS] = ArrayList(s.steps.map { it.text })
        handle[STEP_IDS] = ArrayList(s.steps.map { it.sourceId?.toString().orEmpty() })
        handle[NOTES] = s.notes
        handle[TAGS] = ArrayList(s.tags)
        handle[INGREDIENT_INPUT] = s.ingredientInput
        handle[STEP_INPUT] = s.stepInput
        handle[TAG_INPUT] = s.tagInput
    }

    /** [base] avec la saisie sauvegardée, s'il y en a une ; sinon [base] tel quel. */
    fun restore(handle: SavedStateHandle, base: EditorUiState): EditorUiState {
        if (handle.get<Boolean>(PRESENT) != true) return base
        return base.copy(
            title = handle[TITLE] ?: base.title,
            description = handle[DESCRIPTION] ?: base.description,
            people = handle[PEOPLE] ?: base.people,
            ingredients = lines(handle[INGREDIENTS], handle[INGREDIENT_IDS]) ?: base.ingredients,
            steps = lines(handle[STEPS], handle[STEP_IDS]) ?: base.steps,
            notes = handle[NOTES] ?: base.notes,
            tags = handle.get<ArrayList<String>>(TAGS) ?: base.tags,
            ingredientInput = handle[INGREDIENT_INPUT] ?: base.ingredientInput,
            stepInput = handle[STEP_INPUT] ?: base.stepInput,
            tagInput = handle[TAG_INPUT] ?: base.tagInput
        )
    }

    private fun lines(texts: List<String>?, ids: List<String>?): List<EditorLine>? = texts?.mapIndexed { index, text ->
        val id = ids?.getOrNull(
            index
        )?.takeIf { it.isNotEmpty() }?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        EditorLine(text, sourceId = id)
    }
}
