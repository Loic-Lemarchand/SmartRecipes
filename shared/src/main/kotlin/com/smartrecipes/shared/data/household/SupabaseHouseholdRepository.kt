package com.smartrecipes.shared.data.household

import com.smartrecipes.shared.data.auth.CurrentUserProvider
import com.smartrecipes.shared.data.local.dao.HouseholdDao
import com.smartrecipes.shared.data.local.dao.ProfileDao
import com.smartrecipes.shared.data.mapping.RecipeMappers
import com.smartrecipes.shared.data.remote.dto.IngredientDto
import com.smartrecipes.shared.data.remote.dto.RecipeDto
import com.smartrecipes.shared.data.remote.dto.StepDto
import com.smartrecipes.shared.data.sync.SyncCoordinator
import com.smartrecipes.shared.domain.household.GroupRecipeCard
import com.smartrecipes.shared.domain.household.Household
import com.smartrecipes.shared.domain.household.HouseholdError
import com.smartrecipes.shared.domain.household.HouseholdException
import com.smartrecipes.shared.domain.household.HouseholdKind
import com.smartrecipes.shared.domain.household.HouseholdMember
import com.smartrecipes.shared.domain.household.HouseholdRepository
import com.smartrecipes.shared.domain.household.InvitationCode
import com.smartrecipes.shared.domain.household.JoinRefusal
import com.smartrecipes.shared.domain.household.JoinResult
import com.smartrecipes.shared.domain.household.SharedRecipe
import com.smartrecipes.shared.domain.model.RecipeId
import com.smartrecipes.shared.logging.AppLogger
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.postgrest
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Familles et groupes (S28) : lecture depuis Room (tables tirées par le sync), changements par les
 * fonctions du serveur, suivis d'un sync pour que la liste et le planning partagés arrivent.
 */
class SupabaseHouseholdRepository(
    private val client: SupabaseClient,
    private val households: HouseholdDao,
    private val profiles: ProfileDao,
    private val currentUser: CurrentUserProvider,
    private val sync: SyncCoordinator
) : HouseholdRepository {

    override fun observeMine(): Flow<List<Household>> = flow {
        val me = currentUser.currentUserId()?.toString()
        if (me == null) {
            emit(emptyList())
            return@flow
        }
        emitAll(
            combine(
                households.observeMine(me),
                households.observeMembersOfMine(me),
                profiles.observeAll()
            ) { circles, members, people ->
                val pseudos = people.associate { it.id to it.username.takeIf(String::isNotBlank) }
                circles.map { h ->
                    Household(
                        id = UUID.fromString(h.id),
                        kind = if (h.kind == "FAMILY") HouseholdKind.FAMILY else HouseholdKind.GROUP,
                        name = h.name,
                        members = members.filter { it.householdId == h.id }.map { m ->
                            HouseholdMember(
                                userId = UUID.fromString(m.userId),
                                pseudo = pseudos[m.userId],
                                isOwner = m.role == "OWNER",
                                isMe = m.userId == me
                            )
                        }
                    )
                }
            }
        )
    }

    override fun observeFamilyId(): Flow<UUID?> {
        val me = currentUser.currentUserId()?.toString() ?: return flowOf(null)
        return households.observeFamilyOf(me).map { it?.let(UUID::fromString) }
    }

    override suspend fun create(kind: HouseholdKind, name: String): UUID {
        val id = text(
            rpc(
                "create_household",
                buildJsonObject {
                    put("p_kind", kind.name)
                    put("p_name", name.trim())
                }
            )
        )
        refresh()
        return UUID.fromString(id)
    }

    override suspend fun invite(householdId: UUID): String =
        text(rpc("create_household_invitation", buildJsonObject { put("p_household", householdId.toString()) }))

    override suspend fun join(code: String): JoinResult {
        val canonical = InvitationCode.normalize(code) ?: return JoinResult.Refused(JoinRefusal.INVALID)
        val body = rpc("accept_household_invitation", buildJsonObject { put("p_code", canonical) })
        val answer = decode(JoinDto.serializer(), body)
        val household = answer.householdId?.let(UUID::fromString)
        val kind = if (answer.kind == "FAMILY") HouseholdKind.FAMILY else HouseholdKind.GROUP
        return when (answer.status) {
            "OK" -> household?.let { JoinResult.Joined(it, kind).also { refresh() } }
                ?: JoinResult.Refused(JoinRefusal.INVALID)
            else -> JoinResult.Refused(
                runCatching { JoinRefusal.valueOf(answer.status) }.getOrDefault(JoinRefusal.INVALID)
            )
        }
    }

    override suspend fun leave(householdId: UUID, keepCopy: Boolean) {
        rpc(
            "leave_household",
            buildJsonObject {
                put("p_household", householdId.toString())
                put("p_keep", keepCopy)
            }
        )
        refresh()
    }

    override suspend fun remove(householdId: UUID, userId: UUID) {
        rpc(
            "remove_household_member",
            buildJsonObject {
                put("p_household", householdId.toString())
                put("p_user", userId.toString())
            }
        )
        refresh()
    }

    override suspend fun rename(householdId: UUID, name: String) {
        rpc(
            "rename_household",
            buildJsonObject {
                put("p_household", householdId.toString())
                put("p_name", name.trim())
            }
        )
        refresh()
    }

    override suspend fun groupRecipes(groupId: UUID): List<GroupRecipeCard> = decode(
        ListSerializer(GroupRecipeDto.serializer()),
        rpc("group_recipes_list", buildJsonObject { put("p_group", groupId.toString()) })
    ).map {
        GroupRecipeCard(
            recipeId = UUID.fromString(it.recipeId),
            title = it.title,
            totalTimeMin = it.totalTime,
            servings = it.servings,
            author = it.author,
            mine = it.mine
        )
    }

    override suspend fun share(groupId: UUID, recipeId: RecipeId) {
        rpc("share_recipe_to_group", groupRecipe(groupId, recipeId))
    }

    override suspend fun unshare(groupId: UUID, recipeId: RecipeId) {
        rpc("unshare_recipe_from_group", groupRecipe(groupId, recipeId))
    }

    override suspend fun sharedRecipe(recipeId: RecipeId): SharedRecipe? {
        val raw = rpc("household_recipe", buildJsonObject { put("p_recipe", recipeId.toString()) })
        val body = JSON.parseToJsonElement(raw)
        if (body !is JsonObject) return null
        return runCatching { toShared(body) }
            .onFailure { AppLogger.warn("household_recipe_undecodable type=${it::class.simpleName}") }
            .getOrNull()
    }

    private fun toShared(body: JsonObject): SharedRecipe {
        val recipeDto = JSON.decodeFromJsonElement(RecipeDto.serializer(), body.getValue("recipe"))
        val recipe = RecipeMappers.dtoToEntity(recipeDto)
        val ingredients = (body["ingredients"] as? JsonArray).orEmpty()
            .map { RecipeMappers.dtoToEntity(JSON.decodeFromJsonElement(IngredientDto.serializer(), it)) }
        val steps = (body["steps"] as? JsonArray).orEmpty()
            .map { RecipeMappers.dtoToEntity(JSON.decodeFromJsonElement(StepDto.serializer(), it)) }
        val author = body["author"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.content
        // Photo : dans le dossier privé de son auteur, illisible pour les autres membres.
        val domain = RecipeMappers.toDomain(recipe, ingredients, steps).copy(imagePath = null, thumbPath = null)
        return SharedRecipe(domain, author)
    }

    private fun groupRecipe(groupId: UUID, recipeId: RecipeId) = buildJsonObject {
        put("p_group", groupId.toString())
        put("p_recipe", recipeId.toString())
    }

    /** Le sync ramène tout de suite le cercle, ses membres, sa liste et son planning. */
    private suspend fun refresh() {
        runCatching { sync.sync() }.onFailure { if (it is CancellationException) throw it }
    }

    /** Appel RPC ; erreurs traduites en [HouseholdException] (jamais le message complet en log). */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun rpc(function: String, parameters: JsonObject): String = try {
        client.postgrest.rpc(function, parameters).data
    } catch (e: CancellationException) {
        throw e
    } catch (e: RestException) {
        val error = errorOf("${e.error} ${e.description.orEmpty()}")
        AppLogger.warn("household_rpc_failed fn=$function http=${e.statusCode} error=$error")
        throw HouseholdException(error)
    } catch (e: Exception) {
        AppLogger.warn("household_rpc_unreachable fn=$function type=${e::class.simpleName}")
        throw HouseholdException(HouseholdError.NETWORK)
    }

    private fun text(body: String): String =
        runCatching { JSON.parseToJsonElement(body).jsonPrimitive.content }.getOrNull()
            ?: throw HouseholdException(HouseholdError.UNKNOWN)

    private fun <T> decode(serializer: kotlinx.serialization.KSerializer<T>, body: String): T =
        runCatching { JSON.decodeFromString(serializer, body) }.getOrNull()
            ?: throw HouseholdException(HouseholdError.UNKNOWN)

    @Serializable
    private data class JoinDto(
        @SerialName("status") val status: String,
        @SerialName("household_id") val householdId: String? = null,
        @SerialName("kind") val kind: String? = null
    )

    @Serializable
    private data class GroupRecipeDto(
        @SerialName("recipe_id") val recipeId: String,
        @SerialName("title") val title: String,
        @SerialName("total_time") val totalTime: Int? = null,
        @SerialName("servings") val servings: Int? = null,
        @SerialName("author") val author: String? = null,
        @SerialName("mine") val mine: Boolean = false,
        @SerialName("image_path") val imagePath: JsonElement? = null
    )

    companion object {
        private val JSON = Json { ignoreUnknownKeys = true }

        /** Erreur métier tirée du message Postgres (`raise exception 'not_owner'`…). */
        fun errorOf(message: String): HouseholdError = when {
            "account_required" in message || "not_authenticated" in message -> HouseholdError.ACCOUNT_REQUIRED
            "already_in_family" in message -> HouseholdError.ALREADY_IN_FAMILY
            "not_owner" in message || "use_leave" in message -> HouseholdError.NOT_OWNER
            "not_member" in message -> HouseholdError.NOT_MEMBER
            "too_many_invitations" in message -> HouseholdError.TOO_MANY_INVITATIONS
            else -> HouseholdError.UNKNOWN
        }
    }
}
