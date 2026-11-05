package com.smartrecipes.mobile.ai

import com.smartrecipes.shared.domain.model.ImportError
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * Message d'échec d'une fonction IA, le même partout : la vraie raison (quota du jour atteint et
 * heure de renouvellement, réseau, IA indisponible) plutôt qu'un « réessayez » sans explication.
 */
object AiMessages {

    private val HOUR = DateTimeFormatter.ofPattern("HH'h'mm")

    fun of(error: ImportError, noResult: String = "L’IA n’a rien trouvé.", now: LocalTime = LocalTime.now()): String =
        when (error) {
            is ImportError.QuotaExceeded -> quota(error.retryAfterSeconds, now)
            is ImportError.Network -> "Pas de connexion. Réessayez une fois en ligne."
            is ImportError.AiUnavailable, is ImportError.AiTimeout ->
                "L’IA ne répond pas pour l’instant. Réessayez dans un moment."
            is ImportError.NoRecipeFound -> noResult
            is ImportError.PayloadTooLarge -> "Photo trop lourde. Réessayez avec une seule photo."
            is ImportError.Unauthorized -> "Veuillez vous reconnecter."
            is ImportError.InvalidInput -> "Demande refusée par le serveur. Mettez l’application à jour."
            else -> "L’IA n’a pas pu terminer. Réessayez."
        }

    /** « Quota d'IA du jour atteint : il se renouvelle à 01h00. » */
    fun quota(retryAfterSeconds: Int?, now: LocalTime = LocalTime.now()): String {
        val reset = retryAfterSeconds?.takeIf { it > 0 }?.let { now.plusSeconds(it.toLong()).format(HOUR) }
        return if (reset != null) {
            "Quota d’IA du jour atteint : il se renouvelle à $reset."
        } else {
            "Quota d’IA du jour atteint. Réessayez demain."
        }
    }
}
