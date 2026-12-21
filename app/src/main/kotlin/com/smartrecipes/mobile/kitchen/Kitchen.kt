package com.smartrecipes.mobile.kitchen

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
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
import com.smartrecipes.mobile.importing.OnDeviceOcr
import com.smartrecipes.mobile.photos.PhotoResult
import com.smartrecipes.mobile.photos.RecipePhotos
import com.smartrecipes.shared.domain.model.CookingJob
import com.smartrecipes.shared.domain.model.CookingSource
import com.smartrecipes.shared.domain.model.CookingStatus
import com.smartrecipes.shared.domain.model.GeneratedRecipeInput
import com.smartrecipes.shared.domain.model.ImportError
import com.smartrecipes.shared.domain.model.ImportException
import com.smartrecipes.shared.domain.model.ImportReading
import com.smartrecipes.shared.domain.model.RecipeChoice
import com.smartrecipes.shared.domain.normalization.LocalRecipeTextParser
import com.smartrecipes.shared.domain.repository.CookingJobRepository
import com.smartrecipes.shared.domain.usecase.importing.SaveImportedRecipe
import com.smartrecipes.shared.domain.usecase.importing.StartGeneratedRecipe
import com.smartrecipes.shared.domain.usecase.importing.StartImageImport
import com.smartrecipes.shared.domain.usecase.importing.StartLocalTextImport
import com.smartrecipes.shared.domain.usecase.importing.StartTextImport
import com.smartrecipes.shared.domain.usecase.importing.StartUrlImport
import com.smartrecipes.shared.i18n.UiText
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Titre provisoire d'une recette en cuisson : titre lu localement, sinon première ligne ou domaine. */
fun CookingJob.previewTitle(): UiText = only?.let(UiText::Raw) ?: when (source) {
    CookingSource.LINK -> runCatching { URI(input.trim()).host?.removePrefix("www.") }.getOrNull()
        ?.let(UiText::Raw) ?: UiText.of(R.string.job_web_recipe)
    CookingSource.TEXT -> (
        LocalRecipeTextParser.parse(input)?.title
            ?: input.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }?.take(PREVIEW_TITLE_MAX)
        )?.let(UiText::Raw) ?: UiText.of(R.string.job_new_recipe)
    CookingSource.IMAGES -> ImportImageStore.paths(input).size.let { n ->
        if (n <= 1) UiText.of(R.string.job_photo_recipe) else UiText.of(R.string.job_images_recipe, n)
    }
    CookingSource.GENERATED -> GeneratedRecipeInput.decode(input).second.take(PREVIEW_INGREDIENTS).let { names ->
        if (names.isEmpty()) {
            UiText.of(
                R.string.job_invented
            )
        } else {
            UiText.of(R.string.job_idea_with, names.joinToString(", "))
        }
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

    /** Cuisson dont il faut choisir les recettes (notification « plusieurs recettes trouvées »). */
    private val _jobId = MutableStateFlow<String?>(null)
    val jobId: StateFlow<String?> = _jobId.asStateFlow()

    fun requestJob(id: String) {
        _jobId.value = id
    }

    fun consumeJob() {
        _jobId.value = null
    }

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
    private val choosing = Mutex()

    /** [only] : seule recette à garder si la source en contient plusieurs. */
    suspend fun start(source: CookingSource, input: String, only: String? = null): CookingJob {
        val job = jobs.create(source, input, only)
        enqueue(job.id)
        return job
    }

    /** Recettes déjà repérées dans [text] (export d'une autre application) : menu, sans analyse. */
    suspend fun offer(text: String, choices: List<RecipeChoice>) =
        jobs.markChoice(jobs.create(CookingSource.TEXT, text).id, choices)

    /**
     * Recettes cochées dans le menu ([selected] : leurs numéros) : une cuisson chacune, puis la
     * cuisson d'origine disparaît. Sans effet si le choix a déjà été fait.
     */
    suspend fun choose(id: UUID, selected: Set<Int>) = choosing.withLock {
        val job = jobs.get(id)?.takeIf { it.status == CookingStatus.CHOICE } ?: return@withLock
        // Créées dans l'ordre inverse : la bibliothèque montre la plus récente en premier.
        job.choices.filterIndexed { i, _ -> i in selected }.asReversed().forEach { startChoice(job, it) }
        discard(id)
    }

    private suspend fun startChoice(job: CookingJob, choice: RecipeChoice) {
        val url = choice.url
        val passage = choice.passage(job.input).takeIf { job.source == CookingSource.TEXT }
        when {
            url != null -> start(CookingSource.LINK, url)
            passage != null -> start(CookingSource.TEXT, passage, choice.title)
            job.source == CookingSource.IMAGES -> {
                // Des copies : chaque cuisson efface ses images quand elle est finie.
                val all = ImportImageStore.paths(job.input)
                val wanted = choice.images?.mapNotNull(all::getOrNull)?.ifEmpty { null } ?: all
                start(CookingSource.IMAGES, images.copy(wanted).joinToString("\n"), choice.title)
            }
            else -> start(job.source, job.input, choice.title)
        }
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
            .addTag(COOK_TAG)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("cook-$id", ExistingWorkPolicy.REPLACE, request)
    }

    companion object {
        const val KEY_JOB_ID = "job_id"

        /** Toutes les cuissons (imports en arrière-plan) : annulées ensemble à la déconnexion. */
        const val COOK_TAG = "cook"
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
    private val startLocalTextImport: StartLocalTextImport,
    private val startUrlImport: StartUrlImport,
    private val startImageImport: StartImageImport,
    private val startGeneratedRecipe: StartGeneratedRecipe,
    private val saveImportedRecipe: SaveImportedRecipe,
    private val images: ImportImageStore,
    private val ocr: OnDeviceOcr,
    private val photos: RecipePhotos,
    private val aiMode: AiMode,
    private val visibility: AppVisibility
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val id = inputData.getString(Kitchen.KEY_JOB_ID)?.let { runCatching { UUID.fromString(it) }.getOrNull() }
            ?: return Result.failure()
        promote()
        val run = CookingRun(jobs, save = { saveImportedRecipe(it) }, log = AppLogger::warn)
        val saved = when (val outcome = run.attempt(id, runAttemptCount, ::cook)) {
            CookingOutcome.Finished -> return Result.success()
            CookingOutcome.Retry -> return Result.retry()
            is CookingOutcome.ToChoose -> {
                if (outcome.readAsText && outcome.job.source == CookingSource.IMAGES) images.delete(outcome.job.input)
                quietly("cook_notify_failed") {
                    if (!visibility.foreground.value) notifyChoice(id.toString(), outcome.count)
                }
                return Result.success()
            }
            is CookingOutcome.Saved -> outcome
        }
        // Recette enregistrée : les images ne servent plus (gardées en cas d'échec, pour relancer).
        // La tâche d'origine, car une analyse locale remplace son entrée par le texte lu.
        if (saved.job.source == CookingSource.IMAGES) images.delete(saved.job.input)
        // Après l'enregistrement, rien ne peut plus rendre la cuisson « ratée » : notification et
        // photo sont des bonus (un échec réseau en arrière-plan est simplement ignoré).
        quietly("cook_notify_failed") {
            if (!visibility.foreground.value) notifyReady(saved.recipe.id.toString(), saved.recipe.title)
        }
        quietly("cook_cover_failed") { addCover(saved.recipe.id, saved.imageUrl) }
        return Result.success()
    }

    /**
     * Photos : lues d'abord sur le téléphone (ML Kit) ; un texte net part en import texte (moins
     * cher, photos gardées sur l'appareil). Si ce texte ne donne pas de recette, ou s'il est
     * illisible (manuscrit, flou), les images partent à l'IA comme avant.
     *
     * Corrigé le 2026-11-08 (« l'OCR ne marche pas du tout ») : quand l'IA ne trouvait pas de recette
     * dans le texte lu, l'import texte se rabattait sur l'analyse locale et renvoyait un brouillon
     * pauvre ; les photos ne partaient jamais à l'IA. Un brouillon analysé localement passe
     * maintenant après la lecture des photos par l'IA, et ne sert que si celle-ci échoue aussi.
     */
    private suspend fun cookImages(jpegs: List<ByteArray>, only: String?): ImportReading {
        // Recette choisie parmi plusieurs lues par l'IA sur ces photos : même lecture.
        if (only != null) return startImageImport(jpegs, only)
        val text = ocr.recipeText(jpegs) ?: return startImageImport(jpegs)
        localFirst(text)?.let { return it }
        val fromText = try {
            startTextImport(text)
        } catch (e: ImportException) {
            if (e.importError !is ImportError.NoRecipeFound) throw e
            null
        }
        // IA injoignable : la lecture des photos échouerait de même (double attente) ; brouillon local.
        val poor = (fromText as? ImportReading.One)?.draft?.let { it.analyzedLocally && !it.aiUnreachable } ?: false
        if (fromText != null && !poor) return fromText
        AppLogger.info("ocr_text_not_enough local=${fromText != null}")
        return try {
            startImageImport(jpegs)
        } catch (e: ImportException) {
            fromText ?: throw e
        }
    }

    /**
     * Imports gratuits (2026-11-09, coût de l'IA) : un texte net (collé, ou lu sur les photos par
     * l'OCR) est d'abord analysé sur le téléphone, sans IA ni quota ; la recette garde un bouton
     * « Améliorer avec l'IA ». Seulement si l'analyse est complète, sinon l'IA comme avant. Le mode
     * IA avancée (futur premium) passe directement par l'IA.
     */
    private suspend fun localFirst(text: String, only: String? = null): ImportReading? {
        if (aiMode.heavyAiNow()) return null
        return startLocalTextImport(text, only)?.also { AppLogger.info("import_local_first") }
    }

    private suspend fun cook(job: CookingJob): ImportReading = when (job.source) {
        CookingSource.TEXT -> localFirst(job.input, job.only) ?: startTextImport(job.input, job.only)
        CookingSource.LINK -> startUrlImport(job.input.trim(), job.only)
        CookingSource.IMAGES -> cookImages(images.read(job.input) ?: throw CookingFailure(IMAGES_MISSING), job.only)
        CookingSource.GENERATED -> GeneratedRecipeInput.decode(job.input).let { (servings, ingredients) ->
            ImportReading.One(startGeneratedRecipe(ingredients, servings))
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

    /**
     * Service de premier plan pendant toute l'analyse (2026-12-03) : sans lui, Android 12 et après
     * peut arrêter la tâche accélérée dès que l'application est balayée des applications récentes.
     * Refusé (application en arrière-plan sur Android 12+, quota) : l'analyse continue sans.
     */
    private suspend fun promote() {
        try {
            setForeground(getForegroundInfo())
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            AppLogger.warn("cook_foreground_refused type=${e::class.simpleName}")
        }
    }

    /** Notification « analyse en cours » du service de premier plan (toutes versions d'Android). */
    override suspend fun getForegroundInfo(): ForegroundInfo {
        val context = applicationContext
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                PROGRESS_CHANNEL_ID,
                applicationContext.getString(R.string.notif_channel_cooking),
                NotificationManager.IMPORTANCE_LOW
            )
        )
        val notification = NotificationCompat.Builder(context, PROGRESS_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(applicationContext.getString(R.string.notif_cooking))
            .setOngoing(true)
            .setSilent(true)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(PROGRESS_NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(PROGRESS_NOTIFICATION_ID, notification)
        }
    }

    /**
     * Photo de la recette, une fois celle-ci annoncée (sans la retarder) : la photo du plat trouvée
     * sur la page, sinon une photo libre de droits. Plus d'illustration par l'IA (retirée le
     * 2026-12-03). Un échec n'a pas d'effet.
     */
    private suspend fun addCover(recipeId: java.util.UUID, imageUrl: String?) {
        val fromPage = imageUrl?.let { photos.setFromUrl(recipeId, it) }
        if (fromPage is PhotoResult.Done) return
        photos.freePhoto(recipeId)
    }

    private fun notifyReady(recipeId: String, title: String) = notifyUser(
        key = recipeId,
        extra = EXTRA_RECIPE_ID,
        title = applicationContext.getString(R.string.notif_ready),
        text = title.ifBlank { applicationContext.getString(R.string.public_imported) }
    )

    private fun notifyChoice(jobId: String, count: Int) = notifyUser(
        key = jobId,
        extra = EXTRA_JOB_ID,
        title = applicationContext.resources.getQuantityString(R.plurals.job_choice_found, count, count),
        text = applicationContext.getString(R.string.job_choice_prompt)
    )

    /** Notification qui ouvre l'application sur [key] (fiche ou cuisson, selon [extra]). */
    @SuppressLint("MissingPermission") // POST_NOTIFICATIONS vérifiée ci-dessous avant tout envoi
    private fun notifyUser(key: String, extra: String, title: String, text: String) {
        val context = applicationContext
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!allowed) return
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notif_channel_ready),
                NotificationManager.IMPORTANCE_DEFAULT
            )
        )
        val open = PendingIntent.getActivity(
            context,
            key.hashCode(),
            Intent(context, MainActivity::class.java)
                .putExtra(extra, key)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(key.hashCode(), notification)
    }

    companion object {
        const val CHANNEL_ID = "imports"
        const val EXTRA_RECIPE_ID = "open_recipe_id"
        const val EXTRA_JOB_ID = "open_job_id"
        private const val PROGRESS_CHANNEL_ID = "imports_progress"
        private const val PROGRESS_NOTIFICATION_ID = 9_201
    }
}
