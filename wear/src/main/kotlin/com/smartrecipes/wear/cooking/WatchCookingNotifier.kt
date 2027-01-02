package com.smartrecipes.wear.cooking

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import com.smartrecipes.shared.data.local.dao.RecipeDao
import com.smartrecipes.shared.data.mapping.RecipeMappers
import com.smartrecipes.shared.domain.normalization.StepQuantities
import com.smartrecipes.shared.kitchen.CookingSession
import com.smartrecipes.wear.MainActivity
import com.smartrecipes.wear.R
import com.smartrecipes.wear.WatchRoutes
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Cuisine lancée sur le téléphone alors que l'application montre n'est pas à l'écran (demandé le
 * 2026-11-07) : notification avec le titre, l'étape et son texte. Elle ouvre directement le mode
 * cuisine : d'elle-même quand la montre est en veille (intention plein écran), d'un toucher sinon.
 * Une nouvelle recette alerte (vibration) ; un changement d'étape met la notification à jour sans
 * alerter. Retirée à la fin de la cuisine ou dès que l'application est à l'écran.
 */
@Singleton
class WatchCookingNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
    private val kitchen: WatchKitchen,
    private val recipes: RecipeDao
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val started = AtomicBoolean(false)

    /** Recette déjà vue (notifiée ou affichée par l'application) : pas de nouvelle alerte pour elle. */
    private var seenRecipeId: String? = null
    private val notifications get() = context.getSystemService(NotificationManager::class.java)

    fun start() {
        if (!started.compareAndSet(false, true)) return
        // Tuile « Cuisine en cours » et complication du minuteur : redessinées à chaque changement.
        scope.launch {
            kitchen.state.map { it.session to it.timers }
                .distinctUntilChanged()
                .collect { CookingGlanceUpdates.request(context) }
        }
        scope.launch {
            combine(kitchen.state, appVisible) { state, visible -> state.session to visible }
                .distinctUntilChanged()
                .collect { (session, visible) -> show(session, visible) }
        }
    }

    /** Étape en cours, avec les quantités de la liste pour le nombre de personnes de la session. */
    private suspend fun stepText(session: CookingSession): String? {
        val id = session.recipeId
        val entity = recipes.findById(id) ?: return null
        val recipe = RecipeMappers.toDomain(entity, recipes.ingredientsOf(id), recipes.stepsOf(id))
        return recipe.steps.getOrNull(session.stepIndex)?.let { StepQuantities.text(recipe, it, session.servings) }
    }

    private suspend fun show(session: CookingSession?, appVisible: Boolean) {
        if (session == null || appVisible) {
            notifications.cancel(NOTIFICATION_ID)
            seenRecipeId = session?.recipeId
            return
        }
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) return
        // Quitter l'application en pleine cuisine ne relance pas d'alerte : seule une autre recette le fait.
        val newRecipe = session.recipeId != seenRecipeId
        seenRecipeId = session.recipeId
        val stepText = stepText(session)
        ensureChannel(context)
        val open = openCooking(context)
        val step = context.getString(
            com.smartrecipes.shared.R.string.kitchen_step_of,
            session.stepIndex + 1,
            session.stepCount
        )
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_faitout)
            .setContentTitle(session.title)
            .setContentText(step)
            .setStyle(NotificationCompat.BigTextStyle().bigText(listOfNotNull(step, stepText).joinToString("\n")))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, context.getString(R.string.watch_open), open)
            .setOnlyAlertOnce(!newRecipe)
            .apply { if (newRecipe) setFullScreenIntent(open, true) }
        // Activité en cours : une icône sur le cadran ramène à l'étape d'un toucher.
        OngoingActivity.Builder(context, NOTIFICATION_ID, builder)
            .setStaticIcon(R.drawable.ic_stat_faitout)
            .setTouchIntent(open)
            .setStatus(Status.Builder().addTemplate(step).build())
            .build()
            .apply(context)
        // Nouvelle recette : la notification est recréée pour alerter à nouveau.
        if (newRecipe) notifications.cancel(NOTIFICATION_ID)
        notifications.notify(NOTIFICATION_ID, builder.build())
    }

    companion object {
        /**
         * MainActivity au premier plan : la notification devient inutile. Global plutôt qu'injecté,
         * pour que l'activité n'ait pas à construire le moteur de cuisine sur le thread principal.
         */
        val appVisible = MutableStateFlow(false)
        private const val CHANNEL = "cooking_started"
        private const val NOTIFICATION_ID = 4_202

        fun ensureChannel(context: Context) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(
                    CHANNEL,
                    context.getString(R.string.watch_channel_cooking),
                    NotificationManager.IMPORTANCE_HIGH
                )
            )
        }

        fun openCooking(context: Context): PendingIntent = PendingIntent.getActivity(
            context,
            1,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(MainActivity.EXTRA_ROUTE, WatchRoutes.COOKING),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }
}
