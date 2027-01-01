package com.smartrecipes.mobile.planning

import com.smartrecipes.mobile.fridge.PantryPrefs
import com.smartrecipes.mobile.household.SharedRecipeCache
import com.smartrecipes.shared.domain.usecase.library.ObserveLibrary
import com.smartrecipes.shared.domain.usecase.shopping.EnsureShoppingList
import com.smartrecipes.shared.domain.usecase.shopping.SyncPlanShopping
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * La liste de courses suit le planning ([SyncPlanShopping]), que le repas soit ajouté depuis l'écran
 * Planning ou depuis la fiche d'une recette. Hors des écrans : quitter la fiche juste après un ajout
 * n'annule pas la mise à jour.
 */
@Singleton
class PlanShoppingUpdater @Inject constructor(
    private val store: WeekPlanStore,
    private val observeLibrary: ObserveLibrary,
    private val ensureShoppingList: EnsureShoppingList,
    private val syncPlanShopping: SyncPlanShopping,
    private val pantry: PantryPrefs,
    private val sharedRecipes: SharedRecipeCache
) {
    // Fil principal, comme les écrans : les changements du planning ne se croisent pas.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val syncing = Mutex()
    private val pending = ConcurrentHashMap<LocalDate, Job>()

    private val _updated = MutableSharedFlow<LocalDate>(extraBufferCapacity = 8)

    /** Semaines (lundi) dont la liste vient d'être mise à jour après un changement du planning. */
    val updated: SharedFlow<LocalDate> = _updated.asSharedFlow()

    /** Le planning a changé ce [day] : liste mise à jour peu après le dernier changement (+/- répétés). */
    fun changed(day: LocalDate) {
        val week = WeekPlan.mondayOf(day)
        if (!store.plan.value.followsShopping(week)) return
        pending.remove(week)?.cancel()
        pending[week] = scope.launch {
            delay(SYNC_DELAY_MS)
            // Recette d'un membre de la famille illisible (réseau) : ne pas retirer ses ingrédients de la liste.
            if (loadShared(week) && apply(week)) _updated.emit(week)
        }
    }

    /** Met la liste à jour tout de suite (« Créer la liste de courses ») ; faux si aucune liste n'est possible. */
    suspend fun sync(week: LocalDate): Boolean {
        pending.remove(week)?.cancel()
        loadShared(week)
        return apply(week)
    }

    /** Recettes de la semaine absentes de ma bibliothèque ; faux si l'une n'a pas pu être demandée. */
    private suspend fun loadShared(week: LocalDate): Boolean {
        val mine = observeLibrary().first().mapTo(HashSet()) { it.id.toString() }
        val missing = store.current().mealsOfWeek(week).map { it.recipeId }.filter { it !in mine }.toSet()
        return missing.isEmpty() || sharedRecipes.ensure(missing)
    }

    /**
     * Applique à la liste la différence avec ce que le planning de [week] y avait mis. Jamais coupé au
     * milieu : la liste et ce que le planning y a mis doivent être enregistrés ensemble.
     */
    private suspend fun apply(week: LocalDate): Boolean = withContext(NonCancellable) {
        syncing.withLock { applyLocked(week) }
    }

    private suspend fun applyLocked(week: LocalDate): Boolean {
        val list = ensureShoppingList() ?: return false
        val plan = store.plan.value
        val selections = plan.selections(week, observeLibrary().first() + sharedRecipes.recipes.value.values)
        val contribution = syncPlanShopping(
            list,
            plan.contribution(week, list.id),
            selections,
            pantry.skipped(selections)
        )
        store.update { it.withShopping(week, list.id, contribution) }
        return true
    }

    private companion object {
        const val SYNC_DELAY_MS = 800L
    }
}
