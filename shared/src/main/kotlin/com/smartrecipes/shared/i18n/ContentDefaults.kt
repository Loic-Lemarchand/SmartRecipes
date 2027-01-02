package com.smartrecipes.shared.i18n

/**
 * Textes ENREGISTRÉS dans les données (titre par défaut, nom de la première liste de courses,
 * source d'une copie de la communauté, nom d'un fichier exporté…), écrits dans la langue du
 * contenu au moment de leur création. Code métier sans `Context` : table par langue ici, plutôt
 * que des ressources Android. Ajouter une langue : une entrée dans [TEXTS] (sinon anglais).
 */
object ContentDefaults {

    data class Texts(
        val untitled: String,
        val shoppingList: String,
        val recipe: String,
        val recipes: String,
        val smartRecipesFile: (count: Int) -> String,
        val fromAuthor: (pseudo: String) -> String,
        val fromCommunity: String,
        val inventedBySmartRecipes: String
    )

    private val ENGLISH = Texts(
        untitled = "Untitled",
        shoppingList = "My list",
        recipe = "Recipe",
        recipes = "Recipes",
        smartRecipesFile = { "Faitout recipes ($it)" },
        fromAuthor = { "From @$it" },
        fromCommunity = "From the community",
        inventedBySmartRecipes = "Invented by Faitout"
    )

    private val TEXTS: Map<String, Texts> = mapOf(
        "en" to ENGLISH,
        "fr" to Texts(
            untitled = "Sans titre",
            shoppingList = "Ma liste",
            recipe = "Recette",
            recipes = "Recettes",
            smartRecipesFile = { "Recettes Faitout ($it)" },
            fromAuthor = { "D’après @$it" },
            fromCommunity = "D’après la communauté",
            inventedBySmartRecipes = "Inventée par Faitout"
        )
    )

    /** Langue du contenu ; remplaçable dans les tests. */
    @Volatile
    var language: () -> String = AppLocale::contentLanguage

    val current: Texts get() = TEXTS[language()] ?: ENGLISH

    /** Toutes les langues : pour reconnaître un texte par défaut quelle que soit sa langue. */
    val all: Collection<Texts> get() = TEXTS.values
}
