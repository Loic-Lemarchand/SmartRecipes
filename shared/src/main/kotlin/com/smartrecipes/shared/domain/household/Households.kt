package com.smartrecipes.shared.domain.household

import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.RecipeId
import java.util.UUID
import kotlinx.coroutines.flow.Flow

/**
 * Partage (S28, partage-foyer.md, décisions du 2026-12-07) : gratuit entre comptes.
 * - [HouseholdKind.FAMILY] : une seule par compte ; liste de courses et planning communs.
 * - [HouseholdKind.GROUP] : autant qu'on veut ; recettes communes seulement.
 */
enum class HouseholdKind { FAMILY, GROUP }

data class HouseholdMember(
    val userId: UUID,
    val pseudo: String?,
    val isOwner: Boolean,
    val isMe: Boolean
)

data class Household(
    val id: UUID,
    val kind: HouseholdKind,
    val name: String,
    val members: List<HouseholdMember>
) {
    val iAmOwner: Boolean get() = members.any { it.isMe && it.isOwner }
}

/** Issue d'un code d'invitation saisi ou d'un lien ouvert. */
sealed interface JoinResult {
    data class Joined(val householdId: UUID, val kind: HouseholdKind) : JoinResult
    data class Refused(val reason: JoinRefusal) : JoinResult
}

enum class JoinRefusal { INVALID, EXPIRED, USED, FULL, ALREADY_MEMBER, ALREADY_IN_FAMILY, TOO_MANY_ATTEMPTS }

enum class HouseholdError {
    NETWORK,
    ACCOUNT_REQUIRED,
    ALREADY_IN_FAMILY,
    NOT_OWNER,
    NOT_MEMBER,
    TOO_MANY_INVITATIONS,
    UNKNOWN
}

class HouseholdException(val error: HouseholdError) : Exception(error.name)

/** Recette partagée dans un groupe (lue en ligne, jamais synchronisée). */
data class GroupRecipeCard(
    val recipeId: RecipeId,
    val title: String,
    val totalTimeMin: Int?,
    val servings: Int?,
    val author: String?,
    val mine: Boolean
)

/** Recette d'un autre membre, lisible parce qu'elle est au planning de la famille ou dans un groupe. */
data class SharedRecipe(val recipe: Recipe, val author: String?)

interface HouseholdRepository {
    /** Mes cercles (famille d'abord), avec leurs membres. Vide tant que le sync n'a rien ramené. */
    fun observeMine(): Flow<List<Household>>

    /** Ma famille, ou null. */
    fun observeFamilyId(): Flow<UUID?>

    suspend fun create(kind: HouseholdKind, name: String): UUID

    /** Nouveau code d'invitation (8 caractères, 7 jours, une seule personne). */
    suspend fun invite(householdId: UUID): String

    suspend fun join(code: String): JoinResult

    /** [keepCopy] : garder une copie de la liste et du planning, sinon repartir à vide. */
    suspend fun leave(householdId: UUID, keepCopy: Boolean)

    suspend fun remove(householdId: UUID, userId: UUID)

    suspend fun rename(householdId: UUID, name: String)

    suspend fun groupRecipes(groupId: UUID): List<GroupRecipeCard>

    suspend fun share(groupId: UUID, recipeId: RecipeId)

    suspend fun unshare(groupId: UUID, recipeId: RecipeId)

    /** Recette d'un autre membre, ou null si elle n'est plus partagée. */
    suspend fun sharedRecipe(recipeId: RecipeId): SharedRecipe?
}

/** Code d'invitation : 8 caractères lisibles, affiché « ABCD-EFGH ». */
object InvitationCode {
    private const val LENGTH = 8
    private val ALLOWED = Regex("[ABCDEFGHJKMNPQRSTUVWXYZ2-9]{$LENGTH}")

    /** Lien d'invitation ouvert par l'application. */
    const val LINK_PREFIX = "smartrecipes://join?code="

    /** Code canonique tiré d'une saisie (tirets, espaces, minuscules) ou d'un lien ; null s'il est mal formé. */
    fun normalize(input: String): String? {
        val raw = input.trim().substringAfterLast("code=").substringAfterLast('/')
        val code = raw.uppercase().filter { it.isLetterOrDigit() }
        return code.takeIf { ALLOWED.matches(it) }
    }

    fun display(code: String): String = if (code.length == LENGTH) "${code.take(4)}-${code.drop(4)}" else code

    fun link(code: String): String = LINK_PREFIX + code
}
