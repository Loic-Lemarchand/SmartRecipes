package com.smartrecipes.shared.domain.pricing

import com.smartrecipes.shared.domain.normalization.IngredientNameNormalizer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Unité du prix de référence d'un ingrédient. */
@Serializable
enum class PriceBasis { KG, L, PIECE }

/** D'où vient un prix. */
@Serializable
enum class PriceSource {
    INSEE,

    @SerialName("OPEN_PRICES")
    OPEN_PRICES,

    /** Estimation par recherche web au moment de la mise à jour du fichier (repli, confiance faible). */
    WEB,

    /** Prix saisi par l'utilisateur (« Je paie plutôt… »). */
    USER
}

/** Une ligne du catalogue : ingrédient, mots qui le reconnaissent, prix moyen national. */
@Serializable
data class PriceEntry(
    val key: String,
    val keywords: List<String> = listOf(key),
    val exclude: List<String> = emptyList(),
    val basis: PriceBasis = PriceBasis.KG,
    /** Prix en euros par [basis] ; null pour un ingrédient volontairement non chiffré ([skip]). */
    val price: Double? = null,
    val pieceGrams: Double? = null,
    val densityGPerMl: Double? = null,
    val source: PriceSource = PriceSource.OPEN_PRICES,
    val confidence: String? = null,
    val samples: Int? = null,
    /** Mois du prix (« 2026-10 »). */
    val asOf: String? = null,
    /** Sel, poivre, eau… : coût négligeable, ne compte ni comme estimé ni comme manquant. */
    val skip: Boolean = false
)

/** Fichier `ingredient_prices_fr.json`, produit par `tools/prices/build-prices.mjs`. */
@Serializable
data class PriceFile(
    val version: String? = null,
    val generatedAt: String? = null,
    val attribution: List<String> = emptyList(),
    val items: List<PriceEntry> = emptyList()
)

/**
 * Prix estimés (2026-12-07, `.kiro/specs/smart-recipes/prix-estimes.md`) : catalogue des prix
 * moyens nationaux embarqué dans l'application, préparé hors ligne (Insee, puis Open Prices). Trouve
 * l'entrée d'un nom d'ingrédient normalisé : mots entiers, exclusions, le mot-clé le plus long gagne
 * (comme `AisleClassifier`). Aucun appel réseau.
 */
class PriceCatalog(val file: PriceFile) {

    private class Keyword(val text: String, val entry: PriceEntry, val excludes: List<String>)

    private val keywords: List<Keyword> = file.items.flatMap { entry ->
        val excludes = entry.exclude.map(::fold).filter { it.isNotBlank() }
        entry.keywords.map(::fold).filter { it.isNotBlank() }.map { Keyword(it, entry, excludes) }
    }.sortedByDescending { it.text.length }

    val isEmpty: Boolean get() = file.items.none { it.price != null }

    /** Entrée d'un nom normalisé (`IngredientNameNormalizer`), ou null si inconnu. */
    fun find(normalizedName: String): PriceEntry? {
        val name = fold(normalizedName)
        if (name.isEmpty()) return null
        return keywords.firstOrNull { k ->
            containsWord(name, k.text) && k.excludes.none { containsWord(name, it) }
        }?.entry
    }

    companion object {
        private const val RESOURCE = "/ingredient_prices_fr.json"
        private val json = Json { ignoreUnknownKeys = true }

        val EMPTY = PriceCatalog(PriceFile())

        fun fromJson(content: String): PriceCatalog =
            PriceCatalog(json.decodeFromString(PriceFile.serializer(), content))

        /** Catalogue embarqué ; vide s'il manque ou est illisible (aucun prix affiché). */
        fun fromResources(): PriceCatalog = runCatching {
            val stream = PriceCatalog::class.java.getResourceAsStream(RESOURCE) ?: return EMPTY
            fromJson(stream.bufferedReader(Charsets.UTF_8).use { it.readText() })
        }.getOrDefault(EMPTY)

        /**
         * Nom normalisé, « œ » écrit « oe » (« œufs » et « oeufs » se rejoignent), apostrophes
         * typographiques comme droites (« huile d’olive » = « huile d'olive »).
         */
        private fun fold(name: String): String = IngredientNameNormalizer.normalize(
            name.replace("œ", "oe").replace("Œ", "oe").replace('’', '\'').replace('‘', '\'')
        )

        internal fun containsWord(text: String, word: String): Boolean {
            var index = text.indexOf(word)
            while (index >= 0) {
                val before = index - 1
                val after = index + word.length
                val okBefore = before < 0 || !text[before].isLetterOrDigit()
                val okAfter = after >= text.length || !text[after].isLetterOrDigit()
                if (okBefore && okAfter) return true
                index = text.indexOf(word, index + 1)
            }
            return false
        }
    }
}
