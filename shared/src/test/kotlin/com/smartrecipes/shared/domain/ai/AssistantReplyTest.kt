package com.smartrecipes.shared.domain.ai

import com.smartrecipes.shared.data.remote.dto.AskActionDto
import com.smartrecipes.shared.data.remote.dto.AskStepDto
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
    fun `catalogue - chaque type converti, numeros en index, inconnus et incomplets ignores`() {
        val actions = FunctionsRecipeAi.toActions(
            listOf(
                AskActionDto("timer", seconds = 90, label = "  Repos  "),
                AskActionDto(
                    "substitute",
                    ingredient = 2,
                    replacement = " 80 g d'huile ",
                    steps = listOf(AskStepDto(3, " Chauffer l'huile "), AskStepDto(0, "hors recette"))
                ),
                AskActionDto("shopping", item = "20 cl de crème"),
                AskActionDto("step", step = 3),
                AskActionDto("servings", servings = 6),
                AskActionDto("oven", temperatureC = 180),
                AskActionDto("teleport"),
                AskActionDto("timer", label = "Sans durée"),
                AskActionDto("step", step = 0),
                AskActionDto("substitute", ingredient = 1)
            )
        )
        assertEquals(
            listOf(
                AssistantAction.Timer(90, "Repos"),
                AssistantAction.Substitute(1, "80 g d'huile", mapOf(2 to "Chauffer l'huile")),
                AssistantAction.Shopping("20 cl de crème"),
                AssistantAction.Step(2),
                AssistantAction.Servings(6),
                AssistantAction.Oven(180, 600)
            ),
            actions
        )
    }

    @Test
    fun `trois gestes au plus, tous types confondus`() {
        val reply = AssistantReply.of(
            "Oui.",
            listOf(
                AssistantAction.Step(1),
                AssistantAction.Step(1),
                AssistantAction.Shopping("beurre"),
                AssistantAction.Servings(4),
                AssistantAction.Oven(200, 600)
            )
        )
        assertEquals(
            listOf(AssistantAction.Step(1), AssistantAction.Shopping("beurre"), AssistantAction.Servings(4)),
            reply.actions
        )
    }

    @Test
    fun `historique - quatre derniers echanges non vides`() {
        val history = (1..6).map { AssistantExchange("q$it", "a$it") } + AssistantExchange(" ", "vide")
        val dto = FunctionsRecipeAi.historyDto(history)
        assertEquals(listOf("q3", "q4", "q5", "q6"), dto?.map { it.question })
        assertNull(FunctionsRecipeAi.historyDto(emptyList()))
    }
}
