package com.smartrecipes.mobile.planning

import android.content.Context
import com.smartrecipes.shared.data.local.dao.HouseholdDao
import com.smartrecipes.shared.data.local.dao.MealPlanDao
import com.smartrecipes.shared.data.local.dao.RecipeDao
import com.smartrecipes.shared.data.local.entity.MealPlanEntryEntity
import com.smartrecipes.shared.data.local.entity.MealPlanWeekEntity
import com.smartrecipes.shared.data.local.entity.WriteOp
import com.smartrecipes.shared.data.mapping.TimeMapping
import com.smartrecipes.shared.data.sync.LocalWriter
import com.smartrecipes.shared.data.sync.SyncTable
import com.smartrecipes.shared.logging.AppLogger
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.status.SessionStatus
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * Planning des repas (S28) : gardé dans Room et synchronisé avec le compte ; commun à la famille quand
 * on en a une (les repas prévus par les autres membres arrivent par le sync). Même interface qu'avant
 * pour les écrans : [plan] et [update]. L'ancien planning du téléphone (préférences) est importé une
 * fois, au premier utilisateur connecté.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class WeekPlanStore @Inject constructor(
    @ApplicationContext context: Context,
    private val dao: MealPlanDao,
    private val households: HouseholdDao,
    private val recipes: RecipeDao,
    private val writer: LocalWriter,
    auth: Auth
) {
    /** À qui appartient le planning affiché : l'utilisateur, et sa famille s'il en a une. */
    private data class Owner(val userId: String, val familyId: String?)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs = context.getSharedPreferences("planning", Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val writes = Mutex()
    private val loaded = CompletableDeferred<Unit>()

    private val _plan = MutableStateFlow(WeekPlan())
    val plan: StateFlow<WeekPlan> = _plan.asStateFlow()

    @Volatile
    private var owner: Owner? = null

    @Volatile
    private var entryRows: Map<String, MealPlanEntryEntity> = emptyMap()

    @Volatile
    private var weekRows: Map<String, MealPlanWeekEntity> = emptyMap()

    init {
        scope.launch {
            val from = LocalDate.now().minusWeeks(KEEP_WEEKS)
            auth.sessionStatus
                .map { (it as? SessionStatus.Authenticated)?.session?.user?.id ?: auth.currentUserOrNull()?.id }
                .distinctUntilChanged()
                .flatMapLatest { user ->
                    if (user == null) {
                        flowOf(null)
                    } else {
                        households.observeFamilyOf(user).map { Owner(user, it) }
                    }
                }
                .distinctUntilChanged()
                .flatMapLatest { who ->
                    if (who == null) {
                        flowOf(Triple(null, emptyList(), emptyList()))
                    } else {
                        importLegacy(who)
                        combine(
                            dao.observeEntries(who.userId, who.familyId, from.toString()),
                            dao.observeWeeks(who.userId, who.familyId, WeekPlan.mondayOf(from).toString())
                        ) { entries, weeks -> Triple(who, entries, weeks) }
                    }
                }
                .collect { (who, entries, weeks) ->
                    owner = who
                    entryRows = entries.associateBy { it.id }
                    weekRows = weeks.associateBy { it.monday }
                    _plan.value = toPlan(entries, weeks)
                    loaded.complete(Unit)
                }
        }
    }

    /** Planning chargé (widget : lu hors de l'écran, avant la première émission). */
    suspend fun current(): WeekPlan {
        withTimeoutOrNull(LOAD_TIMEOUT_MS) { loaded.await() }
        return _plan.value
    }

    /** Applique [transform] tout de suite à l'écran, puis l'écrit (et le synchronise). */
    fun update(transform: (WeekPlan) -> WeekPlan) {
        val before = _plan.value
        val next = transform(before)
        _plan.value = next
        val who = owner ?: return
        scope.launch {
            try {
                writes.withLock { persist(who, before, next) }
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                AppLogger.warn("planning_write_failed type=${e::class.simpleName}")
            }
        }
    }

    private suspend fun persist(who: Owner, before: WeekPlan, next: WeekPlan) {
        val old = flatten(before)
        val new = flatten(next)
        val removed = old.keys - new.keys
        val changed = new.filter { (id, placed) -> old[id] != placed }
        val weeks = next.shopping.filter { (monday, record) -> before.shopping[monday] != record }
        if (removed.isEmpty() && changed.isEmpty() && weeks.isEmpty()) return
        val titles = changed.values.filter { it.meal.title.isBlank() && entryRows[it.meal.id] == null }
            .associate { it.meal.recipeId to (recipes.findById(it.meal.recipeId)?.title ?: DEFAULT_TITLE) }
        writer.write {
            removed.mapNotNull { entryRows[it] }.forEach { row ->
                save(row.copy(deletedAt = updatedAt, updatedAt = updatedAt))
            }
            changed.values.forEach { placed ->
                val row = entryRows[placed.meal.id]
                val title = placed.meal.title
                    .ifBlank { row?.recipeTitle ?: titles[placed.meal.recipeId] ?: DEFAULT_TITLE }
                save(
                    MealPlanEntryEntity(
                        id = placed.meal.id,
                        ownerId = row?.ownerId ?: who.userId,
                        householdId = row?.householdId ?: who.familyId,
                        day = placed.day,
                        recipeId = placed.meal.recipeId,
                        recipeTitle = title.take(MAX_TITLE),
                        servings = placed.meal.servings.coerceIn(1, WeekPlan.MAX_SERVINGS),
                        position = placed.position.toDouble(),
                        createdAt = row?.createdAt ?: updatedAt,
                        updatedAt = updatedAt,
                        deletedAt = null
                    )
                )
            }
            weeks.forEach { (monday, record) ->
                val row = weekRows[monday]
                val contribution = json.encodeToString(
                    Contribution.serializer(),
                    Contribution(record.amounts, record.recipeIds)
                )
                save(
                    MealPlanWeekEntity(
                        id = row?.id ?: weekId(who, monday),
                        ownerId = row?.ownerId ?: who.userId,
                        householdId = row?.householdId ?: who.familyId,
                        monday = monday,
                        listId = record.listId,
                        contribution = contribution,
                        createdAt = row?.createdAt ?: updatedAt,
                        updatedAt = updatedAt,
                        deletedAt = null
                    )
                )
            }
        }
    }

    private suspend fun LocalWriter.WriteScope.save(row: MealPlanEntryEntity) {
        dao.upsertEntry(row)
        val payload = buildJsonObject {
            put("id", JsonPrimitive(row.id))
            put("owner_id", JsonPrimitive(row.ownerId))
            put("household_id", row.householdId?.let { JsonPrimitive(it) } ?: JsonNull)
            put("day", JsonPrimitive(row.day))
            put("recipe_id", JsonPrimitive(row.recipeId))
            put("recipe_title", JsonPrimitive(row.recipeTitle))
            put("servings", JsonPrimitive(row.servings))
            put("position", JsonPrimitive(row.position))
            put("created_at", JsonPrimitive(TimeMapping.millisToIso(row.createdAt)))
            put("updated_at", JsonPrimitive(TimeMapping.millisToIso(row.updatedAt)))
            put("deleted_at", row.deletedAt?.let { JsonPrimitive(TimeMapping.millisToIso(it)) } ?: JsonNull)
        }
        val body = json.encodeToString(JsonObject.serializer(), payload)
        enqueue(SyncTable.MEAL_PLAN_ENTRIES, row.id, WriteOp.UPSERT, body)
    }

    private suspend fun LocalWriter.WriteScope.save(row: MealPlanWeekEntity) {
        dao.upsertWeek(row)
        val payload = buildJsonObject {
            put("id", JsonPrimitive(row.id))
            put("owner_id", JsonPrimitive(row.ownerId))
            put("household_id", row.householdId?.let { JsonPrimitive(it) } ?: JsonNull)
            put("monday", JsonPrimitive(row.monday))
            put("list_id", row.listId?.let { JsonPrimitive(it) } ?: JsonNull)
            put("contribution", json.parseToJsonElement(row.contribution))
            put("created_at", JsonPrimitive(TimeMapping.millisToIso(row.createdAt)))
            put("updated_at", JsonPrimitive(TimeMapping.millisToIso(row.updatedAt)))
            put("deleted_at", JsonNull)
        }
        val body = json.encodeToString(JsonObject.serializer(), payload)
        enqueue(SyncTable.MEAL_PLAN_WEEKS, row.id, WriteOp.UPSERT, body)
    }

    /** Ancien planning gardé dans les préférences (avant la version 4) : écrit une fois dans Room. */
    private suspend fun importLegacy(who: Owner) {
        val raw = prefs.getString(LEGACY_KEY, null) ?: return
        val legacy = runCatching { json.decodeFromString(WeekPlan.serializer(), raw) }.getOrNull()
        if (legacy != null) {
            writes.withLock { persist(who, WeekPlan(), legacy.pruned(LocalDate.now())) }
            AppLogger.info("planning_legacy_imported meals=${legacy.days.values.sumOf { it.size }}")
        }
        prefs.edit().remove(LEGACY_KEY).apply()
    }

    private fun toPlan(entries: List<MealPlanEntryEntity>, weeks: List<MealPlanWeekEntity>): WeekPlan = WeekPlan(
        days = entries.groupBy { it.day }.mapValues { (_, meals) ->
            meals.map { PlannedMeal(it.id, it.recipeId, it.servings, it.recipeTitle) }
        },
        shopping = weeks.filter { it.listId != null }.associate { week ->
            val contribution = runCatching { json.decodeFromString(Contribution.serializer(), week.contribution) }
                .getOrDefault(Contribution())
            week.monday to PlanShoppingRecord(week.listId.orEmpty(), contribution.amounts, contribution.recipeIds)
        }
    )

    /** Un repas à sa place : jour et rang dans la journée. */
    private data class Placed(val day: String, val position: Int, val meal: PlannedMeal)

    private fun flatten(plan: WeekPlan): Map<String, Placed> =
        plan.days.flatMap { (day, meals) -> meals.mapIndexed { i, meal -> meal.id to Placed(day, i, meal) } }.toMap()

    /** Même semaine, même ligne pour tous les membres de la famille (pas de doublon). */
    private fun weekId(who: Owner, monday: String): String =
        UUID.nameUUIDFromBytes("week:${who.familyId ?: who.userId}:$monday".toByteArray()).toString()

    @Serializable
    private data class Contribution(
        val amounts: Map<String, Double?> = emptyMap(),
        val recipeIds: List<String> = emptyList()
    )

    private companion object {
        const val LEGACY_KEY = "plan"
        const val KEEP_WEEKS = 4L
        const val MAX_TITLE = 200
        const val DEFAULT_TITLE = "Recette"
        const val LOAD_TIMEOUT_MS = 3_000L
    }
}
