package com.smartrecipes.mobile.safety

import android.content.Context
import com.smartrecipes.shared.domain.community.CategoryRow
import com.smartrecipes.shared.domain.community.CommunityCard
import com.smartrecipes.shared.domain.community.DiscoverFeed
import com.smartrecipes.shared.logging.AppLogger
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.postgrest
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Auteurs masqués par l'utilisateur dans la communauté (règle Google Play sur le contenu des
 * utilisateurs : pouvoir bloquer un utilisateur). Liste propre au téléphone, par pseudo (unique).
 */
@Singleton
class BlockedAuthors @Inject constructor(@ApplicationContext context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _blocked = MutableStateFlow(prefs.getStringSet(KEY, emptySet()).orEmpty().toSet())
    val blocked: StateFlow<Set<String>> = _blocked.asStateFlow()

    fun isBlocked(pseudo: String?): Boolean = pseudo != null && pseudo.lowercase() in _blocked.value

    fun block(pseudo: String) = save(_blocked.value + pseudo.lowercase())

    fun unblockAll() = save(emptySet())

    private fun save(next: Set<String>) {
        _blocked.value = next
        prefs.edit().putStringSet(KEY, next).apply()
    }

    fun filter(cards: List<CommunityCard>): List<CommunityCard> = cards.filterNot { isBlocked(it.authorPseudo) }

    fun filterRows(rows: List<CategoryRow>): List<CategoryRow> =
        rows.map { it.copy(cards = filter(it.cards)) }.filter { it.cards.isNotEmpty() }

    fun filter(feed: DiscoverFeed): DiscoverFeed = feed.copy(
        forYou = filter(feed.forYou),
        popularToday = filter(feed.popularToday),
        popularWeek = filter(feed.popularWeek),
        newest = filter(feed.newest)
    )

    private companion object {
        const val PREFS = "community_blocks"
        const val KEY = "authors"
    }
}

/** Résultat de l'IA signalé par l'utilisateur (règle Google Play sur le contenu généré par l'IA). */
enum class AiResultKind { ILLUSTRATION, RECIPE, ANSWER, FRIDGE }

enum class AiReportReason { OFFENSIVE, DANGEROUS, WRONG, OTHER }

/** Signalement vu par l'administrateur. */
@Serializable
data class AiReport(
    val id: String,
    val kind: String,
    val reason: String,
    val excerpt: String? = null,
    val note: String? = null,
    @kotlinx.serialization.SerialName("created_at") val createdAt: String
)

/**
 * Signalements des résultats de l'IA, acceptation des documents et actions d'administration
 * (`supabase/migrations/20261108000001_release_compliance.sql`).
 */
@Singleton
class SafetyRepository @Inject constructor(private val client: SupabaseClient) {

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun reportAi(kind: AiResultKind, reason: AiReportReason, recipeId: UUID?, excerpt: String?, note: String?) =
        call("report_ai_result") {
            buildJsonObject {
                put("p_kind", kind.name)
                put("p_reason", reason.name)
                put("p_recipe", recipeId?.let { JsonPrimitive(it.toString()) } ?: JsonNull)
                put("p_excerpt", excerpt?.take(EXCERPT_MAX)?.let(::JsonPrimitive) ?: JsonNull)
                put("p_note", note?.let(::JsonPrimitive) ?: JsonNull)
            }
        } != null

    /** Version des conditions ou des règles acceptée (preuve d'acceptation, une ligne par version). */
    suspend fun acceptLegal(document: String, version: Int) {
        call("accept_legal") {
            buildJsonObject {
                put("p_document", document)
                put("p_version", version)
            }
        }
    }

    suspend fun adminAiReports(): List<AiReport>? = call("admin_ai_reports") { null }
        ?.let { runCatching { json.decodeFromString(ListSerializer(AiReport.serializer()), it) }.getOrNull() }

    suspend fun closeAiReport(id: String): Boolean =
        call("admin_close_ai_report") { buildJsonObject { put("p_report", id) } } != null

    /** Suspend (ou rétablit) l'auteur d'une recette publique ; ses recettes sont masquées. */
    suspend fun suspendAuthor(variantId: UUID, suspend: Boolean): Boolean = call("community_admin_suspend") {
        buildJsonObject {
            put("p_variant", variantId.toString())
            put("p_suspend", suspend)
        }
    } != null

    /** Corps de la réponse, ou null en cas d'échec (jamais le message complet en log). */
    private suspend fun call(function: String, params: () -> kotlinx.serialization.json.JsonObject?): String? = try {
        val body = params()
        val result = if (body == null) client.postgrest.rpc(function) else client.postgrest.rpc(function, body)
        result.data
    } catch (e: CancellationException) {
        throw e
    } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
        AppLogger.warn("safety_rpc_failed fn=$function type=${e::class.simpleName}")
        null
    }

    companion object {
        const val TERMS = "terms"
        const val COMMUNITY_RULES = "community_rules"
        private const val EXCERPT_MAX = 2000

        /** Date lisible d'un signalement (« 2026-11-08 14:02 »). */
        fun shortDate(iso: String): String =
            runCatching { Instant.parse(iso).toString().take(16).replace('T', ' ') }.getOrDefault(iso)
    }
}
