package com.smartrecipes.shared.data.repository

import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.data.local.dao.RecipeDao
import com.smartrecipes.shared.data.mapping.ParsedRecipeMapper
import com.smartrecipes.shared.data.remote.FunctionsDataSource
import com.smartrecipes.shared.data.remote.dto.ParseImageDto
import com.smartrecipes.shared.data.remote.dto.ParseRequestDto
import com.smartrecipes.shared.data.remote.dto.RecipeAiRequestDto
import com.smartrecipes.shared.domain.model.ImportDraft
import com.smartrecipes.shared.domain.model.ImportError
import com.smartrecipes.shared.domain.model.ImportException
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.ParsedRecipe
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.model.UnitSystem
import com.smartrecipes.shared.domain.model.Visibility
import com.smartrecipes.shared.domain.normalization.LocalRecipeTextParser
import com.smartrecipes.shared.domain.normalization.RecipeNormalizer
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
     * d'origine est relancée si l'analyse locale ne trouve rien non plus.
     */
    override suspend fun parseText(text: String): ImportDraft = try {
        parseTextWithAi(text)
    } catch (e: ImportException) {
        // L'IA a lu le texte et n'y a pas trouvé de recette : son avis est final. Corrigé le
        // 2026-11-09 : l'analyse locale transformait alors une liste de boulangeries en « recette ».
        if (e.importError == ImportError.Unauthorized || e.importError == ImportError.NoRecipeFound) throw e
        val unreachable = e.importError is ImportError.AiUnavailable || e.importError is ImportError.AiTimeout ||
            e.importError is ImportError.Network || e.importError is ImportError.QuotaExceeded
        // IA injoignable : tout brouillon vaut mieux que rien. IA joignable mais réponse inutilisable :
        // seulement une analyse locale complète.
        val local = if (unreachable) {
            LocalRecipeTextParser.parse(text)
        } else {
            LocalRecipeTextParser.analyze(text)?.takeIf { it.complete }?.recipe
        } ?: throw e
        AppLogger.warn("import_local_fallback cause=${e.importError::class.simpleName}")
        toDraft(local).copy(analyzedLocally = true, aiUnreachable = unreachable, sourceText = text)
    }

    override suspend fun parseTextLocally(text: String): ImportDraft? {
        val analysis = LocalRecipeTextParser.analyze(text)?.takeIf { it.complete } ?: return null
        return toDraft(analysis.recipe).copy(analyzedLocally = true, sourceText = text)
    }

    override suspend fun parseTextWithAi(text: String): ImportDraft {
        val dto = functions.parseRecipe(
            ParseRequestDto(
                kind = "TEXT",
                text = text,
                locale = locale(),
                unitSystem = unitSystem().name,
                knownTags = knownTags()
            )
        )
        return toDraft(ParsedRecipeMapper.toDomain(dto.recipe))
    }

    override suspend fun parseUrl(url: String): ImportDraft {
        val dto = functions.parseRecipe(
            ParseRequestDto(
                kind = "URL",
                url = url,
                locale = locale(),
                unitSystem = unitSystem().name,
                knownTags = knownTags()
            )
        )
        return toDraft(ParsedRecipeMapper.toDomain(dto.recipe))
    }

    /**
     * Photos ou captures d'écran : l'IA lit les images elles-mêmes (mise en page, écriture
     * manuscrite, recette sur plusieurs captures). Pas d'analyse locale de repli : sans IA, la
     * cuisson échoue et peut être relancée.
     */
    override suspend fun parseImages(jpegs: List<ByteArray>): ImportDraft {
        if (jpegs.isEmpty()) throw ImportException(ImportError.InvalidInput)
        val encoder = Base64.getEncoder()
        val images = jpegs.map { ParseImageDto(mime = "image/jpeg", dataBase64 = encoder.encodeToString(it)) }
        val dto = functions.parseRecipe(
            ParseRequestDto(
                kind = "OCR",
                images = images,
                locale = locale(),
                unitSystem = unitSystem().name,
                knownTags = knownTags()
            )
        )
        return toDraft(ParsedRecipeMapper.toDomain(dto.recipe))
    }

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

    private suspend fun toDraft(parsed: ParsedRecipe): ImportDraft {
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

        val duplicate = findDuplicate(parsed.sourceUrl, content.title)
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
