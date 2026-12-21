package com.smartrecipes.shared.domain.ai

import com.smartrecipes.shared.domain.normalization.TimerDetector

/** Échange précédent de la conversation avec l'assistant, renvoyé pour les questions de suite. */
data class AssistantExchange(val question: String, val answer: String)

/**
 * Geste proposé sous une réponse de l'assistant du mode cuisine. Catalogue commun avec le serveur
 * (`supabase/functions/_shared/actions.ts`, contrat : `docs/contrat-ia.md`). Les numéros reçus
 * (1 = premier) sont convertis ici en index (0 = premier).
 */
sealed interface AssistantAction {
    /** Lancer un minuteur de [seconds] ; [label] court (« Cuisson des pâtes »), vide si inconnu. */
    data class Timer(val seconds: Int, val label: String) : AssistantAction

    /**
     * Remplacer l'ingrédient [ingredientIndex] (ordre de la recette) par la ligne [replacement] ;
     * [steps] : texte réécrit par l'IA des étapes qui le nommaient, par index d'étape (vide = aucune).
     */
    data class Substitute(
        val ingredientIndex: Int,
        val replacement: String,
        val steps: Map<Int, String> = emptyMap()
    ) : AssistantAction

    /** Ajouter [item] (« 20 cl de crème fraîche ») à la liste de courses. */
    data class Shopping(val item: String) : AssistantAction

    /** Aller à l'étape [stepIndex]. */
    data class Step(val stepIndex: Int) : AssistantAction

    /** Cuisiner pour [servings] personnes (quantités recalculées). */
    data class Servings(val servings: Int) : AssistantAction

    /** Préchauffer le four à [temperatureC] °C, minuteur de [preheatSeconds]. */
    data class Oven(val temperatureC: Int, val preheatSeconds: Int) : AssistantAction

    companion object {
        /**
         * Types annoncés au serveur (`accepts`) : ceux que cette version sait afficher. Un type
         * absent d'ici n'est jamais demandé à l'IA pour cette version de l'application.
         */
        val ACCEPTED = listOf("timer", "substitute", "shopping", "step", "servings", "oven")
    }
}

/** Réponse de l'assistant : texte court et gestes proposés. */
data class AssistantReply(val answer: String, val actions: List<AssistantAction>) {
    companion object {
        private const val MAX_ACTIONS = 3
        private const val MAX_SECONDS = 24 * 3600

        /**
         * Gestes retenus pour une réponse. [fromServer] null = fonction `recipe-ai` antérieure aux
         * actions : la première durée écrite dans la réponse devient un minuteur (même détecteur que
         * les étapes). Liste vide = le serveur n'a rien proposé, rien n'est deviné.
         */
        fun of(answer: String, fromServer: List<AssistantAction>?): AssistantReply {
            val actions = fromServer
                ?.filter { it !is AssistantAction.Timer || it.seconds in 1..MAX_SECONDS }
                ?.distinctBy { if (it is AssistantAction.Timer) it.seconds else it }
                ?.take(MAX_ACTIONS)
                ?: listOfNotNull(TimerDetector.detect(answer)?.let { AssistantAction.Timer(it, "") })
            return AssistantReply(answer, actions)
        }
    }
}
