package com.smartrecipes.mobile.importing

import com.smartrecipes.mobile.R
import com.smartrecipes.shared.domain.model.ImportError
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ImportUiStateTest {

    @Test
    fun `texte trop court refuse`() {
        assertFalse(ImportUiState(text = "trop court").canImport)
        assertTrue(ImportUiState(text = "a".repeat(ImportUiState.MIN_TEXT)).canImport)
    }

    @Test
    fun `lien http ou https uniquement`() {
        val link = ImportUiState(source = ImportSource.LINK)
        assertTrue(link.copy(url = "https://example.com/tarte").canImport)
        assertTrue(link.copy(url = "  http://example.com  ").canImport)
        assertFalse(link.copy(url = "ftp://example.com").canImport)
        assertFalse(link.copy(url = "pas un lien").canImport)
        assertFalse(link.copy(url = "").canImport)
    }

    @Test
    fun `la source active decide du champ verifie`() {
        val state = ImportUiState(text = "a".repeat(40), url = "pas un lien")
        assertTrue(state.canImport)
        assertFalse(state.copy(source = ImportSource.LINK).canImport)
    }

    @Test
    fun `texte au-dela de la limite serveur refuse`() {
        val tooLong = ImportUiState(text = "a".repeat(ImportUiState.MAX_TEXT + 1))
        assertTrue(tooLong.textTooLong)
        assertFalse(tooLong.canImport)
        assertTrue(ImportUiState(text = "a".repeat(ImportUiState.MAX_TEXT)).canImport)
    }

    @Test
    fun `pas de double envoi pendant l analyse`() {
        assertFalse(ImportUiState(text = "a".repeat(40), importing = true).canImport)
    }

    @Test
    fun `images - au moins une, aucune en cours de reduction`() {
        val images = ImportUiState(source = ImportSource.IMAGES)
        assertFalse(images.canImport)
        assertTrue(images.copy(images = listOf("/a.jpg")).canImport)
        assertFalse(images.copy(images = listOf("/a.jpg"), preparingImages = 1).canImport, "attendre la réduction")
        val twoPlusOne = images.copy(images = listOf("/a", "/b"), preparingImages = 1)
        assertEquals(ImageSizing.MAX_IMAGES - 3, twoPlusOne.imageSlots)
        assertEquals(0, images.copy(images = List(ImageSizing.MAX_IMAGES) { "/$it" }).imageSlots)
    }

    @Test
    fun `reduction - jamais agrandie, cote long 2048 et cote court 1536 au plus`() {
        assertEquals(800 to 600, ImageSizing.target(800, 600), "petite image intacte")
        assertEquals(2048 to 1536, ImageSizing.target(4000, 3000), "photo 12 Mpx")
        assertEquals(1536 to 2048, ImageSizing.target(3000, 4000), "photo portrait")
        // Capture d'écran haute : la largeur reste lisible.
        assertEquals(922 to 2048, ImageSizing.target(1080, 2400))
        assertEquals(0 to 0, ImageSizing.target(0, 100))
    }

    @Test
    fun `sous-echantillonnage au decodage sans descendre sous la cible`() {
        assertEquals(1, ImageSizing.sampleSize(1080, 2400, 922, 2048))
        assertEquals(1, ImageSizing.sampleSize(4000, 3000, 2048, 1536), "4000/2 = 2000 < 2048")
        assertEquals(2, ImageSizing.sampleSize(8000, 6000, 2048, 1536), "8000/4 = 2000 < 2048")
        assertEquals(4, ImageSizing.sampleSize(9000, 6000, 2048, 1365))
    }

    @Test
    fun `chemins d une cuisson d images`() {
        assertEquals(listOf("/x/1.jpg", "/x/2.jpg"), ImportImageStore.paths("/x/1.jpg\n\n  /x/2.jpg \n"))
        assertTrue(ImportImageStore.paths("").isEmpty())
    }

    @Test
    fun `message adapte a la source`() {
        assertEquals(
            R.string.import_none_images,
            ImportViewModel.messageFor(ImportError.NoRecipeFound, ImportSource.IMAGES)
        )
        assertEquals(
            R.string.import_none_link,
            ImportViewModel.messageFor(ImportError.NoRecipeFound, ImportSource.LINK)
        )
        assertEquals(
            R.string.import_none_text,
            ImportViewModel.messageFor(ImportError.NoRecipeFound, ImportSource.TEXT)
        )
        assertEquals(
            R.string.import_page_unreadable,
            ImportViewModel.messageFor(ImportError.SourceInaccessible(screenshotHint = true), ImportSource.LINK)
        )
    }
}
