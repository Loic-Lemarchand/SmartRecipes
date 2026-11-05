package com.smartrecipes.shared.wearcooking

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Cuisine sur la montre (tâche 56) : le téléphone publie la recette en cours dans la Data Layer
 * (élément [STATE], remplacé à chaque changement) ; la montre l'affiche et renvoie des commandes
 * ([COMMAND], message). Les minuteurs sont en temps absolu : la montre décompte seule.
 */
object WearCookingPaths {
    const val STATE = "/cooking/state"
    const val COMMAND = "/cooking/command"
    const val KEY_PAYLOAD = "payload"
}

@Serializable
data class WearTimer(
    @SerialName("id") val id: String,
    @SerialName("label") val label: String,
    @SerialName("step") val stepIndex: Int,
    @SerialName("total") val totalSeconds: Int,
    /** Fin prévue (ms epoch) si le minuteur tourne, sinon null. */
    @SerialName("ends_at") val endsAtMillis: Long? = null,
    /** Secondes restantes d'un minuteur en pause. */
    @SerialName("paused") val pausedRemainingSeconds: Int? = null
) {
    val running: Boolean get() = endsAtMillis != null

    fun remainingSeconds(now: Long): Int = endsAtMillis
        ?.let { ((it - now + MILLIS - 1) / MILLIS).toInt().coerceAtLeast(0) }
        ?: (pausedRemainingSeconds ?: 0)

    private companion object {
        const val MILLIS = 1000L
    }
}

/** Recette en cours telle que la montre l'affiche ; [active] faux = plus rien ne cuit. */
@Serializable
data class WearCookingState(
    @SerialName("active") val active: Boolean,
    @SerialName("recipe_id") val recipeId: String? = null,
    @SerialName("title") val title: String = "",
    @SerialName("step") val stepIndex: Int = 0,
    @SerialName("steps") val stepCount: Int = 0,
    @SerialName("text") val stepText: String = "",
    /** Durée détectée dans l'étape (« cuire 20 min »), pour lancer le minuteur depuis la montre. */
    @SerialName("step_timer") val stepTimerSeconds: Int? = null,
    /** Ingrédients cités dans l'étape (« 3 œufs »). */
    @SerialName("ingredients") val stepIngredients: List<String> = emptyList(),
    @SerialName("timers") val timers: List<WearTimer> = emptyList(),
    /** Horodatage de publication : force la mise à jour de l'élément Data Layer. */
    @SerialName("at") val publishedAt: Long = 0L
) {
    /** Même contenu (sans l'horodatage) : inutile de republier. */
    fun sameAs(other: WearCookingState?): Boolean =
        other != null && copy(publishedAt = 0) == other.copy(publishedAt = 0)

    companion object {
        val IDLE = WearCookingState(active = false)
    }
}

/** Commande de la montre vers le téléphone. */
@Serializable
data class WearCookingCommand(
    @SerialName("action") val action: Action,
    @SerialName("timer_id") val timerId: String? = null
) {
    @Serializable
    enum class Action { PREVIOUS, NEXT, START_TIMER, TOGGLE_TIMER, ADD_MINUTE, STOP_TIMER }
}

object WearCookingCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encodeState(state: WearCookingState): ByteArray = json.encodeToString(
        WearCookingState.serializer(),
        state
    ).toByteArray()

    fun decodeState(bytes: ByteArray?): WearCookingState? = bytes?.let {
        runCatching {
            json.decodeFromString(
                WearCookingState.serializer(),
                it.decodeToString()
            )
        }.getOrNull()
    }

    fun encodeCommand(command: WearCookingCommand): ByteArray =
        json.encodeToString(WearCookingCommand.serializer(), command).toByteArray()

    fun decodeCommand(bytes: ByteArray?): WearCookingCommand? = bytes?.let {
        runCatching {
            json.decodeFromString(
                WearCookingCommand.serializer(),
                it.decodeToString()
            )
        }.getOrNull()
    }
}
