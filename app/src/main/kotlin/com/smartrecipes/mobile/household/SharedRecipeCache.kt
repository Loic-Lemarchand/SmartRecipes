package com.smartrecipes.mobile.household

import com.smartrecipes.shared.domain.household.HouseholdException
import com.smartrecipes.shared.domain.household.HouseholdRepository
import com.smartrecipes.shared.domain.model.Recipe
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Recettes des autres membres de la famille prévues au planning (S28) : lues en ligne une fois par
 * lancement, pour afficher le repas et compter ses ingrédients dans la liste commune.
 */
@Singleton
class SharedRecipeCache @Inject constructor(private val households: HouseholdRepository) {
    private val _recipes = MutableStateFlow<Map<String, Recipe>>(emptyMap())
    val recipes: StateFlow<Map<String, Recipe>> = _recipes.asStateFlow()

    private val tried = mutableSetOf<String>()
    private val lock = Mutex()

    /**
     * Va chercher les recettes [ids] encore inconnues (une seule tentative chacune). Faux si l'une
     * n'a pas pu être demandée (réseau, droits) : on ne sait pas si elle existe.
     */
    suspend fun ensure(ids: Collection<String>): Boolean = lock.withLock {
        var answered = true
        ids.filter { it !in tried }.forEach { id ->
            tried += id
            val recipe = try {
                households.sharedRecipe(UUID.fromString(id))?.recipe
            } catch (ignored: HouseholdException) {
                // Réseau ou droits : on réessaiera au prochain passage.
                tried -= id
                answered = false
                null
            } catch (ignored: IllegalArgumentException) {
                null // Identifiant invalide : rien à chercher.
            }
            recipe?.let { r -> _recipes.update { it + (id to r) } }
        }
        answered
    }
}
