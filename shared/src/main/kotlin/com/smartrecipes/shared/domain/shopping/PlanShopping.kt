package com.smartrecipes.shared.domain.shopping

import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.model.ShoppingItem
import com.smartrecipes.shared.domain.model.ShoppingItemId
import com.smartrecipes.shared.domain.model.ShoppingList
import com.smartrecipes.shared.domain.normalization.IngredientNameNormalizer
import java.time.Instant
import java.util.UUID
import kotlin.math.abs

/**
 * Ce que le planning d'une semaine a mis dans la liste de courses, article par article : clé
 * « nom normalisé|dimension » → quantité en unités de base (g, ml, pièces), null pour un article
 * sans quantité (« sel »). [recipeIds] : recettes prévues à ce moment-là.
 */
data class PlanContribution(
    val amounts: Map<String, Double?> = emptyMap(),
    val recipeIds: Set<RecipeId> = emptySet()
)

/** Modifications à appliquer à la liste. */
data class PlanShoppingChanges(val save: List<ShoppingItem>, val delete: List<ShoppingItemId>) {
    val isEmpty: Boolean get() = save.isEmpty() && delete.isEmpty()
}

/**
 * « La liste suit le planning » (2026-12-07) : quand les repas ou les portions d'une semaine
 * changent, seule la différence avec ce que le planning avait déjà ajouté est appliquée. Les
 * articles cochés (achetés) et ceux saisis à la main ne sont jamais modifiés : s'il en faut plus,
 * une ligne pour le complément est ajoutée ; s'il en faut moins, rien ne change. Pur et testable.
 */
object PlanShopping {

    private const val EPSILON = 1e-6

    fun key(normalizedName: String, dimKey: String): String = "$normalizedName|$dimKey"

    /** Contribution du planning d'après les articles fusionnés de ses repas. */
    fun contribution(merged: List<MergedItem>): PlanContribution = PlanContribution(
        amounts = merged.associate { key(it.normalizedName, it.dimKey) to it.baseQuantity() },
        recipeIds = merged.flatMap { it.sourceRecipeIds }.toSet()
    )

    /**
     * Passe de [stored] (ce que le planning avait ajouté) à [target] (les repas actuels, déjà
     * fusionnés par [ShoppingListMerger.merge] sans la liste existante) sur la liste [existing].
     */
    fun changes(
        list: ShoppingList,
        existing: List<ShoppingItem>,
        stored: PlanContribution,
        target: List<MergedItem>,
        now: Instant,
        newId: () -> ShoppingItemId = UUID::randomUUID
    ): PlanShoppingChanges {
        // Clés enregistrées avant la correction des mots invariables (2026-12-08) : remises à jour.
        val previous = stored.copy(
            amounts = stored.amounts.mapKeys { (k, _) ->
                IngredientNameNormalizer.repair(k.substringBefore('|')) + "|" + k.substringAfter('|')
            }
        )
        val targetByKey = target.associateBy { key(it.normalizedName, it.dimKey) }
        val save = mutableListOf<ShoppingItem>()
        val delete = mutableListOf<ShoppingItemId>()
        for (k in (previous.amounts.keys + targetByKey.keys).distinct()) {
            val wanted = targetByKey[k]
            val line = existing.firstOrNull { !it.isManual && !it.isChecked && key(it) == k }
            if (k.endsWith("|NONE")) {
                val wasThere = k in previous.amounts
                // Article sans quantité : ajouté s'il apparaît (et n'est pas déjà à acheter), retiré
                // s'il disparaît et ne vient que des recettes du planning.
                when {
                    wanted != null && !wasThere && line == null -> save += newLine(list, wanted, null, now, newId)
                    wanted == null && wasThere && line != null &&
                        line.sourceRecipeIds.all { it in previous.recipeIds } -> delete += line.id
                }
                continue
            }
            val delta = (wanted?.baseQuantity() ?: 0.0) - (previous.amounts[k] ?: 0.0)
            if (abs(delta) < EPSILON) continue
            val lineBase = line?.baseQuantity()
            when {
                line != null && lineBase != null && lineBase + delta <= EPSILON -> delete += line.id
                line != null && lineBase != null -> {
                    val (quantity, unit) = ShoppingListMerger.display(
                        k.substringAfter('|'),
                        lineBase + delta,
                        line.unit
                    )
                    save += line.copy(
                        quantity = quantity,
                        unit = unit,
                        sourceRecipeIds = (line.sourceRecipeIds + wanted?.sourceRecipeIds.orEmpty()).distinct(),
                        updatedAt = now
                    )
                }
                // Rien à retirer (déjà acheté ou supprimé à la main) ; un complément sinon.
                delta > 0 && wanted != null -> save += newLine(list, wanted, delta, now, newId)
            }
        }
        return PlanShoppingChanges(save, delete)
    }

    private fun newLine(
        list: ShoppingList,
        item: MergedItem,
        base: Double?,
        now: Instant,
        newId: () -> ShoppingItemId
    ): ShoppingItem {
        val (quantity, unit) = base?.let { ShoppingListMerger.display(item.dimKey, it, item.unit) } ?: (null to null)
        return ShoppingItem(
            id = newId(),
            listId = list.id,
            ownerId = list.ownerId,
            name = item.name,
            normalizedName = item.normalizedName,
            quantity = quantity,
            unit = unit,
            aisle = item.aisle,
            isChecked = false,
            isManual = false,
            inPantry = false,
            note = item.note,
            sourceRecipeIds = item.sourceRecipeIds,
            createdAt = now,
            updatedAt = now
        )
    }

    private fun key(item: ShoppingItem) =
        key(item.normalizedName, ShoppingListMerger.dimensionKey(item.unit, item.quantity))

    private fun MergedItem.baseQuantity(): Double? = quantity?.let { it * (unit?.baseFactor ?: 1.0) }

    private fun ShoppingItem.baseQuantity(): Double? = quantity?.let { it * (unit?.baseFactor ?: 1.0) }
}
