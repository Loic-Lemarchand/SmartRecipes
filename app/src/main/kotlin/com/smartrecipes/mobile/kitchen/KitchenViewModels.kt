package com.smartrecipes.mobile.kitchen

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.R
import com.smartrecipes.shared.domain.model.CookingJob
import com.smartrecipes.shared.domain.model.CookingSource
import com.smartrecipes.shared.domain.model.CookingStatus
import com.smartrecipes.shared.domain.repository.CookingJobRepository
import com.smartrecipes.shared.domain.usecase.recipe.ObserveRecipe
import com.smartrecipes.shared.i18n.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Message d'échec d'une cuisson, selon le code enregistré par le worker. */
fun CookingJob.failureMessage(): UiText = UiText.of(
    when (errorCode) {
        "NoRecipeFound" -> when (source) {
            CookingSource.LINK -> R.string.import_none_link
            CookingSource.IMAGES -> R.string.job_fail_images
            CookingSource.GENERATED -> R.string.job_fail_generated
            CookingSource.TEXT -> R.string.import_none_text
        }
        "SourceInaccessible" -> R.string.job_fail_page
        "QuotaExceeded" -> R.string.job_fail_quota
        "Network" -> R.string.job_fail_network
        "Unauthorized" -> R.string.error_sign_in_again
        "InvalidInput" -> when (source) {
            CookingSource.LINK -> R.string.import_invalid_link
            CookingSource.IMAGES -> R.string.job_fail_images_invalid
            CookingSource.GENERATED -> R.string.job_fail_generated_invalid
            CookingSource.TEXT -> R.string.import_invalid_text
        }
        IMAGES_MISSING -> R.string.job_fail_images_missing
        else -> R.string.job_fail_generic
    }
)

/** Page d'une recette en cuisson (route `kitchen/{jobId}`). */
@HiltViewModel
class KitchenViewModel @Inject constructor(
    private val jobs: CookingJobRepository,
    private val kitchen: Kitchen,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val jobId: UUID = UUID.fromString(requireNotNull(savedStateHandle["jobId"]))

    /** Null : tâche supprimée (ou introuvable). */
    val job: StateFlow<CookingJob?> = jobs.observe(jobId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun retry() {
        viewModelScope.launch { kitchen.retry(jobId) }
    }

    /** Recettes cochées dans le menu : une cuisson chacune ; aucune : la source est abandonnée. */
    fun choose(selected: Set<Int>) {
        viewModelScope.launch { kitchen.choose(jobId, selected) }
    }

    fun delete() {
        viewModelScope.launch { kitchen.discard(jobId) }
    }

    /** La recette est affichée par l'écran : plus besoin de l'annoncer. */
    fun markSeen() {
        viewModelScope.launch { jobs.markSeen(jobId) }
    }
}

/** Annonce affichée par la fenêtre « recette prête » (ou « cuisson ratée »). */
data class KitchenAnnouncement(
    val jobId: UUID,
    val ready: Boolean,
    val recipeId: String?,
    val title: UiText,
    val analyzedLocally: Boolean,
    val failure: UiText?,
    /** Plusieurs recettes trouvées dans la source : leur nombre (0 : rien à choisir). */
    val choices: Int = 0
)

/**
 * Fenêtre globale d'annonce : un choix à faire entre plusieurs recettes, la première recette prête
 * non encore annoncée, ou une cuisson ratée (choix et échecs : depuis l'ouverture de l'application).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class KitchenPopupViewModel @Inject constructor(
    private val jobs: CookingJobRepository,
    private val observeRecipe: ObserveRecipe
) : ViewModel() {

    private val openedAt = Instant.now()
    private val dismissedJobs = mutableSetOf<UUID>()
    private val dismissed = MutableStateFlow(0)

    val announcement: StateFlow<KitchenAnnouncement?> = combine(jobs.observeAll(), dismissed) { all, _ ->
        all.firstOrNull { it.status == CookingStatus.CHOICE && it.isNews() }
            ?: all.firstOrNull { it.status == CookingStatus.READY }
            ?: all.firstOrNull { it.status == CookingStatus.FAILED && it.isNews() }
    }.flatMapLatest { job ->
        when {
            job == null -> flowOf(null)
            job.status == CookingStatus.READY && job.recipeId != null -> observeRecipe(job.recipeId!!).map { recipe ->
                KitchenAnnouncement(
                    jobId = job.id,
                    ready = true,
                    recipeId = job.recipeId.toString(),
                    title = recipe?.title?.ifBlank { null }?.let(UiText::Raw) ?: job.previewTitle(),
                    analyzedLocally = job.analyzedLocally,
                    failure = null
                )
            }
            job.status == CookingStatus.CHOICE -> flowOf(
                KitchenAnnouncement(
                    job.id,
                    ready = false,
                    recipeId = null,
                    title = job.previewTitle(),
                    analyzedLocally = false,
                    failure = null,
                    choices = job.choices.size
                )
            )
            else -> flowOf(
                KitchenAnnouncement(
                    job.id,
                    ready = false,
                    recipeId = null,
                    title = job.previewTitle(),
                    analyzedLocally = false,
                    failure = job.failureMessage()
                )
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private fun CookingJob.isNews() = updatedAt.isAfter(openedAt) && id !in dismissedJobs

    fun dismiss(announcement: KitchenAnnouncement) {
        if (announcement.ready) {
            viewModelScope.launch { jobs.markSeen(announcement.jobId) }
        } else {
            dismissedJobs += announcement.jobId
            dismissed.value++
        }
    }
}
