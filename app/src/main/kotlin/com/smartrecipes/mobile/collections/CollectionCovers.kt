package com.smartrecipes.mobile.collections

import com.smartrecipes.shared.domain.model.CollectionId
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.RecipeId
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Couverture d'une collection (demande du 2026-12-08) : les photos des [MAX] recettes les plus
 * cuisinées de la collection qui en ont une. Le choix est refait à chaque lancement de l'application
 * puis gardé tant qu'elle tourne (les vignettes ne bougent pas pendant qu'on cuisine). Il est refait
 * avant si une recette choisie quitte la collection (ou perd sa photo), ou si une nouvelle photo peut
 * compléter une couverture de moins de [MAX] images.
 */
@Singleton
class CollectionCovers @Inject constructor() {

    private val chosen = ConcurrentHashMap<CollectionId, List<RecipeId>>()

    /** Recettes de couverture de [collection] parmi [recipes] (ses recettes actuelles), dans l'ordre. */
    fun pick(collection: CollectionId, recipes: List<Recipe>): List<Recipe> {
        val withImage = recipes.filter { it.coverPath() != null }
        val byId = withImage.associateBy { it.id }
        chosen[collection]?.let { ids ->
            val kept = ids.mapNotNull { byId[it] }
            val complete = ids.size == MAX || withImage.size == ids.size
            if (kept.size == ids.size && complete) return kept
        }
        val fresh = mostCooked(withImage)
        chosen[collection] = fresh.map { it.id }
        return fresh
    }

    companion object {
        const val MAX = 4

        /** Les plus cuisinées d'abord, puis les plus récemment modifiées ; [MAX] au plus. */
        internal fun mostCooked(recipes: List<Recipe>): List<Recipe> = recipes
            .sortedWith(compareByDescending<Recipe> { it.cookedCount }.thenByDescending { it.updatedAt })
            .take(MAX)
    }
}

/** Image affichée en couverture : la miniature si elle existe, sinon la photo. */
internal fun Recipe.coverPath(): String? = (thumbPath ?: imagePath)?.takeIf { it.isNotBlank() }
