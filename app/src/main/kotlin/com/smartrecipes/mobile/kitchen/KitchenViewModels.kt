package com.smartrecipes.mobile.kitchen

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.shared.domain.model.CookingJob
import com.smartrecipes.shared.domain.model.CookingSource
import com.smartrecipes.shared.domain.model.CookingStatus
import com.smartrecipes.shared.domain.repository.CookingJobRepository
import com.smartrecipes.shared.domain.usecase.recipe.ObserveRecipe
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
fun CookingJob.failureMessage(): String = when (errorCode) {
    "NoRecipeFound" -> when (source) {
        CookingSource.LINK -> "Aucune recette trouvée sur cette page."
        CookingSource.IMAGES -> "Aucune recette lisible sur ces images. Essayez une photo plus nette, bien éclairée."
        CookingSource.GENERATED -> "Pas de recette possible avec ces ingrédients. Ajoutez-en quelques-uns et réessayez."
        CookingSource.TEXT -> "Aucune recette trouvée dans ce texte."
    }
    "SourceInaccessible" -> "Impossible d’ouvrir cette page. Essayez une capture d’écran de la recette."
    "QuotaExceeded" -> "Quota d’imports du jour atteint. Réessayez demain."
    "Network" -> "Pas de connexion. Réessayez quand vous serez en ligne."
    "Unauthorized" -> "Veuillez vous reconnecter."
    "InvalidInput" -> when (source) {
        CookingSource.LINK -> "Ce lien n’est pas valide."
        CookingSource.IMAGES -> "Ces images ne peuvent pas être lues (trop lourdes ou d’un format inconnu)."
        CookingSource.GENERATED -> "Ces ingrédients ne peuvent pas être utilisés."
        CookingSource.TEXT -> "Ce texte ne peut pas être analysé."
    }
    IMAGES_MISSING -> "Les images ne sont plus sur l’appareil. Supprimez cette cuisson et importez-les à nouveau."
    else -> "La cuisson a raté. Réessayez."
}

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
    val title: String,
    val analyzedLocally: Boolean,
    val failure: String?
)

/**
 * Fenêtre globale d'annonce : la première recette prête non encore annoncée, ou une cuisson ratée
 * depuis l'ouverture de l'application.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class KitchenPopupViewModel @Inject constructor(
    private val jobs: CookingJobRepository,
    private val observeRecipe: ObserveRecipe
) : ViewModel() {

    private val openedAt = Instant.now()
    private val dismissedFailures = mutableSetOf<UUID>()
    private val dismissed = MutableStateFlow(0)

    val announcement: StateFlow<KitchenAnnouncement?> = combine(jobs.observeAll(), dismissed) { all, _ ->
        all.firstOrNull { it.status == CookingStatus.READY }
            ?: all.firstOrNull {
                it.status == CookingStatus.FAILED && it.updatedAt.isAfter(openedAt) && it.id !in dismissedFailures
            }
    }.flatMapLatest { job ->
        when {
            job == null -> flowOf(null)
            job.status == CookingStatus.READY && job.recipeId != null -> observeRecipe(job.recipeId!!).map { recipe ->
                KitchenAnnouncement(
                    jobId = job.id,
                    ready = true,
                    recipeId = job.recipeId.toString(),
                    title = recipe?.title?.ifBlank { null } ?: job.previewTitle(),
                    analyzedLocally = job.analyzedLocally,
                    failure = null
                )
            }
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

    fun dismiss(announcement: KitchenAnnouncement) {
        if (announcement.ready) {
            viewModelScope.launch { jobs.markSeen(announcement.jobId) }
        } else {
            dismissedFailures += announcement.jobId
            dismissed.value++
        }
    }
}
