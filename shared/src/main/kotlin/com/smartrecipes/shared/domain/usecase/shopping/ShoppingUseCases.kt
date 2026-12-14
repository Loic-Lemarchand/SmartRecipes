package com.smartrecipes.shared.domain.usecase.shopping

import com.smartrecipes.shared.domain.model.ShoppingItem
import com.smartrecipes.shared.domain.model.ShoppingItemId
import com.smartrecipes.shared.domain.model.ShoppingList
import com.smartrecipes.shared.domain.model.ShoppingListId
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.model.UnitSystem
import com.smartrecipes.shared.domain.normalization.IngredientNameNormalizer
import com.smartrecipes.shared.domain.normalization.QuantityFormatter
import com.smartrecipes.shared.domain.normalization.QuantityParser
import com.smartrecipes.shared.domain.repository.ShoppingRepository
import com.smartrecipes.shared.domain.shopping.AisleClassifier
import com.smartrecipes.shared.domain.shopping.ExistingItem
import com.smartrecipes.shared.domain.shopping.MergedItem
import com.smartrecipes.shared.domain.shopping.PlanContribution
import com.smartrecipes.shared.domain.shopping.PlanShopping
import com.smartrecipes.shared.domain.shopping.RecipeSelection
import com.smartrecipes.shared.domain.shopping.ShoppingListMerger
import com.smartrecipes.shared.domain.shopping.ShoppingListTidier
import com.smartrecipes.shared.domain.shopping.TidyGroup
import com.smartrecipes.shared.logging.AppLogger
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/** Observe les listes de courses (design §11.6). */
class ObserveShoppingLists(private val repository: ShoppingRepository) {
    operator fun invoke(): Flow<List<ShoppingList>> = repository.observeLists()
}

/** Observe les articles d'une liste (design §11.6). */
class ObserveShoppingItems(private val repository: ShoppingRepository) {
    operator fun invoke(listId: ShoppingListId): Flow<List<ShoppingItem>> = repository.observeItems(listId)
}

/**
 * Renvoie LA liste de courses (la plus ancienne), ou crée « Ma liste » s'il n'y en a aucune (design
 * §11.6).
 *
 * Listes en double (2026-12-07, « on ne peut plus envoyer les ingrédients vers la liste ») : au
 * premier lancement, ou après un effacement local, une liste était créée avant que le sync ne ramène
 * l'ancienne ; l'écran Courses montrait la nouvelle, la fiche recette remplissait l'ancienne. Les
 * articles des autres listes sont donc recopiés dans la plus ancienne, puis ces listes supprimées.
 *
 * Copies sous de NOUVEAUX identifiants, originaux supprimés : côté serveur, supprimer une liste
 * supprime ses articles (cascade) ; si la suppression arrivait avant le déplacement (file fusionnée
 * avec la création d'une liste pas encore envoyée), un article simplement déplacé resterait supprimé.
 * Un échec de fusion n'empêche jamais de renvoyer la liste (revue du 2026-12-07 : plantage).
 *
 * Famille (S28) : la liste de la famille passe devant ; une liste perso (celle d'avant d'avoir rejoint)
 * y est recopiée sous le nom de son auteur, qui peut écrire dans la liste commune.
 */
class EnsureShoppingList(private val repository: ShoppingRepository) {
    suspend operator fun invoke(): ShoppingList? {
        val lists = repository.observeLists().first()
        // S28 : en famille, LA liste est celle de la famille ; on ne la fusionne ni ne la supprime jamais.
        val main = lists.firstOrNull { it.householdId != null } ?: lists.firstOrNull()
            ?: return repository.createList(DEFAULT_NAME)
        lists.filter { it.id != main.id && it.householdId == null }.forEach { extra ->
            try {
                val items = repository.observeItems(extra.id).first()
                repository.saveItems(items.map { it.copy(id = UUID.randomUUID(), listId = main.id) })
                repository.deleteItems(items.map { it.id })
                repository.deleteList(extra.id)
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                AppLogger.warn("shopping_list_merge_failed type=${e::class.simpleName}")
            }
        }
        return main
    }

    companion object {
        val DEFAULT_NAME: String get() = com.smartrecipes.shared.i18n.ContentDefaults.current.shoppingList
    }
}

/** Génère (ou complète) une liste de courses à partir de recettes sélectionnées (design §11.6). */
class GenerateShoppingList(private val merger: ShoppingListMerger) {
    operator fun invoke(selections: List<RecipeSelection>, pantryStaples: Set<String>): List<MergedItem> =
        merger.merge(selections = selections, pantryStaples = pantryStaples)
}

/**
 * Ajoute des recettes à une liste existante (design §11.6, étape 6) : les quantités d'un article
 * non coché et non manuel de même nom et même dimension sont cumulées sur la même ligne ; sinon
 * une nouvelle ligne est créée (y compris le complément d'un article déjà coché).
 */
class AddRecipesToShoppingList(
    private val repository: ShoppingRepository,
    private val merger: ShoppingListMerger
) {
    suspend operator fun invoke(
        list: ShoppingList,
        selections: List<RecipeSelection>,
        pantryStaples: Set<String> = emptySet(),
        now: Instant = Instant.now()
    ): Int {
        if (selections.isEmpty()) return 0
        val existing = repository.observeItems(list.id).first()
        val merged = merger.merge(selections, existing.map(::toExistingItem), pantryStaples)
        val items = plan(list, existing, merged, now)
        repository.saveItems(items)
        return items.size
    }

    companion object {
        /** Associe chaque article calculé à la ligne existante qu'il complète, ou à une nouvelle ligne. */
        fun plan(
            list: ShoppingList,
            existing: List<ShoppingItem>,
            merged: List<MergedItem>,
            now: Instant,
            newId: () -> ShoppingItemId = UUID::randomUUID
        ): List<ShoppingItem> = merged.map { item ->
            val target = existing.firstOrNull {
                !it.isManual && !it.isChecked && it.normalizedName == item.normalizedName &&
                    ShoppingListMerger.dimensionKey(it.unit, it.quantity) == item.dimKey
            }
            target?.copy(
                quantity = item.quantity ?: target.quantity,
                unit = item.unit ?: target.unit,
                sourceRecipeIds = (target.sourceRecipeIds + item.sourceRecipeIds).distinct(),
                updatedAt = now
            ) ?: ShoppingItem(
                id = newId(),
                listId = list.id,
                ownerId = list.ownerId,
                name = item.name,
                normalizedName = item.normalizedName,
                quantity = item.quantity,
                unit = item.unit,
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

        private fun toExistingItem(item: ShoppingItem) = ExistingItem(
            name = item.name,
            normalizedName = item.normalizedName,
            dimKey = ShoppingListMerger.dimensionKey(item.unit, item.quantity),
            quantityBase = item.quantity?.let { q -> item.unit?.let { q * it.baseFactor } },
            unit = item.unit,
            aisle = item.aisle,
            isChecked = item.isChecked,
            isManual = item.isManual
        )
    }
}

/** Ajoute un article saisi à la main (jamais fusionné), classé dans son rayon (design §11.6). */
class AddManualShoppingItem(
    private val repository: ShoppingRepository,
    private val aisleClassifier: AisleClassifier
) {
    suspend operator fun invoke(list: ShoppingList, name: String, now: Instant = Instant.now()): ShoppingItem? {
        val entry = ManualEntry.parse(name) ?: return null
        val item = ShoppingItem(
            id = UUID.randomUUID(),
            listId = list.id,
            ownerId = list.ownerId,
            name = entry.name,
            normalizedName = entry.normalizedName,
            quantity = entry.quantity,
            unit = entry.unit,
            aisle = aisleClassifier.classify(entry.normalizedName),
            isChecked = false,
            isManual = true,
            inPantry = false,
            note = null,
            sourceRecipeIds = emptyList(),
            createdAt = now,
            updatedAt = now
        )
        repository.saveItems(listOf(item))
        return item
    }

    companion object {
        const val MAX_NAME = 120
    }
}

/** Saisie à la main d'un article (« 2 citrons », « 500 g de farine ») : nom, quantité, unité. */
data class ManualEntry(
    val name: String,
    val normalizedName: String,
    val quantity: Double?,
    val unit: UnitCode?
) {
    companion object {
        /**
         * Quantité et unité séparées du nom, comme pour les ingrédients d'une recette (regroupement
         * et affichage). Une unité hors catalogue (« 2 pots de yaourt ») garde la saisie telle
         * quelle. Null si la saisie est vide.
         */
        fun parse(text: String): ManualEntry? {
            val clean = text.trim().take(AddManualShoppingItem.MAX_NAME)
            if (clean.isEmpty()) return null
            val parsed = QuantityParser.parse(clean)
            val split = parsed.quantity != null && parsed.customUnit == null && parsed.name.isNotBlank()
            val label = if (split) parsed.name.trim() else clean
            return ManualEntry(
                name = label,
                normalizedName = IngredientNameNormalizer.normalize(label),
                quantity = if (split) parsed.quantity else null,
                unit = if (split) parsed.unit else null
            )
        }
    }
}

/**
 * Modifier un article de la liste (appui long, demandé le 2026-12-04) : une seule saisie relue
 * comme un ajout à la main. Le rayon est recalculé si le nom change. L'article devient « manuel » :
 * la correction de l'utilisateur n'est plus fusionnée ni rangée par l'IA. Null si la saisie est vide.
 */
class EditShoppingItem(
    private val repository: ShoppingRepository,
    private val aisleClassifier: AisleClassifier
) {
    suspend operator fun invoke(item: ShoppingItem, text: String, now: Instant = Instant.now()): ShoppingItem? {
        val entry = ManualEntry.parse(text) ?: return null
        val renamed = entry.normalizedName != item.normalizedName
        val updated = item.copy(
            name = entry.name,
            normalizedName = entry.normalizedName,
            quantity = entry.quantity,
            unit = entry.unit,
            aisle = if (renamed) aisleClassifier.classify(entry.normalizedName) else item.aisle,
            isManual = true,
            updatedAt = now
        )
        if (updated.copy(updatedAt = item.updatedAt) != item) repository.saveItems(listOf(updated))
        return updated
    }

    companion object {
        /** Texte proposé dans le champ : « 200 g farine », « 3 citrons », « sel ». */
        fun editText(item: ShoppingItem): String =
            listOf(QuantityFormatter.format(item.quantity, item.unit, UnitSystem.METRIC), item.name)
                .filter { it.isNotBlank() }
                .joinToString(" ")
    }
}

/**
 * Applique à la liste les changements du planning d'une semaine ([PlanShopping]) et renvoie la
 * nouvelle contribution du planning, à garder pour la prochaine fois.
 */
class SyncPlanShopping(
    private val repository: ShoppingRepository,
    private val merger: ShoppingListMerger
) {
    suspend operator fun invoke(
        list: ShoppingList,
        previous: PlanContribution,
        selections: List<RecipeSelection>,
        pantryStaples: Set<String> = emptySet(),
        now: Instant = Instant.now()
    ): PlanContribution {
        val target = merger.merge(selections, pantryStaples = pantryStaples)
        val existing = repository.observeItems(list.id).first()
        val changes = PlanShopping.changes(list, existing, previous, target, now)
        if (changes.save.isNotEmpty()) repository.saveItems(changes.save)
        if (changes.delete.isNotEmpty()) repository.deleteItems(changes.delete)
        return PlanShopping.contribution(target)
    }
}

/** Bilan d'un rangement : articles fusionnés dans un autre, articles modifiés (nom, quantité…). */
data class TidyResult(val merged: Int, val updated: Int)

/**
 * Range la liste par l'IA (design §11.6) : seuls les articles à acheter issus de recettes sont
 * concernés (les cochés et les articles saisis à la main restent tels quels). Dans chaque groupe,
 * le premier article est conservé et mis à jour, les autres sont supprimés. Null si l'IA est
 * indisponible : la liste n'est pas modifiée.
 */
class TidyShoppingList(
    private val repository: ShoppingRepository,
    private val tidier: ShoppingListTidier
) {
    suspend operator fun invoke(list: ShoppingList, now: Instant = Instant.now()): TidyResult? {
        val items = repository.observeItems(list.id).first().filter { !it.isChecked && !it.isManual }
        if (items.size < 2) return TidyResult(merged = 0, updated = 0)
        val groups = tidier.tidy(items) ?: return null
        val (toSave, toDelete) = apply(items, groups, now)
        repository.saveItems(toSave)
        repository.deleteItems(toDelete)
        return TidyResult(merged = toDelete.size, updated = toSave.size)
    }

    companion object {
        /** Articles à réécrire et articles à supprimer pour appliquer les groupes. */
        fun apply(
            items: List<ShoppingItem>,
            groups: List<TidyGroup>,
            now: Instant
        ): Pair<List<ShoppingItem>, List<ShoppingItemId>> {
            val byId = items.associateBy { it.id }
            val toSave = mutableListOf<ShoppingItem>()
            val toDelete = mutableListOf<ShoppingItemId>()
            for (group in groups) {
                val members = group.ids.mapNotNull(byId::get)
                val keep = members.firstOrNull() ?: continue
                val updated = keep.copy(
                    name = group.name,
                    normalizedName = IngredientNameNormalizer.normalize(group.name),
                    quantity = group.quantity,
                    unit = group.unit,
                    aisle = group.aisle,
                    note = group.note,
                    sourceRecipeIds = members.flatMap { it.sourceRecipeIds }.distinct()
                )
                if (updated != keep) toSave += updated.copy(updatedAt = now)
                toDelete += members.drop(1).map { it.id }
            }
            return toSave to toDelete
        }
    }
}

/** Coche/décoche un article (PATCH is_checked), design §11.6. */
class ToggleShoppingItemChecked(private val repository: ShoppingRepository) {
    suspend operator fun invoke(itemId: ShoppingItemId, checked: Boolean) = repository.setChecked(itemId, checked)
}

/** Supprime des articles (un article, ou tous les articles cochés). */
class DeleteShoppingItems(private val repository: ShoppingRepository) {
    suspend operator fun invoke(ids: List<ShoppingItemId>) = repository.deleteItems(ids)
}

/** Identifiant inutilisé ici mais réservé pour les écritures ciblées de liste. */
typealias TargetListId = ShoppingListId
