package com.smartrecipes.mobile.kitchen

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.smartrecipes.mobile.MainActivity
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ai.AiMode
import com.smartrecipes.mobile.importing.ImportImageStore
import com.smartrecipes.mobile.photos.PhotoResult
import com.smartrecipes.mobile.photos.RecipePhotos
import com.smartrecipes.shared.domain.model.CookingJob
import com.smartrecipes.shared.domain.model.CookingSource
import com.smartrecipes.shared.domain.model.GeneratedRecipeInput
import com.smartrecipes.shared.domain.normalization.LocalRecipeTextParser
import com.smartrecipes.shared.domain.repository.CookingJobRepository
import com.smartrecipes.shared.domain.usecase.importing.SaveImportedRecipe
import com.smartrecipes.shared.domain.usecase.importing.StartGeneratedRecipe
import com.smartrecipes.shared.domain.usecase.importing.StartImageImport
import com.smartrecipes.shared.domain.usecase.importing.StartTextImport
import com.smartrecipes.shared.domain.usecase.importing.StartUrlImport
import com.smartrecipes.shared.logging.AppLogger
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import java.net.URI
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Titre provisoire d'une recette en cuisson : titre lu localement, sinon première ligne ou domaine. */
fun CookingJob.previewTitle(): String = when (source) {
    CookingSource.LINK -> runCatching { URI(input.trim()).host?.removePrefix("www.") }.getOrNull() ?: "Recette du web"
    CookingSource.TEXT -> LocalRecipeTextParser.parse(input)?.title
        ?: input.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }?.take(PREVIEW_TITLE_MAX)
        ?: "Nouvelle recette"
    CookingSource.IMAGES -> ImportImageStore.paths(input).size.let { n ->
        if (n <= 1) "Recette en photo" else "Recette en $n images"
    }
    CookingSource.GENERATED -> GeneratedRecipeInput.decode(input).second.take(PREVIEW_INGREDIENTS).let { names ->
        if (names.isEmpty()) "Recette inventée" else "Idée avec ${names.joinToString(", ")}"
    }
}

/** Code d'échec : les images d'un import ont disparu du stockage de l'application. */
const val IMAGES_MISSING = "ImagesMissing"

private const val PREVIEW_TITLE_MAX = 60
private const val PREVIEW_INGREDIENTS = 3

/** Premier plan de l'application : une notification système n'est utile qu'en arrière-plan. */
@Singleton
class AppVisibility @Inject constructor() {
    private val _foreground = MutableStateFlow(false)
    val foreground: StateFlow<Boolean> = _foreground.asStateFlow()

    fun set(value: Boolean) {
        _foreground.value = value
    }
}

/** Ouverture demandée par une notification « recette prête » (consommée par la navigation). */
@Singleton
class PendingRecipeOpen @Inject constructor() {
    private val _recipeId = MutableStateFlow<String?>(null)
    val recipeId: StateFlow<String?> = _recipeId.asStateFlow()

    fun request(id: String) {
        _recipeId.value = id
    }

    fun consume() {
        _recipeId.value = null
    }
}

/** Lance la cuisson d'une recette : tâche enregistrée, analyse en arrière-plan (WorkManager). */
@Singleton
class Kitchen @Inject constructor(
    @ApplicationContext private val context: Context,
    private val jobs: CookingJobRepository,
    private val images: ImportImageStore
) {
    suspend fun start(source: CookingSource, input: String): CookingJob {
        val job = jobs.create(source, input)
        enqueue(job.id)
        return job
    }

    suspend fun retry(id: UUID) {
        jobs.restart(id)
        enqueue(id)
    }

    /** Supprime une cuisson (ratée ou abandonnée) et ses images. */
    suspend fun discard(id: UUID) {
        WorkManager.getInstance(context).cancelUniqueWork("cook-$id")
        jobs.get(id)?.takeIf { it.source == CookingSource.IMAGES }?.let { images.delete(it.input) }
        jobs.delete(id)
    }

    private fun enqueue(id: UUID) {
        val request = OneTimeWorkRequestBuilder<CookRecipeWorker>()
            // Tâche accélérée : planifiée par le système, elle garde le processus actif et l'accès
            // au réseau quand l'application passe en arrière-plan (sinon le processus peut être
            // gelé en pleine analyse). Sans crédit d'accélération : tâche ordinaire.
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, RETRY_DELAY_SECONDS, TimeUnit.SECONDS)
            .setInputData(workDataOf(KEY_JOB_ID to id.toString()))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("cook-$id", ExistingWorkPolicy.REPLACE, request)
    }

    companion object {
        const val KEY_JOB_ID = "job_id"
        private const val RETRY_DELAY_SECONDS = 20L
    }
}

/**
 * Cuisson d'une recette (design §10.2) : analyse par l'IA, avec l'analyse locale en repli pour un
 * texte, enregistrement de la recette (origin IMPORTED), puis tâche « prête ». Notification si
 * l'application est en arrière-plan. Un échec (aucune recette trouvée, lien inaccessible) marque
 * la tâche « ratée » : l'utilisateur peut réessayer ou la supprimer.
 */
@HiltWorker
class CookRecipeWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val jobs: CookingJobRepository,
    private val startTextImport: StartTextImport,
    private val startUrlImport: StartUrlImport,
    private val startImageImport: StartImageImport,
    private val startGeneratedRecipe: StartGeneratedRecipe,
    private val saveImportedRecipe: SaveImportedRecipe,
    private val images: ImportImageStore,
    private val photos: RecipePhotos,
    private val aiMode: AiMode,
    private val visibility: AppVisibility
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val id = inputData.getString(Kitchen.KEY_JOB_ID)?.let { runCatching { UUID.fromString(it) }.getOrNull() }
            ?: return Result.failure()
        val run = CookingRun(jobs, save = { saveImportedRecipe(it) }, log = AppLogger::warn)
        val saved = when (val outcome = run.attempt(id, runAttemptCount, ::cook)) {
            CookingOutcome.Finished -> return Result.success()
            CookingOutcome.Retry -> return Result.retry()
            is CookingOutcome.Saved -> outcome
        }
        val job = jobs.get(id)
        // Recette enregistrée : les images ne servent plus (gardées en cas d'échec, pour relancer).
        if (job?.source == CookingSource.IMAGES) images.delete(job.input)
        // Après l'enregistrement, rien ne peut plus rendre la cuisson « ratée » : notification et
        // photo sont des bonus (un échec réseau en arrière-plan est simplement ignoré).
        quietly("cook_notify_failed") {
            if (!visibility.foreground.value) notifyReady(saved.recipe.id.toString(), saved.recipe.title)
        }
        quietly("cook_cover_failed") { addCover(saved.recipe.id, saved.imageUrl) }
        return Result.success()
    }

    private suspend fun cook(job: CookingJob) = when (job.source) {
        CookingSource.TEXT -> startTextImport(job.input)
        CookingSource.LINK -> startUrlImport(job.input.trim())
        CookingSource.IMAGES -> startImageImport(images.read(job.input) ?: throw CookingFailure(IMAGES_MISSING))
        CookingSource.GENERATED -> GeneratedRecipeInput.decode(job.input).let { (servings, ingredients) ->
            startGeneratedRecipe(ingredients, servings)
        }
    }

    private suspend fun quietly(code: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            AppLogger.warn("$code type=${e::class.simpleName}")
        }
    }

    /** Android 11 et avant : une tâche accélérée tourne en service de premier plan, avec cette notification. */
    override suspend fun getForegroundInfo(): ForegroundInfo {
        val context = applicationContext
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(PROGRESS_CHANNEL_ID, "Recettes en cuisson", NotificationManager.IMPORTANCE_LOW)
        )
        val notification = NotificationCompat.Builder(context, PROGRESS_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("Recette en cuisson…")
            .setOngoing(true)
            .setSilent(true)
            .build()
        return ForegroundInfo(PROGRESS_NOTIFICATION_ID, notification)
    }

    /**
     * Photo de la recette, une fois celle-ci annoncée (sans la retarder) : la photo du plat trouvée
     * sur la page, sinon, en mode IA avancée, une illustration générée. Un échec n'a pas d'effet.
     */
    private suspend fun addCover(recipeId: java.util.UUID, imageUrl: String?) {
        val fromPage = imageUrl?.let { photos.setFromUrl(recipeId, it) }
        if (fromPage !is PhotoResult.Done && aiMode.heavyAiTask.value) photos.illustrate(recipeId)
    }

    @SuppressLint("MissingPermission") // POST_NOTIFICATIONS vérifiée ci-dessous avant tout envoi
    private fun notifyReady(recipeId: String, title: String) {
        val context = applicationContext
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!allowed) return
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Recettes prêtes", NotificationManager.IMPORTANCE_DEFAULT)
        )
        val open = PendingIntent.getActivity(
            context,
            recipeId.hashCode(),
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_RECIPE_ID, recipeId)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("Votre recette est prête")
            .setContentText(title.ifBlank { "Recette importée" })
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(recipeId.hashCode(), notification)
    }

    companion object {
        const val CHANNEL_ID = "imports"
        const val EXTRA_RECIPE_ID = "open_recipe_id"
        private const val PROGRESS_CHANNEL_ID = "imports_progress"
        private const val PROGRESS_NOTIFICATION_ID = 9_201
    }
}
