package com.smartrecipes.mobile.community

import com.smartrecipes.mobile.photos.PhotoResult
import com.smartrecipes.mobile.photos.RecipePhotos
import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.domain.community.CommunityCopies
import com.smartrecipes.shared.domain.community.CommunityError
import com.smartrecipes.shared.domain.community.CommunityException
import com.smartrecipes.shared.domain.community.CommunityRepository
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.repository.RecipeRepository
import com.smartrecipes.shared.logging.AppLogger
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * « Ajouter à mes recettes » (community.md §3.4) : le serveur enregistre l'ajout et le lien avec la
 * copie, la copie privée (`FORKED`, « D'après @pseudo ») est enregistrée et synchronisée comme toute
 * recette, puis la photo publique est recopiée dans le bucket privé en arrière-plan.
 */
@Singleton
class CommunitySaver @Inject constructor(
    private val community: CommunityRepository,
    private val recipes: RecipeRepository,
    private val photos: RecipePhotos,
    private val currentUser: CurrentUserProvider
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Renvoie l'id de la copie privée. Lève [CommunityException]. */
    suspend fun save(variantId: UUID): RecipeId {
        val owner = currentUser.currentUserId() ?: throw CommunityException(CommunityError.Unauthorized)
        val recipeId = UUID.randomUUID()
        val copy = community.save(variantId, recipeId)
        recipes.save(CommunityCopies.toPrivateRecipe(copy, recipeId, owner, Instant.now()))
        copy.imagePath?.let { path ->
            scope.launch {
                val result = photos.setFromUrl(recipeId, community.publicImageUrl(path))
                if (result is PhotoResult.Failed) AppLogger.warn("community_copy_photo_failed")
            }
        }
        return recipeId
    }
}
