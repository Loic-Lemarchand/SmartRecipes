package com.smartrecipes.shared.domain.normalization

/**
 * Étiquettes des recettes, qui servent de filtres dans la bibliothèque : posées par Gemini à la
 * cuisson d'une recette (vocabulaire commun côté serveur, `_shared/tags.ts`), modifiables par
 * l'utilisateur. Mêmes règles des deux côtés : minuscules, sans « # », espaces réduits ;
 * comparaison sans accents ni casse.
 */
object TagVocabulary {

    const val MAX_TAG_LENGTH = 40
    const val MAX_PER_RECIPE = 30
    const val MAX_KNOWN = 80

    /** Forme enregistrée d'une étiquette, ou null si elle est vide ou trop longue. */
    fun normalize(raw: String): String? {
        val tag = TextNormalization.collapseSpaces(raw.trim().trimStart('#')).lowercase()
        return tag.takeIf { it.isNotEmpty() && it.length <= MAX_TAG_LENGTH }
    }

    /** Clé de comparaison : « Végétarien » et « vegetarien » sont la même étiquette. */
    fun key(tag: String): String = TextNormalization.lowerNoAccents(tag.trim())

    /** Étiquettes nettoyées, sans doublon (première forme gardée), dans l'ordre. */
    fun clean(tags: List<String>, max: Int = MAX_PER_RECIPE): List<String> {
        val seen = mutableSetOf<String>()
        return tags.mapNotNull(::normalize).filter { seen.add(key(it)) }.take(max)
    }

    /** Étiquettes d'une bibliothèque, les plus employées d'abord (puis par ordre alphabétique). */
    fun byFrequency(tagLists: List<List<String>>, limit: Int = MAX_KNOWN): List<String> {
        val counts = linkedMapOf<String, Pair<String, Int>>()
        for (tags in tagLists) {
            for (tag in clean(tags)) {
                val k = key(tag)
                val current = counts[k]
                counts[k] = (current?.first ?: tag) to ((current?.second ?: 0) + 1)
            }
        }
        return counts.values
            .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { key(it.first) })
            .take(limit)
            .map { it.first }
    }

    /** Vrai si la recette porte l'étiquette (sans accents ni casse). */
    fun has(tags: List<String>, tag: String): Boolean = tags.any { key(it) == key(tag) }
}
