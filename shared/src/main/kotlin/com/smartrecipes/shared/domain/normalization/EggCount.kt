package com.smartrecipes.shared.domain.normalization

import com.smartrecipes.shared.domain.model.Dimension
import com.smartrecipes.shared.domain.model.Ingredient

/**
 * Œufs pesés (« 200 g d'œufs », « 60 g de jaunes d'œufs ») : nombre d'œufs correspondant, affiché
 * avant le poids (« 4 (200 g) »), parce que personne ne pèse des œufs entiers en cuisine.
 *
 * Signalé le 2026-12-19 (« les œufs s'affichent en grammes, incohérent ») : les recettes de pâtisserie
 * importées donnent souvent les œufs au poids ; la quantité enregistrée ne change pas, seul l'affichage
 * ajoute le nombre. Poids moyens d'un œuf moyen (calibre M) : entier 50 g, jaune 20 g, blanc 30 g ;
 * œuf de caille 10 g. Les œufs de poisson (lump, saumon, truite…) ne sont pas concernés.
 */
object EggCount {

    private const val WHOLE_G = 50.0
    private const val YOLK_G = 20.0
    private const val WHITE_G = 30.0
    private const val QUAIL_G = 10.0

    private val NOT_HEN = setOf(
        "lump", "saumon", "truite", "poisson", "caviar", "cabillaud", "hareng", "oursin", "salmon", "trout", "fish",
        "roe", "chocolat", "chocolate", "paque", "easter"
    )

    /** Poids d'une pièce (g) si [name] désigne des œufs, jaunes ou blancs d'œufs ; sinon null. */
    fun gramsPerPiece(name: String): Double? {
        val words = StepIngredients.words(name)
        val egg = "oeuf" in words || "egg" in words
        val yolkOrWhite = words.any { it in YOLKS || it in WHITES }
        if (!egg && !yolkOrWhite) return null
        // « jaunes » ou « blancs » seuls ne parlent d'œufs qu'avec le mot œuf (sauf « yolk »).
        if (!egg && words.none { it == "yolk" }) return null
        if (words.any { it in NOT_HEN }) return null
        return when {
            "caille" in words || "quail" in words -> QUAIL_G
            words.any { it in YOLKS } -> YOLK_G
            words.any { it in WHITES } -> WHITE_G
            else -> WHOLE_G
        }
    }

    /** Nombre d'œufs (non arrondi, avant mise à l'échelle) d'un ingrédient pesé ; null sinon. */
    fun pieces(ingredient: Ingredient): Double? {
        val quantity = ingredient.quantity ?: return null
        val unit = ingredient.unit ?: return null
        if (unit.dimension != Dimension.MASS || quantity <= 0.0) return null
        val perPiece = gramsPerPiece(ingredient.name) ?: return null
        return quantity * unit.baseFactor / perPiece
    }

    private val YOLKS = setOf("jaune", "yolk")
    private val WHITES = setOf("blanc", "white")
}
