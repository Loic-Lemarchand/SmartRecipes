package com.smartrecipes.mobile.photos

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.smartrecipes.shared.domain.ai.RecipeAi
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.i18n.AppLocale
import java.io.IOException
import java.net.URLEncoder
import java.text.Normalizer
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Photo libre (demandé le 2026-11-07) trouvée sur Openverse (catalogue ouvert de WordPress, sans
 * clé d'API : uniquement CC0 ou domaine public) ou, depuis le 2026-11-09, sur Wikimedia Commons
 * (photo du plat sur Wikipédia : domaine public, CC0, CC BY ou CC BY-SA, auteur obligatoirement
 * crédité). [license] : `cc0`, `pdm` ou le nom court de la licence (« CC BY-SA 4.0 »).
 */
@Serializable
data class FreeImage(
    val id: String,
    val title: String? = null,
    val url: String,
    val thumbnail: String? = null,
    val creator: String? = null,
    val license: String,
    val provider: String? = null,
    /** Page de la photo chez sa source (lien du crédit). */
    @SerialName("foreign_landing_url") val landingUrl: String? = null
) {
    /** Version pleine taille servie par Openverse : repli si la source d'origine ne répond pas. */
    val proxiedUrl: String?
        get() = "$API/$id/thumb/?full_size=true".takeUnless { id.startsWith(WikimediaPhotos.ID_PREFIX) }

    internal companion object {
        const val API = "https://api.openverse.org/v1/images"
    }
}

@Serializable
private class OpenverseResponse(@SerialName("results") val results: List<FreeImage> = emptyList())

/** Résultat d'une recherche : la requête réellement utilisée (affichée, modifiable) et les images. */
data class FreeImageResults(val query: String, val images: List<FreeImage>)

/**
 * Requêtes Openverse tirées d'un titre de recette. Le catalogue est surtout indexé en anglais : un
 * titre français ne donne presque rien (« Poulet basquaise » : 0 résultat, « chicken » : des
 * centaines). Les mots culinaires connus sont traduits, les mots vides retirés, puis la requête est
 * raccourcie jusqu'à trouver des images (la recherche exige tous les mots).
 */
object FoodQuery {

    fun candidates(title: String): List<String> {
        val text = PHRASES.entries.fold(" ${normalize(title)} ") { acc, (fr, en) -> acc.replace(" $fr ", " $en ") }
        val words = text.split(Regex("[^a-z]+")).filter { it.length >= 2 && it !in STOP_WORDS }
        val translated = words.mapNotNull(::translate).distinct()
        return buildList {
            if (translated.isNotEmpty()) {
                add(translated.take(MAX_WORDS).joinToString(" "))
                if (translated.size > 2) add(translated.take(2).joinToString(" "))
                add(translated.first())
            }
            words.takeIf { it.isNotEmpty() }?.let { add(it.take(MAX_WORDS).joinToString(" ")) }
        }.distinct()
    }

    private fun translate(word: String): String? =
        FR_EN[word] ?: FR_EN[word.removeSuffix("s")] ?: FR_EN[word.removeSuffix("x")] ?: word.takeIf { it in ENGLISH }

    private fun normalize(text: String): String =
        Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

    private const val MAX_WORDS = 3

    private val STOP_WORDS = setOf(
        "de", "du", "des", "la", "le", "les", "au", "aux", "et", "en", "un", "une", "a", "l", "d", "ma", "mon",
        "mes", "sa", "son", "ses", "sur", "avec", "sans", "pour", "par", "facon", "maison", "recette", "fait",
        "faite", "express", "rapide", "facile", "simple", "leger", "legere", "light", "mamie", "grand", "mere",
        "the", "and", "with", "of"
    )

    /** Mots culinaires français → anglais (noms de plats déjà internationaux : identiques). */
    private val FR_EN: Map<String, String> = mapOf(
        // Viandes, poissons
        "poulet" to "chicken", "volaille" to "chicken", "dinde" to "turkey", "canard" to "duck",
        "boeuf" to "beef", "veau" to "veal", "porc" to "pork", "agneau" to "lamb", "jambon" to "ham",
        "lardons" to "bacon", "lard" to "bacon", "bacon" to "bacon", "saucisse" to "sausage", "chorizo" to "chorizo",
        "steak" to "steak", "viande" to "meat", "hache" to "minced", "boulettes" to "meatballs", "lapin" to "rabbit",
        "poisson" to "fish", "saumon" to "salmon", "thon" to "tuna", "cabillaud" to "cod", "crevettes" to "shrimp",
        "moules" to "mussels", "calamars" to "squid", "truite" to "trout",
        // Légumes
        "legumes" to "vegetables", "pomme" to "apple", "pommes" to "apple",
        "patate" to "potato", "carotte" to "carrot", "courgette" to "zucchini", "aubergine" to "eggplant",
        "tomate" to "tomato", "oignon" to "onion", "ail" to "garlic", "poivron" to "pepper", "epinards" to "spinach",
        "champignon" to "mushroom", "chou" to "cabbage", "brocoli" to "broccoli", "haricots" to "beans",
        "lentilles" to "lentils", "pois" to "peas", "poireau" to "leek",
        "potiron" to "pumpkin", "citrouille" to "pumpkin", "butternut" to "butternut", "salade" to "salad",
        "concombre" to "cucumber", "avocat" to "avocado", "mais" to "corn", "asperges" to "asparagus",
        "endives" to "endive", "betterave" to "beetroot",
        // Féculents, bases
        "riz" to "rice", "pates" to "pasta", "spaghetti" to "spaghetti", "tagliatelles" to "tagliatelle",
        "lasagnes" to "lasagna", "nouilles" to "noodles", "semoule" to "couscous", "couscous" to "couscous",
        "quinoa" to "quinoa", "pain" to "bread", "baguette" to "baguette", "farine" to "flour", "oeuf" to "egg",
        "oeufs" to "eggs", "fromage" to "cheese", "chevre" to "goat cheese", "mozzarella" to "mozzarella",
        "parmesan" to "parmesan", "creme" to "cream", "beurre" to "butter", "lait" to "milk", "yaourt" to "yogurt",
        // Plats
        "soupe" to "soup", "veloute" to "soup", "potage" to "soup", "ragout" to "stew", "mijote" to "stew",
        "roti" to "roast", "grille" to "grilled", "frites" to "fries", "puree" to "mashed", "gratin" to "gratin",
        "quiche" to "quiche", "tarte" to "tart", "tartelettes" to "tart", "tourte" to "pie", "omelette" to "omelette",
        "crepes" to "crepes", "crepe" to "crepe", "galette" to "galette", "pizza" to "pizza", "burger" to "burger",
        "sandwich" to "sandwich", "wrap" to "wrap", "risotto" to "risotto", "curry" to "curry", "chili" to "chili",
        "tajine" to "tagine", "paella" to "paella", "brochettes" to "skewers", "nems" to "spring rolls",
        "sushi" to "sushi", "ramen" to "ramen", "taboule" to "tabbouleh", "houmous" to "hummus",
        "ratatouille" to "ratatouille", "blanquette" to "stew", "bourguignon" to "beef stew",
        "croque" to "toastie", "cassoulet" to "cassoulet",
        "choucroute" to "sauerkraut", "raclette" to "raclette", "fondue" to "fondue", "tartiflette" to "tartiflette",
        "flan" to "flan", "basquaise" to "peppers", "provencale" to "provencal", "pistou" to "pesto",
        "pesto" to "pesto", "carbonara" to "carbonara", "bolognaise" to "bolognese", "sauce" to "sauce",
        // Desserts
        "gateau" to "cake", "cake" to "cake", "cookies" to "cookies", "cookie" to "cookie", "biscuits" to "biscuits",
        "brownie" to "brownie", "muffins" to "muffins", "madeleines" to "madeleines", "financiers" to "cakes",
        "cheesecake" to "cheesecake", "tiramisu" to "tiramisu", "mousse" to "mousse",
        "glace" to "ice cream", "sorbet" to "sorbet", "clafoutis" to "clafoutis", "crumble" to "crumble",
        "compote" to "compote", "confiture" to "jam", "brioche" to "brioche", "pancakes" to "pancakes",
        "gaufres" to "waffles", "beignets" to "donuts", "macarons" to "macarons", "eclair" to "eclair",
        "chocolat" to "chocolate", "eclats" to "chip", "pepites" to "chip", "vanille" to "vanilla",
        "caramel" to "caramel", "citron" to "lemon", "orange" to "orange", "fraise" to "strawberry",
        "framboise" to "raspberry", "myrtilles" to "blueberry", "banane" to "banana", "poire" to "pear",
        "abricot" to "apricot", "peche" to "peach", "cerise" to "cherry", "noix" to "walnut", "amande" to "almond",
        "noisette" to "hazelnut", "coco" to "coconut", "miel" to "honey", "sucre" to "sugar"
    )

    /** Expressions traduites d'un bloc, avant le mot à mot (« pommes de terre » n'est pas « apple »). */
    private val PHRASES: Map<String, String> = mapOf(
        "pommes de terre" to "potato", "pomme de terre" to "potato", "fruits de mer" to "seafood",
        "pois chiches" to "chickpea", "patate douce" to "sweet potato", "patates douces" to "sweet potato",
        "creme brulee" to "creme brulee", "pot au feu" to "beef stew", "hachis parmentier" to "shepherds pie",
        "croque monsieur" to "croque monsieur", "ile flottante" to "floating island", "pain perdu" to "french toast"
    )

    /** Mots anglais déjà présents dans le titre ou issus d'une expression : gardés tels quels. */
    private val ENGLISH: Set<String> =
        (FR_EN.values + PHRASES.values).flatMap { it.split(" ") }.toSet() + setOf("sweet", "french", "toast")
}

/**
 * Recherche Openverse (CC0 et domaine public uniquement, contenu adulte exclu) et photo du plat sur
 * Wikipédia ([WikimediaPhotos]), avec les miniatures associées. Seuls les mots de la recherche
 * partent vers Openverse et Wikimédia : aucune donnée du compte (le titre et les ingrédients passent
 * par la fonction `recipe-ai` pour les mots-clés).
 */
@Singleton
class FreeImageSearch @Inject constructor(
    private val recipeAi: RecipeAi,
    private val wikimedia: WikimediaPhotos
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val thumbs = LruCache<String, ImageBitmap>(THUMB_CACHE)

    /**
     * Image AUTOMATIQUE d'un import (rien n'est affiché à l'utilisateur) : la photo du plat sur
     * Wikipédia d'abord (le plat lui-même, bien plus juste), puis Openverse avec les requêtes
     * anglaises de l'IA (sens du plat, pas mot à mot), sinon le dictionnaire local (hors ligne,
     * quota épuisé). Le choix manuel, lui, cherche le texte affiché tel quel ([searchExact]).
     */
    suspend fun suggest(recipe: Recipe): FreeImageResults = coroutineScope {
        val fromAi = runCatching { recipeAi.imageKeywords(recipe) }
            .onFailure { if (it is CancellationException) throw it }
            .getOrDefault(emptyList())
        val language = recipe.language?.lowercase() ?: AppLocale.contentLanguage()
        val wiki = async { wikimedia.find(recipe.title, language, fromAi) }
        val candidates = (fromAi + FoodQuery.candidates(recipe.title)).distinct()
            .ifEmpty { listOf(recipe.title.trim()) }
        withWikipedia(wiki.await(), runCatching { collect(candidates) }, fallbackQuery = candidates.first())
    }

    /**
     * Choix manuel d'une photo : exactement le texte affiché (titre de la recette à l'ouverture, ou
     * texte saisi), jamais reformulé ni traduit (reformulation retirée le 2026-11-09 à la demande du
     * propriétaire). Page 1 : photo du plat sur Wikipédia en tête, puis Openverse ; [page] > 1 :
     * page suivante d'Openverse (« Plus de photos »). [language] : langue du texte (Wikipédia).
     */
    suspend fun searchExact(query: String, language: String? = null, page: Int = 1): FreeImageResults {
        val text = query.trim()
        if (page > 1) return FreeImageResults(text, search(text, page))
        return coroutineScope {
            val wiki = async { wikimedia.find(text, language?.lowercase() ?: AppLocale.contentLanguage()) }
            val openverse = runCatching { FreeImageResults(text, search(text)) }
            withWikipedia(wiki.await(), openverse, fallbackQuery = text)
        }
    }

    /**
     * Photos Wikipédia du plat en tête, génériques (« soupe ») après celles d'Openverse. Openverse
     * en panne mais Wikipédia trouvé : ses photos suffisent ; sinon l'erreur remonte.
     */
    private fun withWikipedia(
        wiki: WikiPhotos,
        openverse: Result<FreeImageResults>,
        fallbackQuery: String
    ): FreeImageResults {
        openverse.exceptionOrNull()?.let { if (it is CancellationException || wiki.isEmpty) throw it }
        val found = openverse.getOrNull() ?: FreeImageResults(fallbackQuery, emptyList())
        val images = (wiki.specific + found.images + wiki.generic).distinctBy { it.id }
        return found.copy(images = images)
    }

    private suspend fun collect(candidates: List<String>): FreeImageResults {
        var shown: String? = null
        val images = LinkedHashMap<String, FreeImage>()
        for (query in candidates) {
            val found = search(query)
            if (found.isEmpty()) continue
            if (shown == null) shown = query
            found.forEach { images.putIfAbsent(it.id, it) }
            if (images.size >= PAGE_SIZE * 2 || query != shown) break
        }
        return FreeImageResults(shown ?: candidates.firstOrNull().orEmpty(), images.values.toList())
    }

    /** @throws IOException réseau indisponible ou réponse invalide. */
    suspend fun search(query: String, page: Int = 1): List<FreeImage> = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val body = PhotoHttp.get("${FreeImage.API}/?q=$q&license=cc0,pdm&mature=false&page_size=$PAGE_SIZE&page=$page")
        runCatching { json.decodeFromString<OpenverseResponse>(body.decodeToString()).results }
            .getOrElse { throw IOException("openverse_invalid") }
            .filter { it.url.startsWith("https://") }
    }

    /** Miniature (cache mémoire) ; null si indisponible. */
    suspend fun thumbnail(image: FreeImage): ImageBitmap? {
        thumbs.get(image.id)?.let { return it }
        val url = image.thumbnail ?: "${FreeImage.API}/${image.id}/thumb/"
        return withContext(Dispatchers.IO) {
            runCatching { PhotoHttp.get(url) }.getOrNull()
                ?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                ?.asImageBitmap()
                ?.also { thumbs.put(image.id, it) }
        }
    }

    private companion object {
        // Plafond Openverse des requêtes anonymes (au-delà : 401).
        const val PAGE_SIZE = 20
        const val THUMB_CACHE = 60
    }
}
