package com.smartrecipes.shared.domain.normalization

import com.smartrecipes.shared.domain.model.UnitCode

/**
 * Catalogue d'unités fr + en (design §10.4). La résolution est insensible à la casse et aux
 * accents, et accepte singulier/pluriel. Les synonymes multi-mots (« c. à c. ») sont pris en
 * charge en comparant une forme normalisée sans ponctuation.
 */
object UnitCatalog {

    private val PUNCTUATION = Regex("[.,;:()\\[\\]{}'\"/\\\\]")
    private val WHITESPACE = Regex("\\s+")

    private val synonyms: Map<String, UnitCode> = buildMap {
        // MASS
        putAll(UnitCode.G, "g", "gr", "gramme", "grammes", "gram", "grams")
        putAll(UnitCode.KG, "kg", "kilo", "kilos", "kilogramme", "kilogrammes", "kilogram", "kilograms")
        putAll(UnitCode.MG, "mg", "milligramme", "milligrammes", "milligram", "milligrams")
        putAll(UnitCode.OZ, "oz", "once", "onces", "ounce", "ounces")
        putAll(UnitCode.LB, "lb", "lbs", "livre", "livres", "pound", "pounds")

        // VOLUME
        putAll(UnitCode.ML, "ml", "millilitre", "millilitres", "milliliter", "milliliters")
        putAll(UnitCode.CL, "cl", "centilitre", "centilitres")
        putAll(UnitCode.DL, "dl", "decilitre", "decilitres", "deciliter", "deciliters")
        putAll(UnitCode.L, "l", "litre", "litres", "liter", "liters")
        putAll(
            UnitCode.TSP,
            "c a c", "cc", "cuillere a cafe", "cuilleres a cafe", "cuillere cafe",
            "tsp", "teaspoon", "teaspoons", "cuillere a the", "cuilleres a the",
            "c a cafe", "cuil a cafe", "cuil a c", "cuill a cafe", "cuill a c", "c cafe", "cac"
        )
        putAll(
            UnitCode.TBSP,
            "c a s", "cs", "cuillere a soupe", "cuilleres a soupe", "cuillere soupe",
            "tbsp", "tablespoon", "tablespoons", "cuillere a table", "cuilleres a table",
            "c a soupe", "cuil a soupe", "cuil a s", "cuill a soupe", "cuill a s", "c soupe", "cas"
        )
        putAll(UnitCode.CUP, "tasse", "tasses", "cup", "cups")
        putAll(UnitCode.FL_OZ, "fl oz", "floz", "fluid ounce", "fluid ounces", "once liquide", "onces liquides")

        // COUNT
        putAll(UnitCode.PIECE, "piece", "pieces", "unite", "unites", "unit", "units")
        putAll(UnitCode.CLOVE, "gousse", "gousses", "clove", "cloves")
        putAll(UnitCode.SLICE, "tranche", "tranches", "slice", "slices")
        putAll(UnitCode.PACKET, "sachet", "sachets", "packet", "packets", "sachet de")
        putAll(UnitCode.BUNCH, "botte", "bottes", "bunch", "bunches")
        putAll(UnitCode.CAN, "boite", "boites", "can", "cans")
        putAll(UnitCode.PINCH, "pincee", "pincees", "pinch", "pinches")
    }

    /**
     * Unités de cuisine hors catalogue, gardées telles quelles avec la quantité (« 3 pots de
     * farine », « 1 poignée de roquette ») : contenants et portions sans conversion possible.
     */
    private val customUnits: Set<String> = setOf(
        "pot", "pots", "verre", "verres", "bol", "bols", "tasse a cafe", "poignee", "poignees",
        "filet", "filets", "brin", "brins", "morceau", "morceaux", "feuille", "feuilles",
        "barquette", "barquettes", "paquet", "paquets", "cube", "cubes", "noisette", "noisettes",
        "baton", "batons", "tablette", "tablettes", "rouleau", "rouleaux", "carre", "carres",
        "boule", "boules", "branche", "branches", "tige", "tiges", "louche", "louches",
        "cuillere", "cuilleres", "quartier", "quartiers", "rondelle", "rondelles", "bocal", "bocaux",
        "brique", "briques", "gobelet", "gobelets", "mug", "mugs", "glass", "glasses",
        "handful", "handfuls", "sprig", "sprigs", "stick", "sticks", "jar", "jars", "bowl", "bowls",
        "bouquet", "bouquets"
    ).map(::normalizeKey).toSet()

    /** Vrai si [raw] est une unité libre connue (« pots », « poignée »). */
    fun isCustomUnit(raw: String?): Boolean = !raw.isNullOrBlank() && normalizeKey(raw) in customUnits

    /** Résout une unité textuelle en [UnitCode] canonique, ou `null` si inconnue. */
    fun resolve(raw: String?): UnitCode? {
        if (raw.isNullOrBlank()) return null
        return synonyms[normalizeKey(raw)]
    }

    /** Normalise une clé d'unité : minuscules, sans accents, ponctuation retirée, espaces réduits. */
    internal fun normalizeKey(raw: String): String = TextNormalization.lowerNoAccents(raw)
        .replace(PUNCTUATION, " ")
        .replace(WHITESPACE, " ")
        .trim()

    private fun MutableMap<String, UnitCode>.putAll(code: UnitCode, vararg keys: String) {
        for (key in keys) put(normalizeKey(key), code)
    }
}
