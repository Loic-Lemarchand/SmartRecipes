package com.smartrecipes.shared.data.remote

import com.smartrecipes.shared.data.remote.dto.FunctionErrorDto
import com.smartrecipes.shared.data.remote.dto.ParseRequestDto
import com.smartrecipes.shared.data.remote.dto.ParseResponseDto
import com.smartrecipes.shared.data.remote.dto.RecipeAiRequestDto
import com.smartrecipes.shared.data.remote.dto.RecipeAiResponseDto
import com.smartrecipes.shared.data.remote.dto.SuggestRequestDto
import com.smartrecipes.shared.data.remote.dto.SuggestResponseDto
import com.smartrecipes.shared.data.remote.dto.TidyRequestDto
import com.smartrecipes.shared.data.remote.dto.TidyResponseDto
import com.smartrecipes.shared.domain.ai.AiQuotaMeter
import com.smartrecipes.shared.domain.model.ImportError
import com.smartrecipes.shared.domain.model.ImportException
import com.smartrecipes.shared.logging.AppLogger
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.functions.functions
import io.github.jan.supabase.storage.storage
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import kotlin.time.Duration.Companion.hours
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/** Résultat brut d'un appel d'Edge Function, sans exception (design §6.1). */
sealed interface FunctionCallResult {
    /** Réponse 2xx : corps JSON brut. */
    data class Ok(val body: String) : FunctionCallResult

    /** Réponse d'erreur : statut HTTP et corps normalisé `{error, retryable, retry_after_s?}` s'il est lisible. */
    data class Failed(val status: Int, val error: FunctionErrorDto?) : FunctionCallResult

    /** Pas de réponse (réseau, délai dépassé). */
    data object Network : FunctionCallResult
}

/** Appel des Edge Functions (parse-recipe, create-device-session…), design §6. */
class FunctionsDataSource(
    private val client: SupabaseClient,
    private val json: Json = FUNCTIONS_JSON,
    /** Quota d'IA du jour vu par l'appareil (limites gratuites affichées avant d'être atteintes). */
    private val quota: AiQuotaMeter? = null
) {

    companion object {
        private const val HTTP_UNAUTHORIZED = 401

        /**
         * Les valeurs par défaut sont envoyées (`locale`, `unit_system`), mais jamais les champs
         * nuls : le schéma zod des fonctions accepte un champ ABSENT (`.optional()`), pas `null`.
         * Un `"url": null` faisait rejeter tout import texte en `INVALID_INPUT`.
         */
        val FUNCTIONS_JSON: Json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            explicitNulls = false
        }
    }

    /**
     * Invoque [functionName] avec un corps JSON. supabase-kt lève [RestException] sur une réponse
     * non 2xx : elle est convertie en [FunctionCallResult.Failed] ; toute autre erreur en
     * [FunctionCallResult.Network]. Le corps n'est jamais journalisé (codes, token_hash).
     */
    @Suppress("TooGenericExceptionCaught")
    suspend fun call(functionName: String, body: JsonObject): FunctionCallResult = try {
        val response = client.functions.invoke(
            function = functionName,
            body = body,
            headers = Headers.build { append(HttpHeaders.ContentType, "application/json") }
        )
        FunctionCallResult.Ok(response.bodyAsText())
    } catch (e: CancellationException) {
        throw e
    } catch (e: RestException) {
        FunctionCallResult.Failed(e.statusCode, decodeError(e.error))
    } catch (e: Exception) {
        AppLogger.warn("edge_function_unreachable", e)
        FunctionCallResult.Network
    }

    private fun decodeError(text: String): FunctionErrorDto? = decodeOrNull(FunctionErrorDto.serializer(), text)

    private fun <T> decodeOrNull(serializer: KSerializer<T>, text: String): T? =
        runCatching { json.decodeFromString(serializer, text) }.getOrNull()

    /**
     * Appelle `parse-recipe` et décode la réponse. En cas d'erreur (corps normalisé ou réseau),
     * lève [ImportException] portant l'[ImportError] mappé (design §6.2).
     */
    suspend fun parseRecipe(request: ParseRequestDto): ParseResponseDto {
        val body = json.encodeToJsonElement(ParseRequestDto.serializer(), request).jsonObject
        val error = when (val result = call("parse-recipe", body)) {
            is FunctionCallResult.Ok -> {
                val decoded = runCatching { json.decodeFromString(ParseResponseDto.serializer(), result.body) }
                decoded.onSuccess {
                    AppLogger.info("parse_recipe_ok trace=${it.diagnostics}")
                    it.quota?.let { q -> quota?.onCounted(q.used, q.limit) }
                }
                // Type d'erreur seul : son message citerait le contenu de la recette.
                decoded.onFailure { AppLogger.warn("parse_recipe_undecodable type=${it::class.simpleName}") }
                return decoded.getOrNull() ?: throw ImportException(ImportError.AiInvalidResponse)
            }
            is FunctionCallResult.Failed -> {
                // Codes seuls (le `hint` serveur ne contient ni texte ni secret).
                AppLogger.warn(
                    "parse_recipe_failed http=${result.status} code=${result.error?.error} hint=${result.error?.hint}"
                )
                result.error?.let { ImportErrorMapper.map(it.error, it.hint, it.retryAfterS) } ?: ImportError.Unknown
            }
            FunctionCallResult.Network -> ImportError.Network
        }
        if (error is ImportError.QuotaExceeded) quota?.onExceeded()
        throw ImportException(error)
    }

    /**
     * Appelle `recipe-ai` (mode IA avancée). En cas d'erreur, lève [ImportException] portant
     * l'[ImportError] mappé (mêmes codes que parse-recipe). Seuls des codes sont journalisés.
     */
    suspend fun recipeAi(request: RecipeAiRequestDto): RecipeAiResponseDto {
        val body = json.encodeToJsonElement(RecipeAiRequestDto.serializer(), request).jsonObject
        val error = when (val result = call("recipe-ai", body)) {
            is FunctionCallResult.Ok -> {
                val decoded = runCatching { json.decodeFromString(RecipeAiResponseDto.serializer(), result.body) }
                decoded.onSuccess {
                    AppLogger.info("recipe_ai_ok action=${it.action} trace=${it.diagnostics}")
                    quota?.onCall()
                }
                decoded.onFailure { AppLogger.warn("recipe_ai_undecodable type=${it::class.simpleName}") }
                return decoded.getOrNull() ?: throw ImportException(ImportError.AiInvalidResponse)
            }
            is FunctionCallResult.Failed -> {
                AppLogger.warn(
                    "recipe_ai_failed action=${request.action} http=${result.status} " +
                        "code=${result.error?.error} hint=${result.error?.hint}"
                )
                result.error?.let { ImportErrorMapper.map(it.error, it.hint, it.retryAfterS) } ?: ImportError.Unknown
            }
            FunctionCallResult.Network -> ImportError.Network
        }
        if (error is ImportError.QuotaExceeded) quota?.onExceeded()
        throw ImportException(error)
    }

    /**
     * Appelle `tidy-shopping-list`. Null en cas d'échec (IA indisponible, quota, réseau) : la liste
     * reste telle quelle. Seuls des codes sont journalisés.
     */
    suspend fun tidyShoppingList(request: TidyRequestDto): TidyResponseDto? {
        val body = json.encodeToJsonElement(TidyRequestDto.serializer(), request).jsonObject
        return when (val result = call("tidy-shopping-list", body)) {
            is FunctionCallResult.Ok -> runCatching { json.decodeFromString(TidyResponseDto.serializer(), result.body) }
                .onSuccess { AppLogger.info("tidy_ok groups=${it.groups.size} trace=${it.diagnostics}") }
                .onFailure { AppLogger.warn("tidy_undecodable type=${it::class.simpleName}") }
                .getOrNull()
            is FunctionCallResult.Failed -> {
                AppLogger.warn(
                    "tidy_failed http=${result.status} code=${result.error?.error} hint=${result.error?.hint}"
                )
                null
            }
            FunctionCallResult.Network -> null
        }
    }

    /**
     * Appelle `suggest` (« Ce soir ? », semaine du planning, Communauté : choix de l'IA).
     * Null en cas d'échec (pas de compte, quota,
     * réseau…) : les règles locales suffisent. Seuls des codes sont journalisés.
     */
    suspend fun suggest(request: SuggestRequestDto): SuggestResponseDto? {
        val body = json.encodeToJsonElement(SuggestRequestDto.serializer(), request).jsonObject
        return when (val result = call("suggest", body)) {
            is FunctionCallResult.Ok -> decodeOrNull(SuggestResponseDto.serializer(), result.body)?.also {
                AppLogger.info("suggest_ok kind=${request.kind} picks=${it.picks.size} trace=${it.diagnostics}")
                quota?.onCall()
            }
            is FunctionCallResult.Failed -> {
                AppLogger.warn("suggest_failed kind=${request.kind} http=${result.status} code=${result.error?.error}")
                null
            }
            FunctionCallResult.Network -> null
        }
    }

    /**
     * Invité connecté à un compte existant : ses données (recettes, photos, courses…) y sont
     * fusionnées par `merge-guest` (jeton de l'invité ; appel authentifié par le compte).
     */
    suspend fun mergeGuest(guestAccessToken: String): Boolean =
        call("merge-guest", buildJsonObject { put("guest_token", guestAccessToken) }) is FunctionCallResult.Ok

    /**
     * Suppression définitive du compte (ou des données d'un invité) : photos du Storage puis
     * utilisateur, données en cascade (`delete-account`, design §6.5). Vrai si le serveur a tout supprimé.
     */
    suspend fun deleteAccount(): Boolean = call("delete-account", buildJsonObject { }) is FunctionCallResult.Ok

    /**
     * Téléphone : demande un code de session à usage unique pour la montre [targetNodeId]
     * (`create-device-session`, JWT du téléphone), design §9.3.
     */
    suspend fun createDeviceSession(targetNodeId: String): CreateDeviceCodeResult =
        when (val result = call("create-device-session", buildJsonObject { put("target_node_id", targetNodeId) })) {
            is FunctionCallResult.Ok ->
                decodeOrNull(CreateDeviceSessionResponseDto.serializer(), result.body)
                    ?.let { CreateDeviceCodeResult.Created(it.code, it.expiresIn) }
                    ?: CreateDeviceCodeResult.Failed
            is FunctionCallResult.Failed -> when {
                result.error?.error == "RATE_LIMITED" -> CreateDeviceCodeResult.RateLimited(result.error.retryAfterS)
                result.status == HTTP_UNAUTHORIZED -> CreateDeviceCodeResult.Unauthorized
                else -> CreateDeviceCodeResult.Failed
            }
            FunctionCallResult.Network -> CreateDeviceCodeResult.Offline
        }

    /**
     * Montre : échange un code contre un `token_hash` magiclink (`redeem-device-session`, clé anon),
     * design §9.3.
     */
    suspend fun redeemDeviceSession(code: String, nodeId: String): RedeemDeviceCodeResult {
        val body = buildJsonObject {
            put("code", code)
            put("node_id", nodeId)
        }
        return when (val result = call("redeem-device-session", body)) {
            is FunctionCallResult.Ok ->
                decodeOrNull(RedeemDeviceSessionResponseDto.serializer(), result.body)
                    ?.let { RedeemDeviceCodeResult.TokenHash(it.tokenHash) }
                    ?: RedeemDeviceCodeResult.Failed
            is FunctionCallResult.Failed ->
                if (result.error?.error == "CODE_INVALID") {
                    RedeemDeviceCodeResult.CodeInvalid
                } else {
                    RedeemDeviceCodeResult.Failed
                }
            FunctionCallResult.Network -> RedeemDeviceCodeResult.Offline
        }
    }
}

/** Issue de `create-device-session` (design §9.3 ; statuts `/auth/token` §9.1). */
sealed interface CreateDeviceCodeResult {
    data class Created(val code: String, val expiresInS: Int) : CreateDeviceCodeResult
    data class RateLimited(val retryAfterS: Int?) : CreateDeviceCodeResult
    data object Unauthorized : CreateDeviceCodeResult
    data object Offline : CreateDeviceCodeResult
    data object Failed : CreateDeviceCodeResult
}

/** Issue de `redeem-device-session` (design §9.3). */
sealed interface RedeemDeviceCodeResult {
    data class TokenHash(val tokenHash: String) : RedeemDeviceCodeResult
    data object CodeInvalid : RedeemDeviceCodeResult
    data object Offline : RedeemDeviceCodeResult
    data object Failed : RedeemDeviceCodeResult
}

@Serializable
internal data class CreateDeviceSessionResponseDto(
    @SerialName("code") val code: String,
    @SerialName("expires_in") val expiresIn: Int
)

@Serializable
internal data class RedeemDeviceSessionResponseDto(
    @SerialName("token_hash") val tokenHash: String,
    @SerialName("type") val type: String = "email"
)

/** Accès au Storage privé `recipe-images` (URLs signées), design §5.3. */
class StorageDataSource(
    private val client: SupabaseClient,
    private val bucket: String = "recipe-images"
) {

    /** URL signée valable 1 h pour afficher une image (design §5.3). */
    suspend fun signedUrl(path: String): String = client.storage.from(bucket).createSignedUrl(path, 1.hours)

    /** Téléverse une image WebP (≤ 2 MiB imposé par le bucket). */
    suspend fun upload(path: String, bytes: ByteArray, upsert: Boolean = false) {
        client.storage.from(bucket).upload(path, bytes) {
            this.upsert = upsert
            // Le bucket n'accepte que image/webp : ne pas laisser deviner le type.
            contentType = io.ktor.http.ContentType("image", "webp")
        }
    }

    /** Télécharge une image du bucket privé avec la session courante. */
    suspend fun download(path: String): ByteArray = client.storage.from(bucket).downloadAuthenticated(path)

    /** Supprime un ou plusieurs fichiers. */
    suspend fun delete(paths: List<String>) {
        if (paths.isNotEmpty()) client.storage.from(bucket).delete(paths)
    }
}

/**
 * Accès Realtime (abonnement aux changements par table, filtré par `owner_id`), design §7.5.
 * L'orchestration (abonnement/désabonnement sur le cycle de vie) viendra dans la feature de sync ;
 * ce wrapper n'expose que le client pour l'instant.
 */
class RealtimeDataSource(val client: SupabaseClient)
