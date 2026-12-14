package com.smartrecipes.shared.data.repository

import com.smartrecipes.shared.data.local.dao.ImportJobDao
import com.smartrecipes.shared.data.local.entity.ImportJobEntity
import com.smartrecipes.shared.domain.model.CookingJob
import com.smartrecipes.shared.domain.model.CookingSource
import com.smartrecipes.shared.domain.model.CookingStatus
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.repository.CookingJobRepository
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Recettes en cuisson dans la table locale `import_jobs` (jamais synchronisée). */
class RoomCookingJobRepository(
    private val dao: ImportJobDao,
    private val now: () -> Long = System::currentTimeMillis
) : CookingJobRepository {

    override fun observeAll(): Flow<List<CookingJob>> =
        dao.observeAll().map { list -> list.mapNotNull { it.toDomain() } }

    override fun observe(id: UUID): Flow<CookingJob?> = dao.observe(id.toString()).map { it?.toDomain() }

    override suspend fun get(id: UUID): CookingJob? = dao.find(id.toString())?.toDomain()

    override suspend fun create(source: CookingSource, input: String): CookingJob {
        val at = now()
        val entity = ImportJobEntity(
            id = UUID.randomUUID().toString(),
            sourceType = source.name,
            status = CookingStatus.COOKING.name,
            inputRef = input,
            errorCode = null,
            resultRecipeId = null,
            createdAt = at,
            updatedAt = at
        )
        dao.upsert(entity)
        return entity.toDomain()!!
    }

    override suspend fun markReady(id: UUID, recipeId: RecipeId, analyzedLocally: Boolean, sourceText: String?) {
        val code = if (analyzedLocally) CookingJob.LOCAL_ANALYSIS else null
        val job = dao.find(id.toString())
        if (job == null || sourceText == null) {
            dao.update(id.toString(), CookingStatus.READY.name, code, recipeId.toString(), now())
            return
        }
        // Texte gardé pour « Améliorer avec l'IA » : il devient l'entrée (les photos sont effacées).
        dao.upsert(
            job.copy(
                sourceType = CookingSource.TEXT.name,
                status = CookingStatus.READY.name,
                inputRef = sourceText,
                errorCode = code,
                resultRecipeId = recipeId.toString(),
                updatedAt = now()
            )
        )
    }

    override fun observeLocalAnalysis(recipeId: RecipeId): Flow<CookingJob?> =
        dao.observeByRecipe(recipeId.toString(), CookingJob.LOCAL_ANALYSIS).map { entity ->
            entity?.toDomain()?.takeIf { it.source == CookingSource.TEXT && it.input.isNotBlank() }
        }

    override suspend fun clearLocalAnalysis(recipeId: RecipeId) =
        dao.clearCode(recipeId.toString(), CookingJob.LOCAL_ANALYSIS, now())

    override suspend fun markFailed(id: UUID, code: String) =
        dao.update(id.toString(), CookingStatus.FAILED.name, code, null, now())

    override suspend fun markSeen(id: UUID) {
        val job = dao.find(id.toString()) ?: return
        if (job.status == CookingStatus.READY.name) {
            dao.update(job.id, CookingStatus.SEEN.name, job.errorCode, job.resultRecipeId, now())
        }
    }

    override suspend fun restart(id: UUID) = dao.update(id.toString(), CookingStatus.COOKING.name, null, null, now())

    override suspend fun delete(id: UUID) = dao.delete(id.toString())

    private fun ImportJobEntity.toDomain(): CookingJob? {
        val source = runCatching { CookingSource.valueOf(sourceType) }.getOrNull() ?: return null
        val state = runCatching { CookingStatus.valueOf(status) }.getOrNull() ?: return null
        return CookingJob(
            id = UUID.fromString(id),
            source = source,
            input = inputRef.orEmpty(),
            status = state,
            errorCode = errorCode,
            recipeId = resultRecipeId?.let(UUID::fromString),
            createdAt = Instant.ofEpochMilli(createdAt),
            updatedAt = Instant.ofEpochMilli(updatedAt)
        )
    }
}
