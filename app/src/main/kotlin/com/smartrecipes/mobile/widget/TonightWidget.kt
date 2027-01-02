package com.smartrecipes.mobile.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.smartrecipes.mobile.MainActivity
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.kitchen.CookRecipeWorker
import com.smartrecipes.mobile.library.TonightIdeas
import com.smartrecipes.mobile.library.TonightList
import com.smartrecipes.mobile.planning.WeekPlanStore
import com.smartrecipes.shared.domain.model.ShoppingItem
import com.smartrecipes.shared.domain.repository.PreferencesRepository
import com.smartrecipes.shared.domain.repository.ShoppingRepository
import com.smartrecipes.shared.domain.repository.UserStateRepository
import com.smartrecipes.shared.domain.usecase.library.ObserveLibrary
import com.smartrecipes.shared.logging.AppLogger
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Accès aux données depuis le widget (hors activité). */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface TonightWidgetEntryPoint {
    fun weekPlanStore(): WeekPlanStore
    fun observeLibrary(): ObserveLibrary
    fun userStates(): UserStateRepository
    fun shopping(): ShoppingRepository
    fun preferences(): PreferencesRepository
    fun tonightIdeas(): TonightIdeas
}

/**
 * Widget d'écran d'accueil « Ce soir » (2026-12-07) : le repas prévu (ou une idée) et la liste de
 * courses en un coup d'œil. Toucher le repas ouvre la fiche, le reste ouvre l'application. Mis à
 * jour quand le planning, la bibliothèque ou la liste changent ([watch]), et toutes les 3 heures.
 */
class TonightWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        scope.launch {
            try {
                refresh(context)
            } finally {
                pending.finish()
            }
        }
        watch(context)
    }

    override fun onEnabled(context: Context) = watch(context)

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        private val watching = AtomicBoolean(false)
        private const val LOAD_TIMEOUT_MS = 8_000L
        private const val CHANGE_DEBOUNCE_MS = 1_000L

        private fun ids(context: Context): IntArray =
            AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, TonightWidget::class.java))

        /** Suit les changements tant que l'application vit, si un widget est posé (une seule fois). */
        @OptIn(FlowPreview::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
        fun watch(context: Context) {
            val app = context.applicationContext
            if (ids(app).isEmpty() || !watching.compareAndSet(false, true)) return
            val entry = EntryPointAccessors.fromApplication(app, TonightWidgetEntryPoint::class.java)
            val items: Flow<List<ShoppingItem>> = entry.shopping().observeLists().flatMapLatest { lists ->
                lists.firstOrNull()?.let { entry.shopping().observeItems(it.id) } ?: flowOf(emptyList())
            }
            val changes = combine(
                entry.weekPlanStore().plan,
                entry.observeLibrary()(),
                entry.userStates().observeAll(),
                items,
                entry.tonightIdeas().saved
            ) { _, _, _, _, _ -> }
            scope.launch { changes.debounce(CHANGE_DEBOUNCE_MS).collect { refresh(app) } }
        }

        /** Redessine tous les widgets posés. */
        suspend fun refresh(context: Context) {
            val app = context.applicationContext
            val ids = ids(app)
            if (ids.isEmpty()) return
            val content = try {
                withTimeoutOrNull(LOAD_TIMEOUT_MS) { load(app) }
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                AppLogger.warn("widget_load_failed type=${e::class.simpleName}")
                null
            } ?: return
            val manager = AppWidgetManager.getInstance(app)
            ids.forEach { manager.updateAppWidget(it, views(app, content)) }
        }

        private suspend fun load(context: Context): TonightContent {
            val entry = EntryPointAccessors.fromApplication(context, TonightWidgetEntryPoint::class.java)
            val list = entry.shopping().observeLists().first().firstOrNull()
            val today = LocalDate.now()
            val library = entry.observeLibrary()().first()
            val tonight = entry.tonightIdeas()
            return TonightContent.of(
                plan = entry.weekPlanStore().current(),
                today = today,
                library = library,
                ideas = TonightList.of(
                    saved = tonight.saved.value,
                    user = tonight.user(),
                    library = library,
                    states = entry.userStates().observeAll().first(),
                    household = entry.preferences().observePreferences().first().dietFlags,
                    now = Instant.now(),
                    today = today
                ),
                shopping = list?.let { entry.shopping().observeItems(it.id).first() }.orEmpty()
            )
        }

        private fun views(context: Context, content: TonightContent): RemoteViews =
            RemoteViews(context.packageName, R.layout.widget_tonight).apply {
                setTextViewText(
                    R.id.widget_meal_label,
                    context.getString(if (content.isIdea) R.string.widget_idea else R.string.widget_tonight)
                )
                setTextViewText(R.id.widget_meal, content.mealTitle ?: context.getString(R.string.widget_nothing))
                setTextViewText(
                    R.id.widget_list_label,
                    if (content.toBuy == 0) {
                        context.getString(R.string.widget_list_empty)
                    } else {
                        context.resources.getQuantityString(R.plurals.widget_to_buy, content.toBuy, content.toBuy)
                    }
                )
                setTextViewText(R.id.widget_list, content.items.joinToString("\n") { "• $it" })
                setViewVisibility(R.id.widget_list, if (content.items.isEmpty()) View.GONE else View.VISIBLE)
                setOnClickPendingIntent(R.id.widget_root, open(context, null))
                content.mealRecipeId?.let { setOnClickPendingIntent(R.id.widget_meal, open(context, it)) }
            }

        private fun open(context: Context, recipeId: String?): PendingIntent {
            val intent = Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            recipeId?.let { intent.putExtra(CookRecipeWorker.EXTRA_RECIPE_ID, it) }
            return PendingIntent.getActivity(
                context,
                recipeId?.hashCode() ?: 0,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }
    }
}
