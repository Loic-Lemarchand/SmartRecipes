package com.smartrecipes.mobile.kitchen

import com.smartrecipes.shared.domain.model.CookingJob
import com.smartrecipes.shared.domain.model.CookingStatus
import com.smartrecipes.shared.domain.model.ImportDraft
import com.smartrecipes.shared.domain.model.ImportError
import com.smartrecipes.shared.domain.model.ImportException
import com.smartrecipes.shared.domain.model.ImportReading
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.repository.CookingJobRepository
import java.util.UUID
import kotlinx.coroutines.CancellationException

/** Échec d'une cuisson avec un code précis (ex. [IMAGES_MISSING]), levé par l'étape d'analyse. */
class CookingFailure(val code: String) : Exception(code)

/** Issue d'une tentative de cuisson. */
sealed interface CookingOutcome {
    /** Rien à faire (tâche supprimée ou déjà terminée), ou échec enregistré (« ratée »). */
    data object Finished : CookingOutcome

    /** Réseau coupé : nouvelle tentative plus tard, la tâche reste « en cuisson ». */
    data object Retry : CookingOutcome

    /**
     * Recette enregistrée, tâche prête ; restent la notification et la photo (sans effet sur l'état).
     * [job] : la tâche telle qu'elle était avant l'analyse (ses photos, à effacer).
     */
    data class Saved(val recipe: Recipe, val imageUrl: String?, val job: CookingJob) : CookingOutcome

    /**
     * Plusieurs recettes trouvées ([count]) : la tâche attend le choix de l'utilisateur. [job] : la
     * tâche avant l'analyse ; [readAsText] : ses photos ont été lues sur le téléphone et ne servent plus.
     */
    data class ToChoose(val job: CookingJob, val count: Int, val readAsText: Boolean) : CookingOutcome
}

/**
 * Déroulé d'une tentative de cuisson, sans Android (testable) :
 * - une tâche déjà terminée n'est pas refaite (le système peut relancer une tâche interrompue) ;
 * - la recette prend l'identifiant de la tâche : une relance l'écrase au lieu d'en créer une seconde ;
 * - seule l'analyse et l'enregistrement peuvent rendre la cuisson « ratée » ;
 * - une coupure réseau est retentée ([MAX_ATTEMPTS] tentatives) avant d'abandonner.
 */
class CookingRun(
    private val jobs: CookingJobRepository,
    private val save: suspend (Recipe) -> Unit,
    private val log: (String) -> Unit = {}
) {
    suspend fun attempt(id: UUID, attempt: Int, cook: suspend (CookingJob) -> ImportReading): CookingOutcome {
        val job = jobs.get(id) ?: return CookingOutcome.Finished
        if (job.status != CookingStatus.COOKING) return CookingOutcome.Finished
        return try {
            when (val reading = cook(job)) {
                is ImportReading.One -> keep(job, reading.draft)
                is ImportReading.Several -> {
                    jobs.markChoice(id, reading.choices, reading.sourceText)
                    CookingOutcome.ToChoose(job, reading.choices.size, readAsText = reading.sourceText != null)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: CookingFailure) {
            fail(id, e.code)
        } catch (e: ImportException) {
            val cause = e.importError::class.simpleName ?: UNKNOWN
            if (e.importError == ImportError.Network && attempt + 1 < MAX_ATTEMPTS) {
                log("cook_retry cause=$cause attempt=$attempt")
                CookingOutcome.Retry
            } else {
                fail(id, cause)
            }
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            fail(id, UNKNOWN, e::class.simpleName)
        }
    }

    private suspend fun keep(job: CookingJob, draft: ImportDraft): CookingOutcome {
        val recipe = draft.recipe.copy(id = job.id)
        save(recipe)
        jobs.markReady(job.id, recipe.id, draft.analyzedLocally, draft.sourceText.takeIf { draft.analyzedLocally })
        return CookingOutcome.Saved(recipe, draft.imageUrl, job)
    }

    private suspend fun fail(id: UUID, code: String, type: String? = null): CookingOutcome {
        log("cook_failed cause=$code" + (type?.let { " type=$it" } ?: ""))
        jobs.markFailed(id, code)
        return CookingOutcome.Finished
    }

    companion object {
        const val MAX_ATTEMPTS = 4
        private const val UNKNOWN = "Unknown"
    }
}
