package com.smartrecipes.mobile.photos

import android.util.LruCache
import com.smartrecipes.shared.logging.AppLogger
import java.io.IOException
import java.net.URLEncoder
import java.text.Normalizer
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Photos d'un plat trouvées sur Wikimédia : [specific] montre le plat lui-même (« gratin
 * dauphinois »), [generic] seulement sa catégorie (« soupe » pour une soupe de cabillaud), à
 * proposer après les photos d'Openverse.
 */
data class WikiPhotos(val specific: List<FreeImage>, val generic: List<FreeImage>) {
    val isEmpty: Boolean get() = specific.isEmpty() && generic.isEmpty()

    companion object {
        val NONE = WikiPhotos(emptyList(), emptyList())
    }
}

/** Recherche Wikidata : texte, langue, et si son résultat serait trop générique pour passer en premier. */
internal data class WikiQuery(val text: String, val language: String, val generic: Boolean)

/** Règles pures (testées) : requêtes tirées du titre, reconnaissance d'un plat, licences, textes. */
internal object WikiMatch {

    /**
     * Requêtes dans l'ordre : préfixes du titre de 3 puis 2 mots significatifs (« Gratin
     * dauphinois »), mots-clés anglais de l'IA (« chocolate chip cookies »), puis le premier mot
     * seul (« Risotto »), générique si le titre en compte d'autres.
     */
    fun queries(title: String, language: String, englishKeywords: List<String>): List<WikiQuery> {
        val tokens = title.split(Regex("[,(:;/]")).first().trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        val significant = tokens.indices.filter { isSignificant(tokens[it]) }
        if (significant.isEmpty()) return englishKeywords.toQueries()
        val start = significant.first()
        fun prefix(count: Int) = tokens.subList(start, significant[count - 1] + 1).joinToString(" ")
        val long = listOf(3, 2).filter { it <= significant.size }.map { WikiQuery(prefix(it), language, false) }
        val head = WikiQuery(prefix(1), language, generic = significant.size > 1)
        val keywords = englishKeywords.toQueries()
        val ordered = if (head.generic) long + keywords + head else long + head + keywords
        return ordered.distinctBy { it.text.lowercase() to it.language }.take(MAX_QUERIES)
    }

    private fun List<String>.toQueries() =
        map { it.trim() }.filter { it.isNotEmpty() }.map { WikiQuery(it, "en", generic = false) }

    /** Mots significatifs : minuscules sans accents, mots vides et de présentation retirés, au singulier. */
    fun words(text: String): List<String> =
        normalize(text).split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() && it !in STOP_WORDS }.map(::singular)

    private fun isSignificant(token: String) = words(token).isNotEmpty()

    /** Description Wikidata d'un plat, d'un dessert, d'une boisson… (« type de biscuit », « dish »). */
    fun isDish(description: String?): Boolean =
        description != null && normalize(description).split(Regex("[^a-z]+")).any { singular(it) in DISH_WORDS }

    /**
     * La recherche Wikidata trouve les noms qui COMMENCENT par la requête (« Tori » → « Torino ») :
     * le nom trouvé ne doit contenir que des mots de la requête ou du titre.
     */
    fun matches(found: String, allowed: Set<String>): Boolean =
        words(found).let { it.isNotEmpty() && allowed.containsAll(it) }

    /** Licence acceptée, sous la forme gardée avec la photo ; null : refusée (GFDL, Art Libre…). */
    fun license(shortName: String?): String? {
        val name = shortName?.trim().orEmpty()
        return when {
            name.equals("CC0", true) || name.startsWith("CC0 ", true) -> "cc0"
            name.startsWith("Public domain", true) || name.equals("PD", true) || name.startsWith("PD-", true) -> "pdm"
            CC_BY.matches(name) -> name.uppercase()
            else -> null
        }
    }

    /** Auteur Commons (souvent du HTML : lien vers la page de l'utilisateur) en texte simple et court. */
    fun plainText(html: String?): String? = html
        ?.replace(Regex("<[^>]+>"), " ")
        ?.replace("&amp;", "&")?.replace("&quot;", "\"")?.replace("&#039;", "'")?.replace("&#39;", "'")
        ?.replace("&lt;", "<")?.replace("&gt;", ">")?.replace("&nbsp;", " ")
        ?.replace(Regex("\\s+"), " ")?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?.let { if (it.length > MAX_AUTHOR) it.take(MAX_AUTHOR - 1).trimEnd() + "…" else it }

    /** Miniature Commons d'une autre largeur : seules les largeurs standard sont servies (330 oui, 320 non). */
    fun resized(thumbUrl: String, width: Int): String {
        val clean = thumbUrl.substringBefore('?')
        return Regex("/\\d+px-").find(clean)?.let { clean.replaceRange(it.range, "/${width}px-") } ?: clean
    }

    private fun normalize(text: String): String =
        Normalizer.normalize(text.lowercase().replace("œ", "oe").replace("æ", "ae"), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")

    private fun singular(word: String): String =
        if (word.length > MIN_PLURAL && (word.endsWith('s') || word.endsWith('x'))) word.dropLast(1) else word

    private const val MIN_PLURAL = 3
    private const val MAX_QUERIES = 5
    private const val MAX_AUTHOR = 80
    private val CC_BY = Regex("^CC BY(-SA)? \\d\\.\\d$", RegexOption.IGNORE_CASE)

    private val STOP_WORDS = setOf(
        "a", "au", "aux", "d", "de", "des", "du", "en", "et", "l", "la", "le", "les", "un", "une", "ou", "sur",
        "pour", "par", "avec", "facon", "style", "the", "of", "with", "and", "an", "in", "my", "mon", "ma", "mes",
        "recette", "recettes", "recipe", "recipes", "vrai", "vraie", "vrais", "vraies", "meilleur", "meilleure",
        "meilleurs", "meilleures", "best", "easy", "simple", "simples", "facile", "faciles", "rapide", "rapides",
        "quick", "express", "maison", "homemade", "ultime", "ultimes", "classique", "classiques", "traditionnel",
        "traditionnelle", "mamie", "grand", "mere"
    )

    /** Mots d'une description de plat (au singulier, sans accents). */
    private val DISH_WORDS = setOf(
        "plat", "met", "culinaire", "recette", "dessert", "patisserie", "gateau", "biscuit", "tarte", "tourte",
        "soupe", "potage", "veloute", "sauce", "salade", "pain", "viennoiserie", "confiserie", "entree", "cuisine",
        "crepe", "galette", "quiche", "ragout", "gratin", "beignet", "friandise", "sandwich", "pizza", "boisson",
        "cocktail", "omelette", "curry", "dish", "cake", "pastry", "soup", "bread", "cookie", "stew", "pasta",
        "beverage", "drink", "recipe", "pie", "tart", "confectionery", "snack", "salad"
    )
}

/**
 * Photo du plat tirée de Wikipédia (demandé le 2026-11-09) : l'élément Wikidata du plat et son
 * image principale (P18), toujours hébergée sur Wikimedia Commons, qui n'accepte que des contenus
 * libres. Licences gardées : domaine public, CC0, CC BY et CC BY-SA ; l'auteur et la licence restent
 * avec la photo et sont affichés (attribution obligatoire pour CC BY et BY-SA).
 *
 * Seuls les mots du titre et les mots-clés anglais de l'IA partent vers Wikimédia. Règles d'accès
 * (2026) : requêtes en série, identifiées ([PhotoHttp.USER_AGENT]) ; au premier refus (429) on
 * abandonne, Openverse prend le relais. Résultats gardés en mémoire pour ne pas redemander.
 */
@Singleton
class WikimediaPhotos @Inject constructor() {
    private val json = Json { ignoreUnknownKeys = true }
    private val cache = LruCache<String, WikiPhotos>(CACHE_SIZE)

    /** Ne lève jamais d'erreur (hors annulation) : rien trouvé ou service indisponible → [WikiPhotos.NONE]. */
    suspend fun find(title: String, language: String, englishKeywords: List<String> = emptyList()): WikiPhotos {
        val key = "$language|${title.trim().lowercase()}|${englishKeywords.joinToString("|")}"
        cache.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            try {
                lookup(title, language.takeIf { LANGUAGE.matches(it) } ?: "en", englishKeywords)
                    .also { cache.put(key, it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                AppLogger.warn("wikimedia_unavailable type=${e::class.simpleName} msg=${e.message}")
                WikiPhotos.NONE
            } catch (@Suppress("TooGenericExceptionCaught") e: RuntimeException) {
                AppLogger.warn("wikimedia_unreadable type=${e::class.simpleName}")
                WikiPhotos.NONE
            }
        }
    }

    private fun lookup(title: String, language: String, keywords: List<String>): WikiPhotos {
        val titleWords = WikiMatch.words(title).toSet()
        for (query in WikiMatch.queries(title, language, keywords)) {
            // Mots-clés anglais : le titre (français) ne peut pas compléter le nom trouvé.
            val fromTitle = if (query.language == language) titleWords else emptySet()
            val allowed = WikiMatch.words(query.text).toSet() + fromTitle
            val hits = search(query).filter { WikiMatch.isDish(it.description) && WikiMatch.matches(it.match, allowed) }
            val files = hits.take(MAX_HITS).mapNotNull { hit -> mainImage(hit.id)?.let { hit to it } }
            val images = photos(files, language)
            if (images.isNotEmpty()) {
                return if (query.generic) WikiPhotos(emptyList(), images) else WikiPhotos(images, emptyList())
            }
        }
        return WikiPhotos.NONE
    }

    private class Hit(val id: String, val label: String, val description: String?, val match: String)

    private fun search(query: WikiQuery): List<Hit> {
        val url = "$WIKIDATA?action=wbsearchentities&format=json&type=item&limit=$SEARCH_LIMIT" +
            "&language=${query.language}&uselang=${query.language}&search=${encode(query.text)}"
        val results = read(url)["search"] as? JsonArray ?: return emptyList()
        return results.mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            val id = item.string("id") ?: return@mapNotNull null
            val label = item.string("label").orEmpty()
            val matched = (item["match"] as? JsonObject)?.string("text") ?: label
            Hit(id, label, item.string("description"), matched)
        }
    }

    /** Image principale (P18) de l'élément : nom de fichier sur Commons. */
    private fun mainImage(id: String): String? {
        val url = "$WIKIDATA?action=wbgetclaims&format=json&property=P18&entity=${encode(id)}"
        val claims = (read(url)["claims"] as? JsonObject)?.get("P18") as? JsonArray ?: return null
        return claims.firstNotNullOfOrNull { claim ->
            (((claim as? JsonObject)?.get("mainsnak") as? JsonObject)?.get("datavalue") as? JsonObject)?.string("value")
        }
    }

    /** Licence, auteur et miniatures des fichiers (une requête pour tous). */
    private fun photos(files: List<Pair<Hit, String>>, language: String): List<FreeImage> {
        if (files.isEmpty()) return emptyList()
        val titles = files.joinToString("|") { "File:${it.second}" }
        val url = "$COMMONS?action=query&format=json&formatversion=2&prop=imageinfo&iiprop=url%7Cextmetadata%7Cmime" +
            "&iiurlwidth=$PHOTO_WIDTH&iiextmetadatafilter=LicenseShortName%7CArtist%7CCredit" +
            "&iiextmetadatalanguage=$language&titles=${encode(titles)}"
        val pages = ((read(url)["query"] as? JsonObject)?.get("pages") as? JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }
            .associateBy { it.string("title")?.removePrefix("File:")?.replace('_', ' ') }
        return files.mapNotNull { (hit, file) -> pages[file.replace('_', ' ')]?.let { toImage(hit, file, it) } }
    }

    private fun toImage(hit: Hit, file: String, page: JsonObject): FreeImage? {
        val info = (page["imageinfo"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        if (info.string("mime") !in PHOTO_TYPES) return null
        val metadata = info["extmetadata"] as? JsonObject
        fun meta(name: String) = (metadata?.get(name) as? JsonObject)?.string("value")
        val license = WikiMatch.license(meta("LicenseShortName")) ?: return null
        val author = WikiMatch.plainText(meta("Artist")) ?: WikiMatch.plainText(meta("Credit"))
        // CC BY et BY-SA : sans auteur, impossible de créditer correctement → photo écartée.
        if (author == null && license != "cc0" && license != "pdm") return null
        val photo = info.string("thumburl") ?: info.string("url") ?: return null
        if (!photo.startsWith("https://")) return null
        return FreeImage(
            id = "$ID_PREFIX$file",
            title = hit.label.ifBlank { null },
            url = photo.substringBefore('?'),
            thumbnail = WikiMatch.resized(photo, THUMB_WIDTH),
            creator = author,
            license = license,
            provider = PROVIDER,
            landingUrl = info.string("descriptionurl")
        )
    }

    private fun read(url: String): JsonObject =
        json.parseToJsonElement(PhotoHttp.get(url).decodeToString()) as? JsonObject
            ?: throw IOException("wikimedia_invalid")

    private fun JsonObject.string(name: String): String? = (
        get(
            name
        ) as? JsonPrimitive
        )?.takeIf { it.isString }?.content

    private fun encode(text: String) = URLEncoder.encode(text, "UTF-8")

    companion object {
        const val PROVIDER = "Wikimedia Commons"
        const val ID_PREFIX = "wikimedia:"
        private const val WIKIDATA = "https://www.wikidata.org/w/api.php"
        private const val COMMONS = "https://commons.wikimedia.org/w/api.php"
        private const val SEARCH_LIMIT = 5
        private const val MAX_HITS = 2
        private const val PHOTO_WIDTH = 1280
        private const val THUMB_WIDTH = 330
        private const val CACHE_SIZE = 40
        private val LANGUAGE = Regex("^[a-z]{2,3}$")
        private val PHOTO_TYPES = setOf("image/jpeg", "image/png", "image/webp")
    }
}
