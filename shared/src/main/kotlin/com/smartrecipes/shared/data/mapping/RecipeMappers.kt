package com.smartrecipes.shared.data.mapping

import com.smartrecipes.shared.data.local.entity.IngredientEntity
import com.smartrecipes.shared.data.local.entity.RecipeEntity
import com.smartrecipes.shared.data.local.entity.StepEntity
import com.smartrecipes.shared.data.remote.dto.IngredientDto
import com.smartrecipes.shared.data.remote.dto.RecipeDto
import com.smartrecipes.shared.data.remote.dto.StepDto
import com.smartrecipes.shared.domain.model.DietFlag
import com.smartrecipes.shared.domain.model.Difficulty
import com.smartrecipes.shared.domain.model.ImageCredit
import com.smartrecipes.shared.domain.model.Ingredient
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.Step
import com.smartrecipes.shared.domain.model.UnitCode
import com.smartrecipes.shared.domain.model.Visibility
import com.smartrecipes.shared.domain.normalization.IngredientNameNormalizer
import com.smartrecipes.shared.domain.normalization.UnitCatalog
import java.util.UUID

/** Mappers Recipe/Ingredient/Step entre entités Room, DTO Supabase et modèles de domaine (§4.1). */
object RecipeMappers {

    /** Longueur maximale de la colonne `unit` (contrainte serveur). */
    private const val MAX_UNIT_LENGTH = 20

    // --- Entité Room → Domaine ---
    fun toDomain(recipe: RecipeEntity, ingredients: List<IngredientEntity>, steps: List<StepEntity>): Recipe = Recipe(
        id = UUID.fromString(recipe.id),
        ownerId = UUID.fromString(recipe.ownerId),
        visibility = Visibility.valueOf(recipe.visibility),
        origin = Origin.valueOf(recipe.origin),
        forkedFromId = recipe.forkedFromId?.let(UUID::fromString),
        sourceUrl = recipe.sourceUrl,
        sourceName = recipe.sourceName,
        title = recipe.title,
        description = recipe.description,
        notes = recipe.notes,
        servings = recipe.servings,
        prepTimeMin = recipe.prepTimeMin,
        cookTimeMin = recipe.cookTimeMin,
        totalTimeMin = recipe.totalTimeMin,
        difficulty = recipe.difficulty?.let { Difficulty.valueOf(it) },
        cuisine = recipe.cuisine,
        imagePath = recipe.imagePath,
        thumbPath = recipe.thumbPath,
        imageCredit = ImageCredit.decode(recipe.imageCredit),
        tags = recipe.tags,
        dietFlags = recipe.dietFlags.mapNotNull { runCatching { DietFlag.valueOf(it) }.getOrNull() }.toSet(),
        language = recipe.language,
        ingredients = ingredients.sortedBy { it.position }.map(::ingredientFromEntity),
        steps = steps.sortedBy { it.position }.map(::stepToDomain),
        cookedCount = recipe.cookedCount,
        createdAt = TimeMapping.millisToInstant(recipe.createdAt),
        updatedAt = TimeMapping.millisToInstant(recipe.updatedAt)
    )

    /**
     * La colonne `unit` porte un [UnitCode] ou une unité libre (« pots »). Les anciennes lignes dont
     * l'unité libre était rangée dans la note (« farine, pots ») sont réparées à la lecture.
     */
    fun ingredientFromEntity(e: IngredientEntity): Ingredient {
        val code = e.unit?.let { runCatching { UnitCode.valueOf(it) }.getOrNull() }
        val storedCustom = e.unit?.takeIf { code == null && it.isNotBlank() }
        val legacyCustom = e.note?.takeIf { code == null && storedCustom == null && e.quantity != null }
            ?.takeIf { UnitCatalog.isCustomUnit(it) }
        return Ingredient(
            id = UUID.fromString(e.id),
            position = e.position,
            group = e.group,
            quantity = e.quantity,
            quantityMax = e.quantityMax,
            unit = code,
            name = e.name,
            note = if (legacyCustom != null) null else e.note,
            originalText = e.originalText,
            normalizedName = e.normalizedName?.let(IngredientNameNormalizer::repair),
            customUnit = storedCustom ?: legacyCustom?.trim()
        )
    }

    private fun stepToDomain(e: StepEntity): Step = Step(
        id = UUID.fromString(e.id),
        position = e.position,
        text = e.text,
        timerSeconds = e.timerSeconds
    )

    // --- Domaine → Entité Room (updated_at posé par LocalWriter, non ici) ---
    fun toEntity(recipe: Recipe, updatedAtMillis: Long, deletedAtMillis: Long? = null): RecipeEntity = RecipeEntity(
        id = recipe.id.toString(),
        ownerId = recipe.ownerId.toString(),
        visibility = recipe.visibility.name,
        origin = recipe.origin.name,
        forkedFromId = recipe.forkedFromId?.toString(),
        sourceUrl = recipe.sourceUrl,
        sourceUrlNormalized = null,
        sourceName = recipe.sourceName,
        title = recipe.title,
        description = recipe.description,
        notes = recipe.notes,
        servings = recipe.servings,
        prepTimeMin = recipe.prepTimeMin,
        cookTimeMin = recipe.cookTimeMin,
        totalTimeMin = recipe.totalTimeMin,
        difficulty = recipe.difficulty?.name,
        cuisine = recipe.cuisine,
        imagePath = recipe.imagePath,
        thumbPath = recipe.thumbPath,
        imageCredit = recipe.imageCredit?.encode(),
        tags = recipe.tags,
        dietFlags = recipe.dietFlags.map { it.name },
        language = recipe.language,
        cookedCount = recipe.cookedCount,
        createdAt = TimeMapping.instantToMillis(recipe.createdAt),
        updatedAt = updatedAtMillis,
        deletedAt = deletedAtMillis
    )

    fun toEntity(ingredient: Ingredient, recipe: Recipe, updatedAtMillis: Long): IngredientEntity = IngredientEntity(
        id = ingredient.id.toString(),
        recipeId = recipe.id.toString(),
        ownerId = recipe.ownerId.toString(),
        position = ingredient.position,
        group = ingredient.group,
        quantity = ingredient.quantity,
        quantityMax = ingredient.quantityMax,
        unit = ingredient.unit?.name ?: ingredient.customUnit?.take(MAX_UNIT_LENGTH),
        name = ingredient.name,
        normalizedName = ingredient.normalizedName,
        note = ingredient.note,
        originalText = ingredient.originalText,
        updatedAt = updatedAtMillis,
        deletedAt = null
    )

    fun toEntity(step: Step, recipe: Recipe, updatedAtMillis: Long): StepEntity = StepEntity(
        id = step.id.toString(),
        recipeId = recipe.id.toString(),
        ownerId = recipe.ownerId.toString(),
        position = step.position,
        text = step.text,
        timerSeconds = step.timerSeconds,
        updatedAt = updatedAtMillis,
        deletedAt = null
    )

    // --- Entité Room → DTO Supabase (payload UPSERT de la file, §7.2) ---
    fun toDto(e: IngredientEntity, createdAtMillis: Long): IngredientDto = IngredientDto(
        id = e.id,
        recipeId = e.recipeId,
        ownerId = e.ownerId,
        position = e.position,
        groupName = e.group,
        quantity = e.quantity,
        quantityMax = e.quantityMax,
        unit = e.unit,
        name = e.name,
        normalizedName = e.normalizedName.orEmpty(),
        note = e.note,
        originalText = e.originalText,
        createdAt = TimeMapping.millisToIso(createdAtMillis),
        updatedAt = TimeMapping.millisToIso(e.updatedAt)
    )

    fun toDto(e: StepEntity, createdAtMillis: Long): StepDto = StepDto(
        id = e.id,
        recipeId = e.recipeId,
        ownerId = e.ownerId,
        position = e.position,
        text = e.text,
        timerSeconds = e.timerSeconds,
        createdAt = TimeMapping.millisToIso(createdAtMillis),
        updatedAt = TimeMapping.millisToIso(e.updatedAt)
    )

    // --- DTO Supabase → Entité Room (synced_at ignoré ici : géré par le curseur) ---
    fun dtoToEntity(dto: RecipeDto): RecipeEntity = RecipeEntity(
        id = dto.id,
        ownerId = dto.ownerId,
        visibility = dto.visibility,
        origin = dto.origin,
        forkedFromId = dto.forkedFromId,
        sourceUrl = dto.sourceUrl,
        sourceUrlNormalized = dto.sourceUrlNormalized,
        sourceName = dto.sourceName,
        title = dto.title,
        description = dto.description,
        notes = dto.notes,
        servings = dto.servings,
        prepTimeMin = dto.prepTime,
        cookTimeMin = dto.cookTime,
        totalTimeMin = dto.totalTime,
        difficulty = dto.difficulty,
        cuisine = dto.cuisine,
        imagePath = dto.imagePath,
        thumbPath = dto.thumbPath,
        imageCredit = dto.imageCredit,
        tags = dto.tags,
        dietFlags = dto.dietFlags,
        language = dto.language,
        cookedCount = dto.cookedCount,
        createdAt = TimeMapping.isoToMillis(dto.createdAt),
        updatedAt = TimeMapping.isoToMillis(dto.updatedAt),
        deletedAt = TimeMapping.isoToMillisOrNull(dto.deletedAt)
    )

    fun dtoToEntity(dto: IngredientDto): IngredientEntity = IngredientEntity(
        id = dto.id,
        recipeId = dto.recipeId,
        ownerId = dto.ownerId,
        position = dto.position,
        group = dto.groupName,
        quantity = dto.quantity,
        quantityMax = dto.quantityMax,
        unit = dto.unit,
        name = dto.name,
        normalizedName = dto.normalizedName,
        note = dto.note,
        originalText = dto.originalText,
        updatedAt = TimeMapping.isoToMillis(dto.updatedAt),
        deletedAt = TimeMapping.isoToMillisOrNull(dto.deletedAt)
    )

    fun dtoToEntity(dto: StepDto): StepEntity = StepEntity(
        id = dto.id,
        recipeId = dto.recipeId,
        ownerId = dto.ownerId,
        position = dto.position,
        text = dto.text,
        timerSeconds = dto.timerSeconds,
        updatedAt = TimeMapping.isoToMillis(dto.updatedAt),
        deletedAt = TimeMapping.isoToMillisOrNull(dto.deletedAt)
    )
}
