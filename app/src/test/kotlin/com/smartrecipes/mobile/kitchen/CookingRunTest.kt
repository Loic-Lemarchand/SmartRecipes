package com.smartrecipes.mobile.kitchen

import com.smartrecipes.shared.domain.model.CookingJob
import com.smartrecipes.shared.domain.model.CookingSource
import com.smartrecipes.shared.domain.model.CookingStatus
import com.smartrecipes.shared.domain.model.ImportDraft
import com.smartrecipes.shared.domain.model.ImportError
import com.smartrecipes.shared.domain.model.ImportException
import com.smartrecipes.shared.domain.model.ImportReading
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.RecipeChoice
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.model.Visibility
import com.smartrecipes.shared.domain.repository.CookingJobRepository
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

private fun job(id: UUID, status: CookingStatus) = CookingJob(
    id = id,
    source = CookingSource.LINK,
    input = "https://exemple.fr/r",
    status = status,
    errorCode = null,
    recipeId = null,
    createdAt = Instant.EPOCH,
    updatedAt = Instant.EPOCH
)

/** Cuisson d'une recette : relances, échecs et doublons. */
class CookingRunTest {

    private class FakeJobs : CookingJobRepository {
        val all = MutableStateFlow<Map<UUID, CookingJob>>(emptyMap())

        fun put(job: CookingJob) = all.value.let { all.value = it + (job.id to job) }

        private fun update(id: UUID, block: (CookingJob) -> CookingJob) {
            all.value[id]?.let { put(block(it)) }
        }

        override fun observeAll(): Flow<List<CookingJob>> = all.map { it.values.toList() }
        override fun observe(id: UUID): Flow<CookingJob?> = all.map { it[id] }
        override suspend fun get(id: UUID): CookingJob? = all.value[id]
        override suspend fun create(source: CookingSource, input: String, only: String?): CookingJob =
            job(UUID.randomUUID(), CookingStatus.COOKING).also(::put)
        override suspend fun markReady(id: UUID, recipeId: RecipeId, analyzedLocally: Boolean, sourceText: String?) =
            update(id) { job ->
                job.copy(
                    status = CookingStatus.READY,
                    recipeId = recipeId,
                    errorCode = CookingJob.LOCAL_ANALYSIS.takeIf { analyzedLocally },
                    source = if (sourceText != null) CookingSource.TEXT else job.source,
                    input = sourceText ?: job.input
                )
            }
        override fun observeLocalAnalysis(recipeId: RecipeId): Flow<CookingJob?> =
            all.map { jobs -> jobs.values.firstOrNull { it.recipeId == recipeId && it.analyzedLocally } }
        override suspend fun clearLocalAnalysis(recipeId: RecipeId) {
            all.value.values.filter { it.recipeId == recipeId }.forEach { put(it.copy(errorCode = null)) }
        }
        override suspend fun markChoice(id: UUID, choices: List<RecipeChoice>, sourceText: String?) = update(id) {
            it.copy(
                status = CookingStatus.CHOICE,
                choices = choices,
                source = if (sourceText != null) CookingSource.TEXT else it.source,
                input = sourceText ?: it.input
            )
        }
        override suspend fun markFailed(id: UUID, code: String) =
            update(id) { it.copy(status = CookingStatus.FAILED, errorCode = code) }
        override suspend fun markSeen(id: UUID) = update(id) { it.copy(status = CookingStatus.SEEN) }
        override suspend fun restart(id: UUID) =
            update(id) { it.copy(status = CookingStatus.COOKING, errorCode = null) }
        override suspend fun delete(id: UUID) {
            all.value = all.value - id
        }
    }

    private fun draft() = ImportDraft(
        recipe = Recipe(
            id = UUID.randomUUID(), ownerId = UUID.randomUUID(), visibility = Visibility.PRIVATE,
            origin = Origin.IMPORTED, forkedFromId = null, sourceUrl = null, sourceName = null, title = "Tarte",
            description = null, servings = 4, prepTimeMin = null, cookTimeMin = null, totalTimeMin = null,
            difficulty = null, cuisine = null, imagePath = null, thumbPath = null, tags = emptyList(),
            dietFlags = emptySet(), language = "fr", ingredients = emptyList(), steps = emptyList(), cookedCount = 0,
            createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH
        ),
        confidence = 1.0,
        duplicateOfId = null,
        imageUrl = "https://exemple.fr/photo.jpg"
    )

    private fun one() = ImportReading.One(draft())

    private val jobs = FakeJobs()
    private val saved = mutableListOf<Recipe>()
    private val run = CookingRun(jobs, save = { saved += it })
    private val id = UUID.randomUUID()

    @Test
    fun `recette enregistree sous l'identifiant de la tache, tache prete`() = runTest {
        jobs.put(job(id, CookingStatus.COOKING))
        val outcome = run.attempt(id, 0) { one() }
        assertTrue(outcome is CookingOutcome.Saved)
        assertEquals(id, saved.single().id)
        assertEquals(CookingStatus.READY, jobs.get(id)?.status)
        assertEquals(id, jobs.get(id)?.recipeId)
        assertEquals("https://exemple.fr/photo.jpg", (outcome as CookingOutcome.Saved).imageUrl)
    }

    @Test
    fun `analyse locale de photos - texte garde pour l'IA, photos d'origine rendues pour effacement`() = runTest {
        val photos = job(id, CookingStatus.COOKING).copy(source = CookingSource.IMAGES, input = "a.jpg\nb.jpg")
        jobs.put(photos)
        val outcome = run.attempt(id, 0) {
            ImportReading.One(draft().copy(analyzedLocally = true, sourceText = "Tarte\nIngrédients…"))
        }

        val ready = jobs.get(id)!!
        assertTrue(ready.analyzedLocally)
        assertEquals(CookingSource.TEXT, ready.source)
        assertEquals("Tarte\nIngrédients…", ready.input)
        assertEquals("a.jpg\nb.jpg", (outcome as CookingOutcome.Saved).job.input, "photos à effacer")
        assertEquals(ready, jobs.observeLocalAnalysis(id).first())
    }

    @Test
    fun `tache relancee apres coup - rien n'est refait, pas de doublon`() = runTest {
        jobs.put(job(id, CookingStatus.COOKING))
        run.attempt(id, 0) { one() }
        // Le système relance la tâche (interrompue pendant la photo) : déjà prête.
        val again = run.attempt(id, 1) { one() }
        assertEquals(CookingOutcome.Finished, again)
        assertEquals(1, saved.size)
        assertEquals(CookingStatus.READY, jobs.get(id)?.status)
    }

    @Test
    fun `nouvelle analyse de la meme tache - meme recette ecrasee`() = runTest {
        jobs.put(job(id, CookingStatus.COOKING))
        run.attempt(id, 0) { one() }
        jobs.restart(id)
        run.attempt(id, 0) { one() }
        assertEquals(2, saved.size)
        assertEquals(setOf(id), saved.map { it.id }.toSet())
    }

    @Test
    fun `coupure reseau - nouvelle tentative, puis ratee au dernier essai`() = runTest {
        jobs.put(job(id, CookingStatus.COOKING))
        val network: suspend (CookingJob) -> ImportReading = { throw ImportException(ImportError.Network) }
        assertEquals(CookingOutcome.Retry, run.attempt(id, 0, network))
        assertEquals(CookingStatus.COOKING, jobs.get(id)?.status)
        assertEquals(CookingOutcome.Finished, run.attempt(id, CookingRun.MAX_ATTEMPTS - 1, network))
        assertEquals(CookingStatus.FAILED, jobs.get(id)?.status)
        assertEquals("Network", jobs.get(id)?.errorCode)
    }

    @Test
    fun `aucune recette trouvee ou images disparues - ratee tout de suite`() = runTest {
        jobs.put(job(id, CookingStatus.COOKING))
        run.attempt(id, 0) { throw ImportException(ImportError.NoRecipeFound) }
        assertEquals("NoRecipeFound", jobs.get(id)?.errorCode)

        val other = UUID.randomUUID()
        jobs.put(job(other, CookingStatus.COOKING))
        run.attempt(other, 0) { throw CookingFailure(IMAGES_MISSING) }
        assertEquals(IMAGES_MISSING, jobs.get(other)?.errorCode)
        assertTrue(saved.isEmpty())
    }

    @Test
    fun `plusieurs recettes - rien d'enregistre, la tache attend le choix`() = runTest {
        jobs.put(job(id, CookingStatus.COOKING).copy(source = CookingSource.IMAGES, input = "a.jpg"))
        val choices = listOf(RecipeChoice("Tarte", start = 0, end = 5), RecipeChoice("Flan", start = 6, end = 10))
        val outcome = run.attempt(id, 0) { ImportReading.Several(choices, sourceText = "Tarte\nFlan") }

        assertTrue(outcome is CookingOutcome.ToChoose && outcome.count == 2 && outcome.readAsText)
        assertTrue(saved.isEmpty())
        val waiting = jobs.get(id)!!
        assertEquals(CookingStatus.CHOICE, waiting.status)
        assertEquals(listOf("Tarte", "Flan"), waiting.choices.map { it.passage(waiting.input) })
        // Relance du système pendant l'attente : le choix n'est pas perdu.
        assertEquals(CookingOutcome.Finished, run.attempt(id, 1) { one() })
    }

    @Test
    fun `tache supprimee - rien a faire`() = runTest {
        assertEquals(CookingOutcome.Finished, run.attempt(id, 0) { one() })
        assertTrue(saved.isEmpty())
    }
}
