package com.smartrecipes.mobile.create

import androidx.lifecycle.SavedStateHandle
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Saisie de l'éditeur gardée à travers l'arrêt du processus, et confirmation avant de la perdre. */
class EditorDraftStoreTest {

    private val ingredientId = UUID.randomUUID()

    private val typed = EditorUiState(
        title = "Gratin",
        description = "Le vrai",
        people = "6",
        ingredients = listOf(EditorLine("1 kg de pommes de terre", ingredientId), EditorLine("50 cl de crème")),
        steps = listOf(EditorLine("Cuire 1 h.")),
        notes = "Meilleur réchauffé",
        tags = listOf("plat"),
        ingredientInput = "2 gousses d'ail"
    )

    @Test
    fun `saisie retrouvee apres l'arret du processus`() {
        val handle = SavedStateHandle()
        EditorDraftStore.save(handle, typed)
        // Nouveau ViewModel après l'arrêt : même SavedStateHandle, état de départ vide.
        val restored = EditorDraftStore.restore(handle, EditorUiState())
        assertEquals(typed.draft(), restored.draft())
        assertEquals(ingredientId, restored.ingredients[0].sourceId)
        assertEquals("2 gousses d'ail", restored.ingredientInput)
    }

    @Test
    fun `sans saisie sauvegardee - etat de depart inchange`() {
        val base = EditorUiState(title = "Recette chargée")
        assertEquals(base, EditorDraftStore.restore(SavedStateHandle(), base))
    }

    @Test
    fun `quitter demande confirmation seulement si la saisie a change`() {
        assertFalse(EditorUiState().hasChanges)
        assertTrue(EditorUiState(title = "Brouillon").hasChanges)
        assertTrue(EditorUiState(ingredientInput = "sel").hasChanges)
        val loaded = typed.copy(baseline = typed.draft())
        assertFalse(loaded.hasChanges)
        assertTrue(loaded.copy(title = "Gratin dauphinois").hasChanges)
        assertTrue(loaded.copy(notes = "").hasChanges)
        assertFalse(loaded.copy(title = "Gratin dauphinois", saved = true).hasChanges)
    }
}
