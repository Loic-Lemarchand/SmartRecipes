package com.smartrecipes.mobile.household

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.R
import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.domain.community.CommunityCopies
import com.smartrecipes.shared.domain.household.GroupRecipeCard
import com.smartrecipes.shared.domain.household.Household
import com.smartrecipes.shared.domain.household.HouseholdError
import com.smartrecipes.shared.domain.household.HouseholdException
import com.smartrecipes.shared.domain.household.HouseholdKind
import com.smartrecipes.shared.domain.household.HouseholdRepository
import com.smartrecipes.shared.domain.household.InvitationCode
import com.smartrecipes.shared.domain.household.JoinRefusal
import com.smartrecipes.shared.domain.household.JoinResult
import com.smartrecipes.shared.domain.household.SharedRecipe
import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.domain.model.Visibility
import com.smartrecipes.shared.domain.repository.RecipeRepository
import com.smartrecipes.shared.domain.usecase.library.ObserveLibrary
import com.smartrecipes.shared.i18n.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Message d'une erreur du serveur (S28). */
internal fun HouseholdError.message(): UiText = UiText.of(
    when (this) {
        HouseholdError.NETWORK -> R.string.household_error_network
        HouseholdError.ACCOUNT_REQUIRED -> R.string.household_error_account
        HouseholdError.ALREADY_IN_FAMILY -> R.string.household_join_already_in_family
        HouseholdError.NOT_OWNER -> R.string.household_error_not_owner
        HouseholdError.NOT_MEMBER -> R.string.household_error_not_member
        HouseholdError.TOO_MANY_INVITATIONS -> R.string.household_error_too_many_invitations
        HouseholdError.UNKNOWN -> R.string.household_error_unknown
    }
)

internal fun JoinRefusal.message(): UiText = UiText.of(
    when (this) {
        JoinRefusal.INVALID -> R.string.household_join_invalid
        JoinRefusal.EXPIRED -> R.string.household_join_expired
        JoinRefusal.USED -> R.string.household_join_used
        JoinRefusal.FULL -> R.string.household_join_full
        JoinRefusal.ALREADY_MEMBER -> R.string.household_join_already_member
        JoinRefusal.ALREADY_IN_FAMILY -> R.string.household_join_already_in_family
        JoinRefusal.TOO_MANY_ATTEMPTS -> R.string.household_join_too_many
    }
)

/** Code d'invitation à montrer et à partager. */
data class Invitation(val name: String, val kind: HouseholdKind, val code: String)

data class HouseholdsUiState(
    val households: List<Household> = emptyList(),
    val busy: Boolean = false,
    val message: UiText? = null,
    val invitation: Invitation? = null,
    /** Code reçu par un lien, à confirmer. */
    val pendingCode: String? = null
) {
    val family: Household? get() = households.firstOrNull { it.kind == HouseholdKind.FAMILY }
    val groups: List<Household> get() = households.filter { it.kind == HouseholdKind.GROUP }
}

/** « Famille et groupes » (S28) : créer, inviter, rejoindre, quitter. */
@HiltViewModel
class HouseholdsViewModel @Inject constructor(
    private val repository: HouseholdRepository,
    savedState: SavedStateHandle
) : ViewModel() {

    private val ui = MutableStateFlow(
        HouseholdsUiState(pendingCode = savedState.get<String>("code")?.let(InvitationCode::normalize))
    )

    val state: StateFlow<HouseholdsUiState> = combine(repository.observeMine(), ui) { mine, base ->
        base.copy(households = mine)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ui.value)

    fun create(kind: HouseholdKind, name: String) = run {
        repository.create(kind, name)
        ui.update {
            it.copy(
                message = UiText.of(
                    kind.pick(R.string.household_family_created, R.string.household_group_created)
                )
            )
        }
    }

    fun invite(household: Household) = run {
        val code = repository.invite(household.id)
        ui.update { it.copy(invitation = Invitation(household.name, household.kind, code)) }
    }

    fun join(code: String) = run {
        ui.update { it.copy(pendingCode = null) }
        when (val result = repository.join(code)) {
            is JoinResult.Joined -> ui.update {
                it.copy(
                    message = UiText.of(
                        result.kind.pick(R.string.household_joined_family, R.string.household_joined_group)
                    )
                )
            }
            is JoinResult.Refused -> ui.update { it.copy(message = result.reason.message()) }
        }
    }

    fun leave(household: Household, keepCopy: Boolean) = run {
        repository.leave(household.id, keepCopy)
        ui.update { it.copy(message = UiText.of(R.string.household_left, household.name)) }
    }

    fun remove(household: Household, userId: UUID) = run { repository.remove(household.id, userId) }

    fun rename(household: Household, name: String) = run { repository.rename(household.id, name) }

    fun dismissInvitation() = ui.update { it.copy(invitation = null) }

    fun dismissPendingCode() = ui.update { it.copy(pendingCode = null) }

    fun consumeMessage() = ui.update { it.copy(message = null) }

    private fun run(block: suspend () -> Unit) {
        if (ui.value.busy) return
        ui.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                block()
            } catch (e: HouseholdException) {
                ui.update { it.copy(message = e.error.message()) }
            } finally {
                ui.update { it.copy(busy = false) }
            }
        }
    }
}

data class GroupUiState(
    val group: Household? = null,
    val recipes: List<GroupRecipeCard>? = null,
    val library: List<Recipe> = emptyList(),
    val busy: Boolean = false,
    val message: UiText? = null
)

/** Un groupe : ses recettes communes, partager une des siennes, retirer les siennes. */
@HiltViewModel
class GroupViewModel @Inject constructor(
    private val repository: HouseholdRepository,
    observeLibrary: ObserveLibrary,
    savedState: SavedStateHandle
) : ViewModel() {
    private val groupId: UUID = UUID.fromString(checkNotNull(savedState.get<String>("groupId")))
    private val ui = MutableStateFlow(GroupUiState())

    val state: StateFlow<GroupUiState> =
        combine(repository.observeMine(), observeLibrary(), ui) { mine, library, base ->
            base.copy(group = mine.firstOrNull { it.id == groupId }, library = library)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GroupUiState())

    init {
        refresh()
    }

    fun refresh() = run { ui.update { it.copy(recipes = repository.groupRecipes(groupId)) } }

    fun share(recipeId: RecipeId) = run {
        repository.share(groupId, recipeId)
        ui.update { it.copy(recipes = repository.groupRecipes(groupId), message = UiText.of(R.string.group_shared)) }
    }

    fun unshare(recipeId: RecipeId) = run {
        repository.unshare(groupId, recipeId)
        ui.update { it.copy(recipes = repository.groupRecipes(groupId)) }
    }

    fun consumeMessage() = ui.update { it.copy(message = null) }

    private fun run(block: suspend () -> Unit) {
        ui.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                block()
            } catch (e: HouseholdException) {
                ui.update { it.copy(message = e.error.message(), recipes = it.recipes ?: emptyList()) }
            } finally {
                ui.update { it.copy(busy = false) }
            }
        }
    }
}

data class SharedRecipeUiState(
    val loading: Boolean = true,
    val shared: SharedRecipe? = null,
    val copying: Boolean = false,
    /** Copie enregistrée : l'écran ouvre la recette copiée. */
    val copiedId: RecipeId? = null,
    val message: UiText? = null
)

/** Recette d'un autre membre (planning de la famille ou groupe) : lecture et « Copier dans mes recettes ». */
@HiltViewModel
class SharedRecipeViewModel @Inject constructor(
    private val repository: HouseholdRepository,
    private val recipes: RecipeRepository,
    private val currentUser: CurrentUserProvider,
    savedState: SavedStateHandle
) : ViewModel() {
    private val recipeId: UUID = UUID.fromString(checkNotNull(savedState.get<String>("recipeId")))
    private val ui = MutableStateFlow(SharedRecipeUiState())
    val state: StateFlow<SharedRecipeUiState> = ui

    init {
        viewModelScope.launch {
            val shared = try {
                repository.sharedRecipe(recipeId)
            } catch (e: HouseholdException) {
                ui.update { it.copy(message = e.error.message()) }
                null
            }
            ui.update { it.copy(loading = false, shared = shared) }
        }
    }

    fun copy() {
        val shared = ui.value.shared ?: return
        val owner = currentUser.currentUserId() ?: return
        if (ui.value.copying) return
        ui.update { it.copy(copying = true) }
        viewModelScope.launch {
            val copy = SharedRecipes.privateCopy(shared, owner, Instant.now())
            recipes.save(copy)
            ui.update { it.copy(copying = false, copiedId = copy.id) }
        }
    }

    fun consumeMessage() = ui.update { it.copy(message = null) }
}

/** Copie privée d'une recette partagée (« D'après @pseudo »), sous de nouveaux identifiants. */
object SharedRecipes {
    fun privateCopy(shared: SharedRecipe, owner: UUID, now: Instant, newId: () -> UUID = UUID::randomUUID): Recipe {
        val r = shared.recipe
        return r.copy(
            id = newId(),
            ownerId = owner,
            visibility = Visibility.PRIVATE,
            origin = Origin.FORKED,
            forkedFromId = null,
            sourceName = CommunityCopies.attribution(shared.author, r.sourceName),
            imagePath = null,
            thumbPath = null,
            imageCredit = null,
            ingredients = r.ingredients.map { it.copy(id = newId()) },
            steps = r.steps.map { it.copy(id = newId()) },
            cookedCount = 0,
            createdAt = now,
            updatedAt = now
        )
    }
}

/** Code d'un lien d'invitation ouvert (`smartrecipes://join?code=…`), en attente de la navigation. */
object PendingJoin {
    private val _code = MutableStateFlow<String?>(null)
    val code: StateFlow<String?> = _code

    fun request(code: String) {
        InvitationCode.normalize(code)?.let { _code.value = it }
    }

    fun consume() {
        _code.value = null
    }
}
