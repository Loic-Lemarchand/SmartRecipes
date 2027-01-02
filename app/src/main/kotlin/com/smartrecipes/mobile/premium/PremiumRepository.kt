package com.smartrecipes.mobile.premium

import com.smartrecipes.shared.data.remote.FunctionCallResult
import com.smartrecipes.shared.data.remote.FunctionsDataSource
import com.smartrecipes.shared.logging.AppLogger
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.postgrest
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Droit « Faitout Premium » du compte connecté, tel que le serveur le voit (`my_premium`). */
data class PremiumStatus(
    val premium: Boolean,
    val state: String? = null,
    val expiresAt: Instant? = null,
    val autoRenewing: Boolean = false
) {
    companion object {
        val NONE = PremiumStatus(premium = false)
    }
}

/** Issue de la vérification d'un achat par `verify-purchase`. */
sealed interface VerifyOutcome {
    data class Done(val status: PremiumStatus) : VerifyOutcome

    /** Achat refusé (jeton inconnu, autre compte Faitout, produit non vendu) : rien à réessayer. */
    data class Refused(val reason: String?) : VerifyOutcome

    /** Réseau ou Google indisponible : l'achat sera revérifié au prochain démarrage. */
    data object Retry : VerifyOutcome
}

/**
 * Le droit ne se décide jamais sur le téléphone : il vient du serveur, qui relit chaque achat chez
 * Google (offre-payante.md §3). L'application garde la dernière réponse en mémoire seulement.
 */
@Singleton
class PremiumRepository @Inject constructor(
    private val client: SupabaseClient,
    private val functions: FunctionsDataSource
) {
    private val json = Json { ignoreUnknownKeys = true }

    private val _status = MutableStateFlow(PremiumStatus.NONE)
    val status: StateFlow<PremiumStatus> = _status.asStateFlow()

    /** Relit le droit (`my_premium`). En cas d'échec, garde la dernière valeur connue. */
    suspend fun refresh(): PremiumStatus {
        try {
            val text = client.postgrest.rpc("my_premium").data
            val row = json.decodeFromString(ListSerializer(MyPremiumDto.serializer()), text).firstOrNull()
            _status.value = row?.toStatus() ?: PremiumStatus.NONE
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            AppLogger.warn("my_premium_failed type=${e::class.simpleName}")
        }
        return _status.value
    }

    /** Fait vérifier un achat Google Play par le serveur, qui ouvre le droit s'il est payé. */
    suspend fun verify(productId: String, purchaseToken: String): VerifyOutcome {
        val body = buildJsonObject {
            put("productId", productId)
            put("purchaseToken", purchaseToken)
        }
        return when (val result = functions.call("verify-purchase", body)) {
            is FunctionCallResult.Ok -> {
                val dto = runCatching { json.decodeFromString(VerifyDto.serializer(), result.body) }.getOrNull()
                    ?: return VerifyOutcome.Retry
                val status = PremiumStatus(
                    premium = dto.premium,
                    state = dto.state,
                    expiresAt = dto.expiresAt?.let { runCatching { Instant.parse(it) }.getOrNull() }
                )
                // Un autre achat peut ouvrir le droit : la ligne la plus récente fait foi (my_premium).
                _status.value = if (dto.premium) status else refresh()
                VerifyOutcome.Done(_status.value)
            }
            is FunctionCallResult.Failed -> {
                AppLogger.warn("verify_purchase_failed http=${result.status} code=${result.error?.error}")
                if (result.error?.retryable == false) VerifyOutcome.Refused(result.error?.hint) else VerifyOutcome.Retry
            }
            FunctionCallResult.Network -> VerifyOutcome.Retry
        }
    }

    /** Déconnexion ou changement de compte : le droit appartient au compte, pas au téléphone. */
    fun clear() {
        _status.value = PremiumStatus.NONE
    }

    @Serializable
    private data class MyPremiumDto(
        val premium: Boolean = false,
        val state: String? = null,
        @SerialName("expires_at") val expiresAt: String? = null,
        @SerialName("auto_renewing") val autoRenewing: Boolean? = null
    ) {
        fun toStatus() = PremiumStatus(
            premium = premium,
            state = state,
            expiresAt = expiresAt?.let { runCatching { Instant.parse(it) }.getOrNull() },
            autoRenewing = autoRenewing == true
        )
    }

    @Serializable
    private data class VerifyDto(val premium: Boolean, val state: String? = null, val expiresAt: String? = null)
}
