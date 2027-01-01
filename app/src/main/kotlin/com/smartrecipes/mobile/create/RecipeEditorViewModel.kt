package com.smartrecipes.mobile.create

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.Visibility
import com.smartrecipes.shared.domain.normalization.StepQuantities
import com.smartrecipes.shared.domain.normalization.TagVocabulary
import com.smartrecipes.shared.domain.usecase.library.ObserveLibrary
import com.smartrecipes.shared.domain.usecase.recipe.CreateManualRecipe
import com.smartrecipes.shared.domain.usecase.recipe.EditRecipe
import com.smartrecipes.shared.domain.usecase.recipe.ObserveRecipe
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** État de l'éditeur de recette (création manuelle ou modification), design §10.5. */
data class EditorUiState(
    val isEdit: Boolean = false,
    val loading: Boolean = false,
    val title: String = "",
    val description: String = "",
    val people: String = "",
    val ingredients: List<EditorLine> = emptyList(),
    val steps: List<EditorLine> = emptyList(),
    /** Conseils, variantes, conservation : texte libre, hors des étapes. */
    val notes: String = "",
    val ingredientInput: String = "",
    val stepInput: String = "",
    /** Étiquettes de la recette : ce sont les filtres de la bibliothèque. */
    val tags: List<String> = emptyList(),
    val tagInput: String = "",
    /** Étiquettes de la bibliothèque à proposer (déjà employées ailleurs, absentes ici). */
    val libraryTags: List<String> = emptyList(),
    val saving: Boolean = false,
    val saved: Boolean = false,
    /** Contenu de départ (recette chargée, ou vide) : sert à savoir si quelque chose a changé. */
    val baseline: EditorDraft = EditorDraft()
) {
    val canSave: Boolean get() = title.isNotBlank() && !saving && !loading

    /** Contenu saisi, champs d'ajout compris (une ligne en cours de frappe compte aussi). */
    fun draft(): EditorDraft = EditorDraft(
        title = title.trim(),
        description = description.trim(),
        people = people,
        ingredients = ingredients.map { it.text },
        steps = steps.map { it.text },
        notes = notes.trim(),
        tags = tags,
        pending = listOf(ingredientInput, stepInput, tagInput).joinToString("").trim()
    )

    /** Saisie non enregistrée : quitter l'éditeur demande confirmation. */
    val hasChanges: Boolean get() = !loading && !saved && draft() != baseline

    /** Suggestions : étiquettes de la bibliothèque correspondant à la saisie, sans celles déjà posées. */
    val tagSuggestions: List<String>
        get() {
            val typed = TagVocabulary.key(tagInput)
            return libraryTags
                .filter { !TagVocabulary.has(tags, it) && (typed.isEmpty() || TagVocabulary.key(it).contains(typed)) }
                .take(MAX_SUGGESTIONS)
        }

    private companion object {
        const val MAX_SUGGESTIONS = 10
    }
}

/** Contenu comparable de l'éditeur (sans identifiants de lignes ni état d'écran). */
data class EditorDraft(
    val title: String = "",
    val description: String = "",
    val people: String = "",
    val ingredients: List<String> = emptyList(),
    val steps: List<String> = emptyList(),
    val notes: String = "",
    val tags: List<String> = emptyList(),
    val pending: String = ""
)

/** Liste éditée par l'éditeur. */
enum class EditorList { INGREDIENTS, STEPS }

/**
 * Éditeur de recette commun à la création (`origin = CREATED`) et à la modification (`origin`
 * conservé, EX-43). L'argument de navigation facultatif `recipeId` choisit le mode.
 */
@HiltViewModel
class RecipeEditorViewModel @Inject constructor(
    private val createManualRecipe: CreateManualRecipe,
    private val editRecipe: EditRecipe,
    private val observeRecipe: ObserveRecipe,
    observeLibrary: ObserveLibrary,
    private val currentUser: CurrentUserProvider,
    private val savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val recipeId: UUID? = savedStateHandle.get<String>("recipeId")?.let(UUID::fromString)
    private var original: Recipe? = null

    private val _state = MutableStateFlow(EditorUiState(isEdit = recipeId != null, loading = recipeId != null))
    val state: StateFlow<EditorUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            observeLibrary().collect { recipes ->
                _state.update { it.copy(libraryTags = TagVocabulary.byFrequency(recipes.map { r -> r.tags })) }
            }
        }
        if (recipeId != null) {
            viewModelScope.launch {
                val recipe = observeRecipe(recipeId).first()
                original = recipe
                _state.update {
                    if (recipe == null) {
                        it.copy(loading = false)
                    } else {
                        val loaded = it.copy(
                            loading = false,
                            title = recipe.title,
                            description = recipe.description.orEmpty(),
                            people = recipe.servings?.toString().orEmpty(),
                            ingredients = RecipeDraftMapper.ingredientLines(recipe.ingredients),
                            steps = RecipeDraftMapper.stepLines(recipe.steps),
                            notes = recipe.notes.orEmpty(),
                            tags = TagVocabulary.clean(recipe.tags)
                        )
                        // Saisie retrouvée après l'arrêt du processus : elle remplace la recette chargée.
                        EditorDraftStore.restore(savedStateHandle, loaded).copy(baseline = loaded.draft())
                    }
                }
                keepDraft()
            }
        } else {
            _state.update { EditorDraftStore.restore(savedStateHandle, it) }
            keepDraft()
        }
    }

    /**
     * Saisie gardée dans l'état sauvegardé de l'écran : Android peut arrêter l'application en
     * arrière-plan (passage au navigateur pour copier une recette) ; au retour, rien n'est perdu.
     */
    private fun keepDraft() {
        viewModelScope.launch {
            _state.collect { if (!it.loading && !it.saved) EditorDraftStore.save(savedStateHandle, it) }
        }
    }

    // Bornes de la base : le titre s'arrête à 200 caractères, la description et les notes à 4 000.
    fun onTitleChanged(value: String) = _state.update { it.copy(title = value.take(TITLE_MAX)) }

    fun onDescriptionChanged(value: String) = _state.update { it.copy(description = value.take(DESCRIPTION_MAX)) }

    fun onNotesChanged(value: String) = _state.update { it.copy(notes = value.take(NOTES_MAX)) }

    fun onPeopleChanged(value: String) = _state.update { it.copy(people = value.filter(Char::isDigit).take(3)) }

    /**
     * Champ « ajouter ou coller » : tout ce qui précède le dernier retour à la ligne devient des
     * lignes (Entrée ou collage de plusieurs lignes), le reste attend dans le champ.
     */
    fun onInputChanged(list: EditorList, value: String) {
        val (complete, pending) = if ('\n' in value) {
            value.substringBeforeLast('\n') to value.substringAfterLast('\n')
        } else {
            "" to value
        }
        _state.update {
            when (list) {
                EditorList.INGREDIENTS -> it.copy(
                    ingredients = LineListEditing.add(it.ingredients, complete, stripNumbering = false),
                    ingredientInput = pending
                )
                EditorList.STEPS -> it.copy(
                    steps = LineListEditing.add(it.steps, complete, stripNumbering = true),
                    stepInput = pending
                )
            }
        }
    }

    /** Saisie d'étiquette : une virgule ou Entrée valide (« dessert, rapide »). */
    fun onTagInput(value: String) {
        if (value.contains(',') || value.contains('\n')) {
            val parts = value.split(',', '\n')
            parts.dropLast(1).forEach(::addTag)
            _state.update { it.copy(tagInput = parts.last().trimStart()) }
        } else {
            _state.update { it.copy(tagInput = value) }
        }
    }

    fun submitTag() {
        addTag(_state.value.tagInput)
        _state.update { it.copy(tagInput = "") }
    }

    fun addTag(raw: String) {
        val tag = TagVocabulary.normalize(raw) ?: return
        _state.update { if (TagVocabulary.has(it.tags, tag)) it else it.copy(tags = it.tags + tag) }
    }

    fun removeTag(tag: String) = _state.update { s -> s.copy(tags = s.tags.filterNot { it == tag }) }

    fun updateLine(list: EditorList, index: Int, text: String) =
        editList(list) { LineListEditing.update(it, index, text, list.stripNumbering) }

    fun removeLine(list: EditorList, index: Int) = editList(list) { LineListEditing.remove(it, index) }

    fun moveLine(list: EditorList, from: Int, to: Int) = editList(list) { LineListEditing.move(it, from, to) }

    fun save() {
        // Le texte resté dans les champs d'ajout est enregistré comme une ligne de plus.
        onInputChanged(EditorList.INGREDIENTS, _state.value.ingredientInput + "\n")
        onInputChanged(EditorList.STEPS, _state.value.stepInput + "\n")
        submitTag()
        val s = _state.value
        if (!s.canSave) return
        val ownerId = currentUser.currentUserId() ?: return
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            val existing = original
            runCatching {
                if (existing != null) {
                    // Quantité modifiée dans la liste : les étapes qui la citent suivent.
                    editRecipe(StepQuantities.follow(existing, build(s, existing)), existing.origin)
                } else {
                    createManualRecipe(build(s, blank(ownerId)))
                }
            }
            _state.update { it.copy(saving = false, saved = true) }
        }
    }

    private fun editList(list: EditorList, transform: (List<EditorLine>) -> List<EditorLine>) {
        _state.update {
            when (list) {
                EditorList.INGREDIENTS -> it.copy(ingredients = transform(it.ingredients))
                EditorList.STEPS -> it.copy(steps = transform(it.steps))
            }
        }
    }

    private val EditorList.stripNumbering: Boolean get() = this == EditorList.STEPS

    private fun build(s: EditorUiState, base: Recipe): Recipe = base.copy(
        title = s.title.trim(),
        description = s.description.trim().ifEmpty { null },
        servings = s.people.toIntOrNull()?.takeIf { it in 1..MAX_PEOPLE },
        ingredients = RecipeDraftMapper.ingredients(s.ingredients, base.ingredients),
        steps = RecipeDraftMapper.steps(s.steps, base.steps),
        notes = s.notes.trim().ifEmpty { null },
        tags = TagVocabulary.clean(s.tags)
    )

    private fun blank(ownerId: UUID): Recipe {
        val now = Instant.now()
        return Recipe(
            id = UUID.randomUUID(), ownerId = ownerId, visibility = Visibility.PRIVATE,
            origin = Origin.CREATED, forkedFromId = null, sourceUrl = null, sourceName = null,
            title = "", description = null, servings = null, prepTimeMin = null, cookTimeMin = null,
            totalTimeMin = null, difficulty = null, cuisine = null, imagePath = null, thumbPath = null,
            tags = emptyList(), dietFlags = emptySet(), language = null,
            ingredients = emptyList(), steps = emptyList(), cookedCount = 0, createdAt = now, updatedAt = now
        )
    }

    private companion object {
        /** Borne serveur de `recipes.servings`. */
        const val MAX_PEOPLE = 100
        const val TITLE_MAX = 200
        const val DESCRIPTION_MAX = 4000
        const val NOTES_MAX = 4000
    }
}
