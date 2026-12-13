package com.smartrecipes.shared.domain.normalization

/**
 * Nettoyage préalable du texte lu sur des photos (IA locale, 2026-12-13) : retire ce que l'écran ou
 * l'appareil ajoute autour d'une recette (heure de la barre d'état, « 2 photos », « HD », horodatage
 * de l'appareil photo, mentions de capture d'écran), avant l'analyse locale ou l'envoi à l'IA.
 *
 * Prudent : seules des lignes entières sans contenu de recette sont retirées (jamais un mot dans une
 * phrase). Mesuré sur une capture WhatsApp d'un livre : le titre « 13:13 O » disparaît, l'IA reçoit
 * moins de bruit.
 */
object OcrTextCleaner {

    private val NOISE = listOf(
        // Heure de la barre d'état, éventuellement suivie d'une icône lue comme une lettre (« 13:13 O »).
        Regex("""^\d{1,2}:\d{2}(\s+\S{1,3})?$"""),
        // Horodatage incrusté par l'appareil photo (« 2026.11.07 21:06 », « 07/11/2026 21:06 »).
        Regex("""^\d{2,4}[./-]\d{1,2}[./-]\d{1,4}\s*\d{0,2}[:h]?\d{0,2}$"""),
        // Galerie ou messagerie : « 2 photos », « 1 photo », « HD », « Vu à 12:37 ».
        Regex("""^\d+\s+photos?$""", RegexOption.IGNORE_CASE),
        Regex("""^(hd|sd|gif)$""", RegexOption.IGNORE_CASE),
        Regex("""^(vu|lu|seen|read)\s+(à|a|at)\s+\d{1,2}[:h]\d{2}$""", RegexOption.IGNORE_CASE),
        // Batterie, réseau, pourcentage seuls sur la ligne.
        Regex("""^(\d{1,3}\s?%|4g|5g|lte|wi-?fi)$""", RegexOption.IGNORE_CASE)
    )

    /** [text] sans les lignes de bruit d'écran ; l'ordre et le reste du texte sont gardés tels quels. */
    fun clean(text: String): String = text.lines()
        .filterNot { line -> line.trim().let { t -> t.isNotEmpty() && NOISE.any { it.matches(t) } } }
        .joinToString("\n")
        .trim()
}
