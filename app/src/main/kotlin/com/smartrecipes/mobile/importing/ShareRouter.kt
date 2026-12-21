package com.smartrecipes.mobile.importing

import com.smartrecipes.shared.domain.normalization.RecipeTextSplitter
import com.smartrecipes.shared.domain.normalization.UrlNormalizer

/** Cible d'import deduite d'un partage Android (design 10.1). */
sealed interface ShareTarget {
    data class Url(val url: String) : ShareTarget
    data class Text(val text: String) : ShareTarget
    data class Images(val uris: List<String>) : ShareTarget

    /** Vidéo partagée (TikTok, Instagram, galerie) : images clés vers l'import photo. */
    data class Video(val uri: String) : ShareTarget

    /** Fichier de recettes `.smartrecipes` (partagé ou ouvert). */
    data class RecipeFile(val uri: String) : ShareTarget
    data object Unsupported : ShareTarget
}

/**
 * Routage pur d'un contenu partage (design 10.1). Un texte contenant une URL http(s) en tete est
 * route vers l'import URL ; sinon vers l'import texte ; les images vers l'import OCR.
 */
object ShareRouter {

    const val MIN_TEXT = 20
    const val MAX_IMAGES = ImageSizing.MAX_IMAGES

    private val URL_REGEX = Regex("https?://\\S+")

    /** Route un partage texte (ACTION_SEND text/plain). */
    fun routeText(shared: String?): ShareTarget {
        val text = shared?.trim().orEmpty()
        if (text.isEmpty()) return ShareTarget.Unsupported

        // Plusieurs liens (message, liste de favoris) : l'import texte propose une recette par lien.
        if (RecipeTextSplitter.links(text) != null) return ShareTarget.Text(text)

        // Un lien seul ou en tete est route vers l'import URL.
        val firstToken = text.substringBefore(" ").substringBefore("\n")
        if (UrlNormalizer.isValidHttpUrl(firstToken)) return ShareTarget.Url(firstToken)

        // Une URL dans un texte court (legende partagee) est routee vers URL.
        val match = URL_REGEX.find(text)
        if (match != null && text.length <= 200) return ShareTarget.Url(match.value)

        return if (text.length >= MIN_TEXT) ShareTarget.Text(text) else ShareTarget.Unsupported
    }

    /** Route un partage d'images (ACTION_SEND / ACTION_SEND_MULTIPLE image). */
    fun routeImages(uris: List<String>): ShareTarget {
        val limited = uris.filter { it.isNotBlank() }.take(MAX_IMAGES)
        return if (limited.isEmpty()) ShareTarget.Unsupported else ShareTarget.Images(limited)
    }
}
