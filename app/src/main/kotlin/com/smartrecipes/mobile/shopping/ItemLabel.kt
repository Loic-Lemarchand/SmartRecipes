package com.smartrecipes.mobile.shopping

import com.smartrecipes.shared.domain.model.ShoppingItem
import com.smartrecipes.shared.domain.model.UnitSystem
import com.smartrecipes.shared.domain.normalization.QuantityFormatter
import com.smartrecipes.shared.domain.normalization.QuantityParser

/** Nom et quantité affichés d'un article de la liste de courses. */
internal data class ItemLabel(val name: String, val quantity: String)

/**
 * Quantité mise en évidence comme pour les autres articles (demande du 2026-12-14) : la quantité
 * enregistrée, sinon celle encore lisible dans le nom d'un article saisi à la main, en tête
 * (« 2 pots de yaourt » → « 2 pots » + « yaourt ») ou en fin (« lait 2 L », « œufs x6 »).
 * L'article enregistré n'est pas modifié : seul l'affichage change.
 */
internal fun itemLabel(item: ShoppingItem): ItemLabel {
    val stored = QuantityFormatter.format(item.quantity, item.unit, UnitSystem.METRIC)
    if (stored.isNotEmpty()) return ItemLabel(item.name, stored)
    return quantityInName(item.name) ?: ItemLabel(item.name, "")
}

private fun quantityInName(name: String): ItemLabel? {
    leading(name)?.let { return it }
    val trailing = TRAILING_QUANTITY.find(name.trim()) ?: return null
    // « Pack de 6 » : le nombre complète le nom, ce n'est pas une quantité à part.
    if (DANGLING_LIAISON.containsMatchIn(trailing.groupValues[1])) return null
    val reordered = "${trailing.groupValues[2]} ${trailing.groupValues[1]}"
    return leading(reordered)
}

private fun leading(text: String): ItemLabel? {
    val parsed = QuantityParser.parse(text)
    val quantity = parsed.quantity ?: return null
    val rest = parsed.name.trim()
    if (rest.isEmpty()) return null
    val shown = QuantityFormatter.format(quantity, parsed.unit, UnitSystem.METRIC, customUnit = parsed.customUnit)
    return if (shown.isEmpty()) null else ItemLabel(rest, shown)
}

/** « lait 2 L », « farine 500g », « œufs x6 » : nom, puis nombre (et unité courte) en fin de saisie. */
private val TRAILING_QUANTITY = Regex("^(.*\\p{L}.*?)\\s+[x×]?\\s*(\\d+(?:[.,]\\d+)?\\s*\\p{L}{0,3}\\.?)$")

private val DANGLING_LIAISON = Regex("(?i)(?:\\s(?:de|of)|d['’])$")
