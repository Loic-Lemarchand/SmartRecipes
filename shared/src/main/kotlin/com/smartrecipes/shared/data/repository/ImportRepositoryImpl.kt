package com.smartrecipes.shared.data.repository

import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.data.local.dao.RecipeDao
import com.smartrecipes.shared.data.mapping.ParsedRecipeMapper
import com.smartrecipes.shared.data.remote.FunctionsDataSource
import com.smartrecipes.shared.data.remote.dto.ParseImageDto
import com.smartrecipes.shared.data.remote.dto.ParseRequestDto
import com.smartrecipes.shared.data.remote.dto.ParseResponseDto
import com.smartrecipes.shared.data.remote.dto.ParsedChoiceDto
import com.smartrecipes.shared.data.remote.dto.RecipeAiRequestDto
import com.smartrecipes.shared.domain.model.ImportDraft
import com.smartrecipes.shared.domain.model.ImportError
import com.smartrecipes.shared.domain.model.ImportException
import com.smartrecipes.shared.domain.model.ImportReading
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.ParsedRecipe
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.RecipeChoice
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.model.UnitSystem
import com.smartrecipes.shared.domain.model.Visibility
import com.smartrecipes.shared.domain.normalization.LocalRecipeTextParser
import com.smartrecipes.shared.domain.normalization.RecipeNormalizer
import com.smartrecipes.shared.domain.normalization.RecipeTextSplitter
import com.smartrecipes.shared.domain.normalization.TagVocabulary
import com.smartrecipes.shared.domain.normalization.TitleSimilarity
import com.smartrecipes.shared.domain.normalization.UrlNormalizer
import com.smartrecipes.shared.domain.repository.ImportRepository
import com.smartrecipes.shared.logging.AppLogger
import java.time.Instant
import java.util.Base64
import java.util.UUID

/**
 * Pipeline d'import (design §10.1, §10.2) : appel de parse-recipe, normalisation sur l'appareil,
 * construction d'une recette IMPORTED/PRIVATE et détection de doublons (même URL normalisée ou
 * titre très proche).
 */
class ImportRepositoryImpl(
    private val functions: FunctionsDataSource,
    private val recipeDao: RecipeDao,
    private val currentUser: CurrentUserProvider,
    private val unitSystem: () -> UnitSystem = { UnitSystem.METRIC },
    private val locale: () -> String = { "fr" },
    private val now: () -> Instant = { Instant.now() },
    private val idProvider: () -> UUID = { UUID.randomUUID() }
) : ImportRepository {

    /**
     * Texte collé : analyse par l'IA, et si elle échoue (indisponible, quota, réseau, réponse
     * invalide…), analyse locale [LocalRecipeTextParser] pour ne jamais bloquer l'import. L'erreur
     * d'origine est relancée si l'analyse locale ne trouve rien non plus. Un message fait de
     * plusieurs liens n'a pas besoin de l'IA.
     */
    override suspend fun parseText(text: String, only: String?): ImportReading {
        if (only == null) RecipeTextSplitter.links(text)?.let { return ImportReading.Several(it, text) }
        return try {
            reading(call(kind = "TEXT", text = text, only = only), only, text)
        } catch (e: ImportException) {
            localFallback(text, only, e)
        }
    }

    private suspend fun localFallback(text: String, only: String?, e: ImportException): ImportReading {
        // L'IA a lu le texte et n'y a pas trouvé de recette : son avis est final. Corrigé le
        // 2026-11-09 : l'analyse locale transformait alors une liste de boulangeries en « recette ».
        if (e.importError == ImportError.Unauthorized || e.importError == ImportError.NoRecipeFound) throw e
        val split = RecipeTextSplitter.split(text)
        if (only == null && split is RecipeTextSplitter.Result.Several) {
            return ImportReading.Several(split.choices, text)
        }
        val unreachable = e.importError is ImportError.AiUnavailable || e.importError is ImportError.AiTimeout ||
            e.importError is ImportError.Network || e.importError is ImportError.QuotaExceeded
        // IA injoignable : tout brouillon vaut mieux que rien. IA joignable mais réponse inutilisable :
        // seulement une analyse locale complète. Jamais plusieurs recettes mélangées en une seule.
        val local = when {
            split != RecipeTextSplitter.Result.Single -> null
            unreachable -> LocalRecipeTextParser.parse(text)
            else -> LocalRecipeTextParser.analyze(text)?.takeIf { it.complete }?.recipe
        } ?: throw e
        AppLogger.warn("import_local_fallback cause=${e.importError::class.simpleName}")
        return ImportReading.One(
            toDraft(local).copy(analyzedLocally = true, aiUnreachable = unreachable, sourceText = text)
        )
    }

    override suspend fun parseTextLocally(text: String, only: String?): ImportReading? {
        when (val split = RecipeTextSplitter.split(text)) {
            RecipeTextSplitter.Result.Unsure -> return null
            is RecipeTextSplitter.Result.Several ->
                return if (only == null) ImportReading.Several(split.choices, text) else null
            RecipeTextSplitter.Result.Single -> Unit
        }
        val analysis = LocalRecipeTextParser.analyze(text)?.takeIf { it.complete } ?: return null
        return ImportReading.One(toDraft(analysis.recipe).copy(analyzedLocally = true, sourceText = text))
    }

    override suspend fun parseTextWithAi(text: String): ImportDraft {
        val dto = call(kind = "TEXT", text = text, multi = false)
        return toDraft(ParsedRecipeMapper.toDomain(dto.recipe ?: throw ImportException(ImportError.NoRecipeFound)))
    }

    override suspend fun parseUrl(url: String, only: String?): ImportReading =
        reading(call(kind = "URL", url = url, only = only), only)

    /**
     * Photos ou captures d'écran : l'IA lit les images elles-mêmes (mise en page, écriture
     * manuscrite, recette sur plusieurs captures). Pas d'analyse locale de repli : sans IA, la
     * cuisson échoue et peut être relancée. Au-delà de [ImageBatches.SIZE] images, elles sont
     * envoyées en plusieurs fois et les lectures rassemblées ([ImageBatches]).
     */
    override suspend fun parseImages(jpegs: List<ByteArray>, only: String?): ImportReading {
        if (jpegs.isEmpty()) throw ImportException(ImportError.InvalidInput)
        val encoder = Base64.getEncoder()
        val parts = jpegs.chunked(ImageBatches.SIZE).mapIndexedNotNull { index, batch ->
            val images = batch.map { ParseImageDto(mime = "image/jpeg", dataBase64 = encoder.encodeToString(it)) }
            val dto = try {
                call(kind = "OCR", images = images, only = only)
            } catch (e: ImportException) {
                // Un lot sans recette (photo du plat, page de garde) n'empêche pas de lire les autres.
                if (e.importError != ImportError.NoRecipeFound || jpegs.size <= ImageBatches.SIZE) throw e
                return@mapIndexedNotNull null
            }
            val first = index * ImageBatches.SIZE
            ImageBatches.Part(
                images = (first until first + batch.size).toList(),
                recipe = dto.recipe?.let(ParsedRecipeMapper::toDomain),
                choices = dto.choices.map(::choice)
            )
        }
        val merged = ImageBatches.merge(parts, single = only != null)
        return when {
            merged.recipe != null -> ImportReading.One(toDraft(merged.recipe, picked = only != null))
            merged.choices.isNotEmpty() -> ImportReading.Several(merged.choices)
            else -> throw ImportException(ImportError.NoRecipeFound)
        }
    }

    private suspend fun call(
        kind: String,
        text: String? = null,
        url: String? = null,
        images: List<ParseImageDto>? = null,
        only: String? = null,
        multi: Boolean = true
    ): ParseResponseDto = functions.parseRecipe(
        ParseRequestDto(
            kind = kind,
            text = text,
            url = url,
            images = images,
            multi = multi,
            only = only,
            locale = locale(),
            unitSystem = unitSystem().name,
            knownTags = knownTags()
        )
    )

    private suspend fun reading(dto: ParseResponseDto, only: String?, sourceText: String? = null): ImportReading {
        dto.recipe?.let { return ImportReading.One(toDraft(ParsedRecipeMapper.toDomain(it), picked = only != null)) }
        if (dto.choices.isEmpty()) throw ImportException(ImportError.NoRecipeFound)
        return ImportReading.Several(dto.choices.map(::choice), sourceText)
    }

    private fun choice(dto: ParsedChoiceDto) = RecipeChoice(dto.title, dto.url, dto.start, dto.end, dto.images)

    /** Recette inventée avec les ingrédients disponibles : enregistrée comme les imports (privée). */
    override suspend fun generateFromIngredients(ingredients: List<String>, servings: Int): ImportDraft {
        if (ingredients.isEmpty()) throw ImportException(ImportError.InvalidInput)
        val response = functions.recipeAi(
            RecipeAiRequestDto(
                action = "generate",
                ingredients = ingredients.take(MAX_GENERATE_INGREDIENTS),
                servings = servings,
                knownTags = knownTags(),
                locale = locale()
            )
        )
        val dto = response.recipe ?: throw ImportException(ImportError.AiInvalidResponse)
        return toDraft(ParsedRecipeMapper.toDomain(dto).copy(sourceName = GENERATED_SOURCE))
    }

    /** [picked] : choisie parmi plusieurs d'une même page ; l'adresse ne prouve alors plus un doublon. */
    private suspend fun toDraft(parsed: ParsedRecipe, picked: Boolean = false): ImportDraft {
        val ownerId = currentUser.currentUserId() ?: throw ImportException(ImportError.Unauthorized)
        val content = RecipeNormalizer.normalize(parsed, unitSystem(), idProvider)
        val recipeId = idProvider()
        val timestamp = now()

        val recipe = Recipe(
            id = recipeId,
            ownerId = ownerId,
            visibility = Visibility.PRIVATE,
            origin = Origin.IMPORTED,
            forkedFromId = null,
            sourceUrl = parsed.sourceUrl,
            sourceName = parsed.sourceName,
            title = content.title,
            description = parsed.description,
            notes = parsed.notes,
            servings = parsed.servings,
            prepTimeMin = parsed.prepTimeMin,
            cookTimeMin = parsed.cookTimeMin,
            totalTimeMin = parsed.totalTimeMin,
            difficulty = parsed.difficulty,
            cuisine = parsed.cuisine,
            imagePath = null,
            thumbPath = null,
            tags = content.tags,
            dietFlags = parsed.dietFlags,
            language = parsed.language,
            ingredients = content.ingredients,
            steps = content.steps,
            cookedCount = 0,
            createdAt = timestamp,
            updatedAt = timestamp
        )

        val duplicate = findDuplicate(parsed.sourceUrl.takeUnless { picked }, content.title)
        return ImportDraft(
            recipe = recipe,
            confidence = parsed.confidence,
            duplicateOfId = duplicate,
            imageUrl = parsed.imageUrl?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
        )
    }

    /**
     * Étiquettes déjà employées dans la bibliothèque, les plus fréquentes d'abord : Gemini les
     * reprend pour que les filtres restent cohérents d'une recette à l'autre.
     */
    private suspend fun knownTags(): List<String> = TagVocabulary.byFrequency(
        recipeDao.observeAllOnce().map { it.tags }
    )

    /** Doublon = même URL source normalisée, sinon titre très proche (Jaro-Winkler ≥ 0,85). */
    private suspend fun findDuplicate(sourceUrl: String?, title: String): RecipeId? {
        val existing = recipeDao.observeAllOnce()
        val normalizedUrl = sourceUrl?.let { UrlNormalizer.normalize(it) }
        if (normalizedUrl != null) {
            existing.firstOrNull { it.sourceUrlNormalized == normalizedUrl }?.let {
                return UUID.fromString(it.id)
            }
        }
        if (title.isNotBlank()) {
            existing.firstOrNull { TitleSimilarity.similarity(it.title, title) >= DUPLICATE_THRESHOLD }
                ?.let { return UUID.fromString(it.id) }
        }
        return null
    }

    companion object {
        const val DUPLICATE_THRESHOLD = 0.85

        /** Limite du serveur (`recipe-ai` « generate »). */
        const val MAX_GENERATE_INGREDIENTS = 80

        /** Source affichée d'une recette inventée par l'IA. */
        val GENERATED_SOURCE: String get() = com.smartrecipes.shared.i18n.ContentDefaults.current.inventedBySmartRecipes
    }
}
