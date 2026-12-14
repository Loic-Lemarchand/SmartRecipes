package com.smartrecipes.mobile.library

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 2026-12-14 : après la connexion, la bibliothèque vide dit que les recettes arrivent. */
class LibraryDownloadingStateTest {

    @Test
    fun `bibliotheque vide pendant le premier telechargement - attente, pas page vide`() {
        val state = LibraryUiState(loading = false, totalCount = 0, downloading = true)
        assertTrue(state.waitingForDownload)
        assertFalse(state.isEmpty)
    }

    @Test
    fun `bibliotheque vide hors telechargement - page vide`() {
        val state = LibraryUiState(loading = false, totalCount = 0, downloading = false)
        assertTrue(state.isEmpty)
        assertFalse(state.waitingForDownload)
    }

    @Test
    fun `des recettes deja la - ni attente plein ecran ni page vide`() {
        val state = LibraryUiState(loading = false, totalCount = 3, downloading = true)
        assertFalse(state.waitingForDownload)
        assertFalse(state.isEmpty)
    }
}
