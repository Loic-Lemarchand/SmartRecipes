package com.smartrecipes.shared.kitchen

import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.normalization.TextNormalization
import com.smartrecipes.shared.domain.normalization.TimerDetector

/** Phases d'une séance de batch cooking, dans l'ordre. */
enum class BatchPhase { PREHEAT, PREP, LONG_COOK, COOK, ASSEMBLE, STORE }

/** Une étape d'une recette, placée dans la séance. */
data class BatchStep(
    val recipe: Recipe,
    val stepIndex: Int,
    val text: String,
    val phase: BatchPhase,
    val timerSeconds: Int?
)

/**
 * Séance de batch cooking (2026-12-07, #13 de l'étude) : les étapes de plusieurs recettes en un seul
 * ordre de préparation, sans IA. Préchauffage d'abord (une seule fois par four), puis toutes les
 * préparations (éplucher, couper…), les cuissons longues lancées tôt (les plus longues d'abord), les
 * cuissons courtes, l'assemblage et la conservation. Chaque recette garde l'ordre de ses étapes :
 * une étape ne passe jamais avant la précédente de la même recette. Pur et testable.
 */
object BatchCooking {

    private val PREHEAT = words("prechauffer", "prechauffez", "prechauffe", "preheat")
    private val PREP = words(
        "eplucher", "epluchez", "peler", "pelez", "couper", "coupez", "emincer", "emincez", "hacher", "hachez",
        "laver", "lavez", "rincer", "rincez", "rapez", "raper", "ciseler", "ciselez", "detailler", "detaillez",
        "egoutter", "egouttez", "peser", "pesez", "dénoyauter", "chop", "slice", "dice", "peel", "wash"
    )
    private val COOK = words(
        "cuire", "cuisez", "faire revenir", "faites revenir", "dorer", "saisir", "saisissez", "poeler",
        "griller", "frire", "bouillir", "porter a ebullition", "blanchir", "rissoler", "cook", "fry", "boil"
    )
    private val LONG = words(
        "mijoter", "mijotez", "au four", "enfourner", "enfournez", "braiser", "confire", "simmer", "bake", "roast"
    )
    private val STORE = words(
        "conserver", "conservez", "refrigerateur", "frigo", "congeler", "congelez", "boite", "bocal",
        "store", "fridge", "freeze"
    )

    private const val LONG_SECONDS = 20 * 60
    private val DIGITS = Regex("\\d+")

    private fun words(vararg list: String) =
        list.map { Regex("(^|[^\\p{L}])${Regex.escape(TextNormalization.lowerNoAccents(it))}") }

    fun phaseOf(text: String, timerSeconds: Int?): BatchPhase {
        val t = TextNormalization.lowerNoAccents(text)
        fun has(list: List<Regex>) = list.any { it.containsMatchIn(t) }
        return when {
            has(PREHEAT) -> BatchPhase.PREHEAT
            has(STORE) -> BatchPhase.STORE
            has(LONG) || (timerSeconds ?: 0) >= LONG_SECONDS -> BatchPhase.LONG_COOK
            has(COOK) || timerSeconds != null -> BatchPhase.COOK
            has(PREP) -> BatchPhase.PREP
            else -> BatchPhase.ASSEMBLE
        }
    }

    fun plan(recipes: List<Recipe>): List<BatchStep> {
        val steps = recipes.distinctBy { it.id }.flatMapIndexed { recipeIndex, recipe ->
            var floor = BatchPhase.PREHEAT
            recipe.steps.sortedBy { it.position }.mapIndexed { index, step ->
                val seconds = step.timerSeconds ?: TimerDetector.detect(step.text)
                // Jamais avant l'étape précédente de la même recette.
                val own = phaseOf(step.text, seconds)
                val phase = if (own == BatchPhase.PREHEAT) own else maxOf(own, floor)
                if (phase != BatchPhase.PREHEAT) floor = phase
                Triple(recipeIndex, BatchStep(recipe, index, step.text, phase, seconds), index)
            }
        }
        // Un seul préchauffage par four (même texte à la température près : on garde le premier).
        val preheats = steps.filter { it.second.phase == BatchPhase.PREHEAT }
            .distinctBy { TextNormalization.lowerNoAccents(it.second.text).replace(DIGITS, "#") }
        val others = steps.filter { it.second.phase != BatchPhase.PREHEAT }
        // Cuissons longues : la recette qui cuit le plus longtemps commence d'abord (ordre interne gardé).
        val longest = others.filter { it.second.phase == BatchPhase.LONG_COOK }
            .groupBy { it.first }
            .mapValues { (_, list) -> list.maxOf { it.second.timerSeconds ?: 0 } }
        return (preheats + others)
            .sortedWith(
                compareBy<Triple<Int, BatchStep, Int>> { it.second.phase.ordinal }
                    .thenByDescending { if (it.second.phase == BatchPhase.LONG_COOK) longest[it.first] ?: 0 else 0 }
                    .thenBy { it.first }
                    .thenBy { it.third }
            )
            .map { it.second }
    }
}
