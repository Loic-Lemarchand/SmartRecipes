package com.smartrecipes.mobile.share

import android.content.Intent
import com.smartrecipes.mobile.importing.ShareTarget
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Routage d'un partage Android : lien, texte, images, et partages inutilisables. */
class ShareIntentsTest {

    private val send = Intent.ACTION_SEND

    @Test
    fun `lien partage depuis un navigateur ou un reseau social`() {
        assertEquals(
            ShareTarget.Url("https://www.instagram.com/reel/abc"),
            ShareIntents.target(send, "text/plain", "https://www.instagram.com/reel/abc", null, emptyList())
        )
        assertEquals(
            ShareTarget.Url("https://cuisine.fr/tarte"),
            ShareIntents.target(send, "text/plain", "Regarde ça https://cuisine.fr/tarte", null, emptyList())
        )
    }

    @Test
    fun `texte de recette`() {
        val text = "Crêpes : 250 g de farine, 4 œufs, 50 cl de lait. Mélanger, cuire."
        assertEquals(ShareTarget.Text(text), ShareIntents.target(send, "text/plain", text, null, emptyList()))
    }

    @Test
    fun `texte trop court complete par le sujet`() {
        val target = ShareIntents.target(send, "text/plain", "à tester", "Crêpes de la Chandeleur faciles", emptyList())
        assertEquals(ShareTarget.Text("Crêpes de la Chandeleur faciles\nà tester"), target)
    }

    @Test
    fun `une ou plusieurs images`() {
        assertEquals(
            ShareTarget.Images(listOf("content://a")),
            ShareIntents.target(send, "image/jpeg", null, null, listOf("content://a"))
        )
        assertEquals(
            ShareTarget.Images(listOf("content://a", "content://b")),
            ShareIntents.target(
                Intent.ACTION_SEND_MULTIPLE,
                "image/*",
                null,
                null,
                listOf("content://a", "content://b")
            )
        )
    }

    @Test
    fun `fichier de recettes partage ou ouvert`() {
        assertEquals(
            ShareTarget.RecipeFile("content://f"),
            ShareIntents.target(send, "application/zip", null, null, listOf("content://f"))
        )
        assertEquals(
            ShareTarget.RecipeFile("content://f"),
            ShareIntents.target(send, "application/octet-stream", "Une recette pour toi !", null, listOf("content://f"))
        )
        assertEquals(
            ShareTarget.RecipeFile("content://v"),
            ShareIntents.target(Intent.ACTION_VIEW, "application/octet-stream", null, null, emptyList(), "content://v")
        )
        // Un texte accompagné d'un fichier texte reste un texte.
        val text = "Crêpes : 250 g de farine, 4 œufs, 50 cl de lait. Mélanger, cuire."
        assertEquals(ShareTarget.Text(text), ShareIntents.target(send, "text/plain", text, null, listOf("content://t")))
    }

    @Test
    fun `partages inutilisables`() {
        assertEquals(ShareTarget.Unsupported, ShareIntents.target(send, "image/png", null, null, emptyList()))
        assertEquals(ShareTarget.Unsupported, ShareIntents.target(send, "text/plain", "ok", null, emptyList()))
        assertEquals(
            ShareTarget.Unsupported,
            ShareIntents.target(Intent.ACTION_VIEW, "text/plain", "x", null, emptyList())
        )
    }
}
