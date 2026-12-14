package com.smartrecipes.shared.domain.ai

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Quota d'IA du jour (UTC) tel que le serveur l'a compté : appels utilisés, limite, sans limite. */
data class AiQuotaState(val day: LocalDate, val used: Int, val limit: Int, val unlimited: Boolean = false) {

    /** Appels restants aujourd'hui ; null sans limite. Un autre jour : la limite entière. */
    fun remaining(today: LocalDate): Int? = when {
        unlimited -> null
        day == today -> (limit - used).coerceAtLeast(0)
        else -> limit
    }
}

/** Où garder le dernier quota connu (préférences de l'appareil ; rien dans les tests). */
interface AiQuotaStore {
    fun load(): String?
    fun save(value: String)
}

/**
 * Limites gratuites visibles avant d'être atteintes (2026-12-07, promesse de l'étude) : le serveur
 * compte chaque appel à l'IA (imports et outils) dans un quota par jour UTC, mais ne le renvoie
 * qu'avec les imports. On garde ici le dernier compte reçu, on ajoute les appels des outils, et un
 * refus « quota atteint » met le reste à zéro. Aucune nouvelle requête au serveur.
 */
class AiQuotaMeter(private val store: AiQuotaStore? = null, private val clock: () -> Instant = Instant::now) {

    private val _state = MutableStateFlow(store?.load()?.let(::decode))
    val state: StateFlow<AiQuotaState?> = _state.asStateFlow()

    fun today(): LocalDate = clock().atZone(ZoneOffset.UTC).toLocalDate()

    /** Compte renvoyé par `parse-recipe` ([used] inclut l'appel qui vient d'aboutir). */
    fun onCounted(used: Int, limit: Int) = set(AiQuotaState(today(), used, limit, unlimited = used > limit))

    /** Appel des outils d'IA abouti (`recipe-ai` ne renvoie pas le compte) : une unité de plus. */
    fun onCall() {
        val s = _state.value ?: return
        val today = today()
        val used = if (s.day == today) s.used + 1 else 1
        set(s.copy(day = today, used = used, unlimited = s.unlimited || used > s.limit))
    }

    /** Refus « quota du jour atteint » : plus rien aujourd'hui. */
    fun onExceeded() {
        val s = _state.value
        set(AiQuotaState(today(), used = s?.limit ?: 0, limit = s?.limit ?: 0))
    }

    private fun set(value: AiQuotaState) {
        _state.value = value
        store?.save(encode(value))
    }

    companion object {
        /** Remise à zéro : minuit UTC suivant. */
        fun resetsAt(now: Instant): Instant =
            now.atZone(ZoneOffset.UTC).toLocalDate().plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant()

        internal fun encode(s: AiQuotaState) = "${s.day}|${s.used}|${s.limit}|${s.unlimited}"

        internal fun decode(text: String): AiQuotaState? = runCatching {
            val parts = text.split("|")
            AiQuotaState(LocalDate.parse(parts[0]), parts[1].toInt(), parts[2].toInt(), parts[3].toBoolean())
        }.getOrNull()
    }
}
