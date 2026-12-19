package com.smartrecipes.shared.domain.ai

import com.smartrecipes.shared.data.remote.dto.AskActionDto
import com.smartrecipes.shared.data.repository.FunctionsRecipeAi
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Gestes proposés sous une réponse de l'assistant du mode cuisine. */
class AssistantReplyTest {

    @Test
    fun `minuteurs du serveur gardes, doublons et durees hors limites retires`() {
        val reply = AssistantReply.of(
            "Comptez 10 minutes.",
            listOf(
                AssistantAction.Timer(600, "Cuisson"),
                AssistantAction.Timer(600, "Doublon"),
                AssistantAction.Timer(0, "Nul"),
                AssistantAction.Timer(100_000, "Trop long"),
                AssistantAction.Timer(300, "Repos")
            )
        )
        assertEquals(listOf(AssistantAction.Timer(600, "Cuisson"), AssistantAction.Timer(300, "Repos")), reply.actions)
    }

    @Test
    fun `serveur sans actions - duree de la reponse proposee en minuteur`() {
        val reply = AssistantReply.of("Laissez cuire 12 min à feu doux, puis goûtez.", null)
        assertEquals(listOf(AssistantAction.Timer(720, "")), reply.actions)
    }

    @Test
    fun `liste vide du serveur - rien n'est devine`() {
        val reply = AssistantReply.of("Se conserve 3 jours, ou 10 min au congélateur.", emptyList())
        assertEquals(emptyList<AssistantAction>(), reply.actions)
    }

    @Test
    fun `serveur sans actions et reponse sans duree - aucun geste`() {
        assertEquals(emptyList<AssistantAction>(), AssistantReply.of("Remplacez par de l'huile d'olive.", null).actions)
    }

    @Test
    fun `types d'action inconnus ignores, libelle nettoye`() {
        val actions = FunctionsRecipeAi.toActions(
            listOf(
                AskActionDto("timer", 90, "  Repos  "),
                AskActionDto("shopping", null, "beurre"),
                AskActionDto("timer", null, "Sans durée")
            )
        )
        assertEquals(listOf(AssistantAction.Timer(90, "Repos")), actions)
    }

    @Test
    fun `historique - quatre derniers echanges non vides`() {
        val history = (1..6).map { AssistantExchange("q$it", "a$it") } + AssistantExchange(" ", "vide")
        val dto = FunctionsRecipeAi.historyDto(history)
        assertEquals(listOf("q3", "q4", "q5", "q6"), dto?.map { it.question })
        assertNull(FunctionsRecipeAi.historyDto(emptyList()))
    }
}
