package com.smartrecipes.shared.domain.normalization

import com.smartrecipes.shared.domain.model.DietFlag
import com.smartrecipes.shared.domain.model.Recipe

/**
 * Régimes contredits par les ingrédients (même règles que `supabase/functions/_shared/diet.ts`) :
 * une quiche aux lardons n'est pas « sans porc », quoi qu'en dise l'IA. Retirer un régime n'est
 * jamais dangereux, en afficher un faux peut l'être (allergie, religion) : les listes privilégient
 * le retrait. Sert aussi au filtre « Pour mon foyer » : une recette dont un ingrédient contredit
 * un régime du foyer est masquée (d'après les ingrédients écrits ; un nom inconnu passe).
 */
object DietRules {

    private fun words(list: String) = list.split("|").map(TextNormalization::lowerNoAccents)

    private val PORK = words(
        "porc|lardon|lard|jambon|bacon|saucisse|saucisson|chorizo|pancetta|guanciale|coppa|rillettes|andouille|" +
            "boudin|mortadelle|prosciutto|speck|chipolata|pork|ham|sausage|pepperoni|salami"
    )
    private val MEAT_FISH = PORK + words(
        "poulet|volaille|boeuf|veau|agneau|mouton|canard|dinde|lapin|viande|steak|escalope|magret|foie|gibier|" +
            "merguez|poisson|saumon|thon|cabillaud|colin|merlu|truite|sardine|anchois|maquereau|crevette|gambas|" +
            "moule|calamar|seiche|poulpe|crabe|homard|langoustine|saint-jacques|huitre|surimi|gelatine|" +
            "fond de veau|nuoc mam|sauce poisson|chicken|beef|veal|lamb|duck|turkey|meat|fish|salmon|tuna|cod|" +
            "shrimp|prawn|anchovy|gelatin|oyster|squid"
    )
    private val LACTOSE = words(
        "lait|creme|beurre|fromage|yaourt|yogourt|gruyere|parmesan|mozzarella|feta|mascarpone|ricotta|emmental|" +
            "comte|chevre|roquefort|camembert|brie|raclette|reblochon|lactose|milk|cream|butter|cheese|yogurt"
    )
    private val ANIMAL = MEAT_FISH + LACTOSE + words("oeuf|œuf|jaune d'oeuf|miel|egg|honey")
    private val GLUTEN = words(
        "farine|pate brisee|pate feuilletee|pate sablee|pate a pizza|pates|spaghetti|tagliatelle|penne|lasagne|" +
            "pain|brioche|semoule|boulgour|couscous|ble|orge|seigle|epeautre|biscuit|chapelure|croissant|nouilles|" +
            "sauce soja|biere|flour|pasta|bread|noodle|wheat|barley|rye|breadcrumb"
    )
    private val NUTS = words(
        "noix|amande|noisette|cajou|pistache|arachide|cacahuete|pecan|macadamia|praline|nut|almond|peanut|" +
            "hazelnut|cashew|walnut|pistachio"
    )
    private val NOT_DAIRY = words(
        "lait de coco|lait d'amande|lait de soja|lait d'avoine|lait de riz|lait vegetal|creme de coco|" +
            "creme vegetale|creme de soja|beurre de cacahuete|beurre d'arachide|beurre vegetal|fromage vegetal|" +
            "yaourt vegetal|yaourt de soja|coconut milk|almond milk|oat milk|soy milk|peanut butter|coconut cream"
    )
    private val NOT_NUT = words("noix de muscade|noix de coco|noix de beurre|nutmeg|coconut|butternut|doughnut")
    private val NOT_GLUTEN = words(
        "farine de riz|farine de mais|farine de sarrasin|farine de chataigne|farine de pois chiche|" +
            "farine de coco|farine d'amande|rice flour|corn flour"
    )

    private class Rule(val list: List<String>, val except: List<String>) {
        val patterns = list.map { Regex("(^|[^\\p{L}])${Regex.escape(it)}[sx]?(?=[^\\p{L}]|$)") }
    }

    private val CONTRADICTED_BY = mapOf(
        DietFlag.PORK_FREE to Rule(PORK, emptyList()),
        DietFlag.VEGETARIAN to Rule(MEAT_FISH, emptyList()),
        DietFlag.VEGAN to Rule(ANIMAL, NOT_DAIRY),
        DietFlag.LACTOSE_FREE to Rule(LACTOSE, NOT_DAIRY),
        DietFlag.GLUTEN_FREE to Rule(GLUTEN, NOT_GLUTEN),
        DietFlag.NUT_FREE to Rule(NUTS, NOT_NUT)
    )

    /** Un des [ingredients] (texte libre) contredit [flag]. */
    fun contradicts(flag: DietFlag, ingredients: List<String>): Boolean {
        val rule = CONTRADICTED_BY.getValue(flag)
        return ingredients.any { ingredient ->
            var text = " ${TextNormalization.lowerNoAccents(ingredient)} "
            for (e in rule.except) text = text.replace(e, " ")
            rule.patterns.any { it.containsMatchIn(text) }
        }
    }

    /** Régimes de [flags] qu'aucun ingrédient ne contredit. */
    fun safeFlags(flags: Set<DietFlag>, ingredients: List<String>): Set<DietFlag> =
        flags.filterTo(mutableSetOf()) { !contradicts(it, ingredients) }

    /** Régimes du foyer que la recette ne respecte pas (vide : elle convient). */
    fun conflicts(recipe: Recipe, household: Set<DietFlag>): Set<DietFlag> {
        if (household.isEmpty()) return emptySet()
        val ingredients = recipe.ingredients.map { it.name }
        return household.filterTo(mutableSetOf()) { contradicts(it, ingredients) }
    }
}
