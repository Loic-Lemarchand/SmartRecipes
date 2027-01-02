package com.smartrecipes.shared.domain.ai

import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.Step
import com.smartrecipes.shared.domain.normalization.DietRules
import com.smartrecipes.shared.domain.normalization.IngredientText
import com.smartrecipes.shared.domain.normalization.StepQuantities
import com.smartrecipes.shared.domain.normalization.TimerDetector
import com.smartrecipes.shared.domain.policy.RecipeBounds
import java.time.Instant
import java.util.UUID

/** Partie de la recette visée par un changement ; [code] : valeur du contrat (docs/contrat-ia.md). */
enum class LineTarget(val code: String) { INGREDIENT("ingredient"), STEP("step") }

enum class LineOp(val code: String) { EDIT("edit"), ADD("add"), REMOVE("remove") }

/**
 * Ligne à changer. [number] : numéro dans la recette envoyée (1 = première) ; pour [LineOp.ADD],
 * la ligne après laquelle insérer (0 = au début).
 */
data class LineChange(val target: LineTarget, val op: LineOp, val number: Int, val text: String = "")

/** Changements proposés ; un champ nul ne change pas. */
data class RevisionProposal(
    val title: String? = null,
    val servings: Int? = null,
    val prepTimeMin: Int? = null,
    val cookTimeMin: Int? = null,
    val changes: List<LineChange> = emptyList()
)

/** Réponse de l'atelier : avis ou explication, changements proposés, demandes suivantes suggérées. */
data class RecipeRevision(
    val answer: String,
    val proposal: RevisionProposal? = null,
    val suggestions: List<String> = emptyList()
)

/** Champ d'une ligne de comparaison avant / après. */
enum class DiffField { TITLE, SERVINGS, PREP_TIME, COOK_TIME, INGREDIENT, STEP }

/**
 * Différence montrée à l'utilisateur : [before] nul = ajout, [after] nul = retrait. [number] : numéro
 * de la ligne (dans la nouvelle version, ou dans l'ancienne si elle est retirée).
 */
data class DiffLine(val field: DiffField, val before: String?, val after: String?, val number: Int? = null)

/**
 * Atelier de la recette (Faitout Premium, 2026-12-31) : applique une proposition de l'IA à un
 * brouillon, compare deux versions et prépare l'enregistrement. Pur et testable : rien n'est
 * enregistré ici.
 */
object RecipeRevisions {

    /**
     * Brouillon après [proposal]. Les lignes non citées gardent leur id et leur texte ; un autre
     * nombre de personnes recalcule leurs quantités. Null si une ligne citée n'existe pas : une
     * proposition n'est jamais appliquée à moitié.
     */
    fun apply(recipe: Recipe, proposal: RevisionProposal, now: Instant = Instant.now()): Recipe? {
        val ingredients = recipe.ingredients.sortedBy { it.position }
        val steps = recipe.steps.sortedBy { it.position }
        val possible = valid(proposal, LineTarget.INGREDIENT, ingredients.size) &&
            valid(proposal, LineTarget.STEP, steps.size)
        if (!possible) return null

        val factor = proposal.servings?.let { new -> recipe.servings?.let { new.toDouble() / it } } ?: 1.0
        val newIngredients = rebuild(
            ingredients,
            proposal.changes.filter { it.target == LineTarget.INGREDIENT },
            keep = { scaled(it, factor) },
            edit = { line, text -> RecipeSubstitution.parse(line, text) },
            // Ajout : dans la section (« Pâte ») de la ligne voisine.
            insert = { neighbour, text -> RecipeSubstitution.parse(blankIngredient(neighbour?.group), text) }
        ).mapIndexed { i, ingredient -> ingredient.copy(position = i) }
        val newSteps = rebuild(
            steps,
            proposal.changes.filter { it.target == LineTarget.STEP },
            keep = { it },
            edit = { step, text -> rewritten(step, text) },
            insert = { _, text -> Step(UUID.randomUUID(), 0, text, TimerDetector.detect(text)) }
        ).mapIndexed { i, step -> step.copy(position = i) }

        val changed = recipe.copy(
            title = proposal.title?.trim()?.takeIf { it.isNotEmpty() } ?: recipe.title,
            servings = proposal.servings ?: recipe.servings,
            prepTimeMin = proposal.prepTimeMin ?: recipe.prepTimeMin,
            cookTimeMin = proposal.cookTimeMin ?: recipe.cookTimeMin,
            totalTimeMin = totalTime(recipe, proposal),
            ingredients = newIngredients,
            steps = newSteps,
            updatedAt = now
        )
        // Étapes non réécrites : leurs quantités suivent la liste.
        return RecipeBounds.clamp(StepQuantities.follow(recipe, changed))
    }

    /** Ce qui change de [before] à [after], dans l'ordre de la recette. Vide : versions identiques. */
    fun diff(before: Recipe, after: Recipe): List<DiffLine> {
        val fields = listOf(
            DiffLine(DiffField.TITLE, before.title, after.title),
            DiffLine(DiffField.SERVINGS, before.servings?.toString(), after.servings?.toString()),
            DiffLine(DiffField.PREP_TIME, before.prepTimeMin?.toString(), after.prepTimeMin?.toString()),
            DiffLine(DiffField.COOK_TIME, before.cookTimeMin?.toString(), after.cookTimeMin?.toString())
        ).filter { it.before != it.after }
        val ingredients = lines(DiffField.INGREDIENT, ingredientLines(before), ingredientLines(after))
        return fields + ingredients + lines(DiffField.STEP, stepLines(before), stepLines(after))
    }

    /** Vrai si le contenu que l'atelier modifie est le même (photo, étiquettes et notes ignorées). */
    fun sameContent(a: Recipe, b: Recipe): Boolean = diff(a, b).isEmpty()

    /**
     * Version à enregistrer dans la recette : le contenu de [draft] sur la recette [current] de
     * l'appareil, dont la photo, les étiquettes et les notes sont gardées. Un régime contredit par un nouvel
     * ingrédient (beurre dans une recette végane) est retiré.
     */
    fun merge(current: Recipe, draft: Recipe, now: Instant = Instant.now()): Recipe = current.copy(
        title = draft.title,
        servings = draft.servings,
        prepTimeMin = draft.prepTimeMin,
        cookTimeMin = draft.cookTimeMin,
        totalTimeMin = draft.totalTimeMin,
        ingredients = draft.ingredients,
        steps = draft.steps,
        dietFlags = safeDiets(current, draft),
        updatedAt = now
    )

    /** Copie privée de [draft], titrée [title] ; l'originale ne change pas. */
    fun copy(draft: Recipe, title: String, now: Instant = Instant.now()): Recipe =
        RecipeBounds.clamp(RecipeSubstitution.variant(draft, title, now)).copy(dietFlags = safeDiets(draft, draft))

    private fun safeDiets(flagged: Recipe, content: Recipe) =
        DietRules.safeFlags(flagged.dietFlags, content.ingredients.map { it.name })

    private fun valid(proposal: RevisionProposal, target: LineTarget, size: Int): Boolean {
        val changes = proposal.changes.filter { it.target == target }
        val replaced = changes.filter { it.op != LineOp.ADD }.map { it.number }
        val known = changes.all { change ->
            val first = if (change.op == LineOp.ADD) 0 else 1
            change.number in first..size && (change.op == LineOp.REMOVE || change.text.isNotBlank())
        }
        return known && replaced.distinct().size == replaced.size
    }

    /** Lignes dans l'ordre : chaque ligne d'origine gardée, modifiée ou retirée, puis ses ajouts. */
    private fun <T> rebuild(
        lines: List<T>,
        changes: List<LineChange>,
        keep: (T) -> T,
        edit: (T, String) -> T,
        insert: (T?, String) -> T
    ): List<T> {
        val replaced = changes.filter { it.op != LineOp.ADD }.associateBy { it.number }
        fun insertedAfter(number: Int, neighbour: T?): List<T> =
            changes.filter { it.op == LineOp.ADD && it.number == number }.map { insert(neighbour, it.text.trim()) }
        return insertedAfter(0, lines.firstOrNull()) + lines.flatMapIndexed { index, line ->
            val change = replaced[index + 1]
            val own = when {
                change == null -> listOf(keep(line))
                change.op == LineOp.EDIT -> listOf(edit(line, change.text.trim()))
                else -> emptyList()
            }
            own + insertedAfter(index + 1, line)
        }
    }

    private fun scaled(ingredient: Ingredient, factor: Double): Ingredient {
        val quantity = ingredient.quantity
        if (factor == 1.0 || quantity == null) return ingredient
        // Le texte d'origine cite l'ancienne quantité : retiré.
        return ingredient.copy(
            quantity = quantity * factor,
            quantityMax = ingredient.quantityMax?.times(factor),
            originalText = null
        )
    }

    /** Étape réécrite : la durée du minuteur vient du nouveau texte (« cuire 25 min » au lieu de 35). */
    private fun rewritten(step: Step, text: String): Step {
        val writtenBefore = TimerDetector.detect(step.text) != null
        val timer = TimerDetector.detect(text) ?: step.timerSeconds.takeUnless { writtenBefore }
        return step.copy(text = text, timerSeconds = timer)
    }

    /** Durée totale décalée comme la préparation et la cuisson (le repos éventuel est gardé). */
    private fun totalTime(recipe: Recipe, proposal: RevisionProposal): Int? {
        fun change(old: Int?, new: Int?): Int = if (new == null) 0 else new - (old ?: 0)
        val shift = change(recipe.prepTimeMin, proposal.prepTimeMin) + change(recipe.cookTimeMin, proposal.cookTimeMin)
        return recipe.totalTimeMin?.let { (it + shift).coerceAtLeast(0) }
    }

    private fun blankIngredient(group: String?) = Ingredient(
        id = UUID.randomUUID(),
        position = 0,
        group = group,
        quantity = null,
        quantityMax = null,
        unit = null,
        name = "",
        note = null,
        originalText = null
    )

    private fun ingredientLines(recipe: Recipe): List<Pair<UUID, String>> =
        recipe.ingredients.sortedBy { it.position }.map { it.id to IngredientText.line(it) }

    /** Étapes comme la fiche les montre (quantités de la liste). */
    private fun stepLines(recipe: Recipe): List<Pair<UUID, String>> =
        recipe.steps.sortedBy { it.position }.map { it.id to StepQuantities.text(recipe, it) }

    private fun lines(
        field: DiffField,
        before: List<Pair<UUID, String>>,
        after: List<Pair<UUID, String>>
    ): List<DiffLine> {
        val old = before.toMap()
        val kept = after.map { it.first }.toSet()
        val removed = before.mapIndexedNotNull { i, (id, text) ->
            if (id in kept) null else DiffLine(field, text, null, i + 1)
        }
        val changed = after.mapIndexedNotNull { i, (id, text) ->
            if (old[id] == text) null else DiffLine(field, old[id], text, i + 1)
        }
        return (removed + changed).sortedBy { it.number }
    }
}
