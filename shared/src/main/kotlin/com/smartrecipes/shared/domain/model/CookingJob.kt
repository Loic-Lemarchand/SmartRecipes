package com.smartrecipes.shared.domain.model

import java.time.Instant
import java.util.UUID

/**
 * Source d'une recette mise « en cuisson ». [IMAGES] : photos ou captures d'écran, l'entrée de la
 * tâche est alors la liste des fichiers compressés sur l'appareil (un chemin par ligne). [GENERATED] :
 * recette inventée par l'IA avec les ingrédients disponibles (« Mon frigo ») ; l'entrée liste ces
 * ingrédients, un par ligne, après une ligne « personnes: N ».
 */
enum class CookingSource { TEXT, LINK, IMAGES, GENERATED }

/**
 * État d'une cuisson : [COOKING] l'IA analyse ; [READY] recette enregistrée, pas encore annoncée ;
 * [SEEN] annoncée à l'utilisateur ; [FAILED] aucune recette n'a pu être tirée de la source ;
 * [CHOICE] la source contient plusieurs recettes, l'utilisateur doit choisir lesquelles importer.
 */
enum class CookingStatus { COOKING, READY, SEEN, FAILED, CHOICE }

/**
 * Import analysé en arrière-plan (design §10.1, §10.2) : la recette apparaît « en cuisson »
 * dans la bibliothèque puis est enregistrée quand l'analyse se termine. Local à l'appareil.
 */
data class CookingJob(
    val id: UUID,
    val source: CookingSource,
    val input: String,
    val status: CookingStatus,
    /** Code d'échec ([FAILED]) ou [LOCAL_ANALYSIS] (recette tirée par l'analyse locale de repli). */
    val errorCode: String?,
    val recipeId: RecipeId?,
    val createdAt: Instant,
    val updatedAt: Instant,
    /** Seule recette à garder d'une source qui en contient plusieurs (choisie dans le menu). */
    val only: String? = null,
    /** Recettes à proposer ([CookingStatus.CHOICE]). */
    val choices: List<RecipeChoice> = emptyList()
) {
    val analyzedLocally: Boolean get() = errorCode == LOCAL_ANALYSIS

    companion object {
        const val LOCAL_ANALYSIS = "LOCAL"
    }
}

/** Entrée d'une cuisson [CookingSource.GENERATED] : personnes et ingrédients disponibles. */
object GeneratedRecipeInput {
    private const val PEOPLE_PREFIX = "personnes:"
    const val DEFAULT_SERVINGS = 2

    fun encode(servings: Int, ingredients: List<String>): String =
        (listOf("$PEOPLE_PREFIX $servings") + ingredients.map { it.trim() }.filter { it.isNotEmpty() }).joinToString(
            "\n"
        )

    /** (personnes, ingrédients) ; personnes par défaut si la ligne manque ou est illisible. */
    fun decode(input: String): Pair<Int, List<String>> {
        val lines = input.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val people = lines.firstOrNull()?.takeIf { it.startsWith(PEOPLE_PREFIX) }
        val servings = people?.removePrefix(PEOPLE_PREFIX)?.trim()?.toIntOrNull() ?: DEFAULT_SERVINGS
        return servings to (if (people != null) lines.drop(1) else lines)
    }
}
