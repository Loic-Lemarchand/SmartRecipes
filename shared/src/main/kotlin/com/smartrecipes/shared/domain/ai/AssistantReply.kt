package com.smartrecipes.shared.domain.ai

import com.smartrecipes.shared.domain.normalization.TimerDetector

/** Échange précédent de la conversation avec l'assistant, renvoyé pour les questions de suite. */
data class AssistantExchange(val question: String, val answer: String)

/** Geste proposé sous une réponse de l'assistant du mode cuisine. */
sealed interface AssistantAction {
    /** Lancer un minuteur de [seconds] ; [label] court (« Cuisson des pâtes »), vide si inconnu. */
    data class Timer(val seconds: Int, val label: String) : AssistantAction
}

/** Réponse de l'assistant : texte court et gestes proposés (minuteurs…). */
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
                ?.filterIsInstance<AssistantAction.Timer>()
                ?.filter { it.seconds in 1..MAX_SECONDS }
                ?.distinctBy { it.seconds }
                ?.take(MAX_ACTIONS)
                ?: listOfNotNull(TimerDetector.detect(answer)?.let { AssistantAction.Timer(it, "") })
            return AssistantReply(answer, actions)
        }
    }
}
