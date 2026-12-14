package com.smartrecipes.shared.domain.normalization

/**
 * Étiquettes déduites sans IA (2026-12-07) pour les recettes analysées sur le téléphone, qui n'en
 * recevaient presque pas (seulement « rapide ») et échappaient donc aux filtres de la bibliothèque.
 * Même vocabulaire que l'IA (`supabase/functions/_shared/tags.ts`) : type de plat d'après le titre,
 * 1 ou 2 ingrédients principaux (viande, poisson… d'après les ingrédients ; pâtes, riz… seulement
 * s'ils sont dans le titre). Aucun régime n'est déduit : un régime faux peut être dangereux.
 */
object AutoTags {

    private const val MAX_MAIN_INGREDIENTS = 2

    /** [atStart] : le mot doit ouvrir le titre (« Sauce tomate », pas « Poulet sauce moutarde »). */
    private class Family(val tag: String, words: String, atStart: Boolean = false) {
        private val alternatives = words.split("|").joinToString("|") { Regex.escape(it) }
        val regex = Regex(
            (if (atStart) "^\\s*" else "(^|[^\\p{L}])") + "($alternatives)[sx]?(?=[^\\p{L}]|$)"
        )

        fun matches(text: String) = regex.containsMatchIn(text)
    }

    /** Protéines : reconnues dans les ingrédients. */
    private val PROTEINS = listOf(
        Family("poulet", "poulet|volaille|chicken"),
        Family("bœuf", "boeuf|bœuf|steak|beef|bavette|paleron|joue de boeuf"),
        Family("porc", "porc|lardon|jambon|bacon|saucisse|chorizo|echine|filet mignon|pork|ham"),
        Family("agneau", "agneau|mouton|lamb"),
        Family("canard", "canard|magret|duck"),
        Family(
            "poisson",
            "poisson|saumon|thon|cabillaud|colin|merlu|truite|sardine|maquereau|dorade|fish|salmon|tuna|cod"
        ),
        Family(
            "fruits de mer",
            "crevette|gambas|moule|calamar|seiche|poulpe|crabe|homard|langoustine|saint-jacques|huitre|shrimp|prawn"
        )
    )

    /** Ingrédients de base : seulement quand le titre les nomme (« Risotto aux champignons » → riz). */
    private val STAPLES = listOf(
        Family("pâtes", "pates|spaghetti|tagliatelle|penne|lasagne|linguine|fusilli|gnocchi|ravioli|pasta|macaroni"),
        Family("riz", "riz|risotto|paella|rice"),
        Family("légumineuses", "lentille|pois chiche|haricot rouge|haricot blanc|flageolet|houmous|dahl|dal"),
        Family("chocolat", "chocolat|chocolate|cacao"),
        Family("fromage", "fromage|cheese|raclette|tartiflette|fondue"),
        Family("œufs", "oeuf|œuf|omelette|egg")
    )

    private val TYPES = listOf(
        Family(
            "dessert",
            "gateau|cookie|brownie|muffin|crumble|clafoutis|tiramisu|fondant|panna cotta|sorbet|creme glacee|" +
                "madeleine|financier|macaron|compote|mousse au chocolat|creme brulee|creme caramel|tarte tatin|" +
                "cheesecake|far breton|riz au lait|ile flottante|meringue|profiterole|eclair|cake au citron|" +
                "banana bread|pain perdu|dessert"
        ),
        Family("sauce", "sauce|vinaigrette|pesto|mayonnaise|aioli|bechamel|coulis", atStart = true),
        Family("boisson", "smoothie|cocktail|limonade|milkshake|chocolat chaud|jus|infusion|sirop", atStart = true),
        Family("pain", "brioche|focaccia|baguette|naan|bagel|fougasse|pain de mie|pain maison|pain complet"),
        Family("apéritif", "tapenade|houmous|gougere|verrine|blinis|aperitif|tartinade|guacamole"),
        Family("petit-déjeuner", "pancake|granola|porridge|petit-dejeuner|petit dejeuner")
    )

    /** Étiquettes déduites de [title] et des noms d'[ingredients] (recette en français). */
    fun derive(title: String?, ingredients: List<String>): List<String> {
        val titleText = TextNormalization.lowerNoAccents(title.orEmpty())
        val ingredientTexts = ingredients.map(TextNormalization::lowerNoAccents)
        val tags = mutableListOf<String>()
        TYPES.firstOrNull { it.matches(titleText) }?.let { tags += it.tag }
        // Le titre d'abord (« Poulet basquaise »), puis les ingrédients.
        val inTitle = (PROTEINS + STAPLES).filter { it.matches(titleText) }
        val inIngredients = PROTEINS.filter { family -> ingredientTexts.any(family::matches) }
        tags += (inTitle + inIngredients).map { it.tag }.distinct().take(MAX_MAIN_INGREDIENTS)
        return tags
    }
}
