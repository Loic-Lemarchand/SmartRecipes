package com.smartrecipes.shared.domain.shopping

import com.smartrecipes.shared.domain.model.Aisle
import com.smartrecipes.shared.domain.normalization.IngredientNameNormalizer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/**
 * Classe un ingrédient dans un rayon (design §11.6, D-8) à partir d'un dictionnaire local
 * versionné (`aisles_fr_en.json`). Correspondance du mot-clé normalisé le plus long contenu dans
 * la clé. Inconnu → [Aisle.OTHER]. Aucun appel réseau.
 */
class AisleClassifier(keywords: Map<String, Aisle>) {

    // Mots-clés triés par longueur décroissante : le plus long contenu l'emporte.
    private val sortedKeywords: List<Pair<String, Aisle>> =
        keywords.entries
            .map { it.key to it.value }
            .sortedByDescending { it.first.length }

    /** Classe une clé normalisée (`normalizedName`) dans un rayon. */
    fun classify(normalizedKey: String): Aisle {
        val key = normalizedKey.trim()
        if (key.isEmpty()) return Aisle.OTHER
        return sortedKeywords.firstOrNull { (keyword, _) -> containsWord(key, keyword) }?.second
            ?: Aisle.OTHER
    }

    private fun containsWord(key: String, keyword: String): Boolean {
        if (!key.contains(keyword)) return false
        // Correspondance sur mots entiers : bornes alphanumériques.
        val index = key.indexOf(keyword)
        val before = index - 1
        val after = index + keyword.length
        val boundaryBefore = before < 0 || !key[before].isLetterOrDigit()
        val boundaryAfter = after >= key.length || !key[after].isLetterOrDigit()
        return boundaryBefore && boundaryAfter
    }

    companion object {
        private const val RESOURCE = "/aisles_fr_en.json"

        /** Charge le classifieur depuis la ressource empaquetée. */
        fun fromResources(): AisleClassifier {
            val stream = AisleClassifier::class.java.getResourceAsStream(RESOURCE)
                ?: error("Ressource introuvable : $RESOURCE")
            val content = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return fromJson(content)
        }

        /** Construit le classifieur à partir du contenu JSON (mots-clés par rayon). */
        fun fromJson(json: String): AisleClassifier {
            val root = Json.parseToJsonElement(json).jsonObject
            val keywords = buildMap {
                for ((aisleName, element) in root) {
                    val aisle = Aisle.valueOf(aisleName)
                    for (item in element.jsonArray) {
                        val normalized = IngredientNameNormalizer.normalize(item.toString().trim('"'))
                        if (normalized.isNotBlank()) put(normalized, aisle)
                    }
                }
            }
            return AisleClassifier(keywords)
        }
    }
}
