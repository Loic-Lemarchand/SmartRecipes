package com.smartrecipes.shared.data.repository

import com.smartrecipes.shared.domain.model.RecipeChoice
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Entrée d'une cuisson dans `import_jobs.input_ref` : la source, suivie, seulement quand elle
 * contient plusieurs recettes, d'un séparateur de contrôle et des précisions en JSON (recettes à
 * proposer, ou titre de celle à garder). Pas de nouvelle colonne, donc pas de migration.
 */
internal object CookingInputCodec {

    @Serializable
    data class Details(val only: String? = null, val choices: List<RecipeChoice> = emptyList())

    private const val SEPARATOR = '\u001E'
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(input: String, details: Details): String {
        val source = input.replace(SEPARATOR, ' ')
        return if (details == Details()) {
            source
        } else {
            source + SEPARATOR + json.encodeToString(Details.serializer(), details)
        }
    }

    fun decode(stored: String): Pair<String, Details> {
        val cut = stored.lastIndexOf(SEPARATOR)
        if (cut < 0) return stored to Details()
        val details = runCatching { json.decodeFromString(Details.serializer(), stored.substring(cut + 1)) }
        return stored.substring(0, cut) to details.getOrDefault(Details())
    }
}
