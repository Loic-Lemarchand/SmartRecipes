package com.smartrecipes.mobile.community

import com.smartrecipes.shared.domain.community.CommunityError
import com.smartrecipes.shared.domain.community.MyPublication
import com.smartrecipes.shared.domain.community.PublicationStatus
import com.smartrecipes.shared.domain.community.PublishOutcome
import com.smartrecipes.shared.domain.community.PublishQuota
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Textes de la communauté (erreurs, statuts, limite de publication). Purs et testables. */
object CommunityMessages {

    /** Avis favorables nécessaires pour qu'une version soit vérifiée (configuration serveur). */
    const val APPROVALS_NEEDED = 3

    fun of(error: CommunityError, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): String =
        when (error) {
            CommunityError.PseudoRequired -> "Choisissez d’abord un pseudo public."
            CommunityError.PseudoInvalid ->
                "Pseudo : 3 à 24 caractères, lettres, chiffres, « _ », « . » ou « - », avec au moins une lettre."
            CommunityError.PseudoReserved -> "Ce pseudo est réservé. Choisissez-en un autre."
            CommunityError.PseudoTaken -> "Ce pseudo est déjà pris. Choisissez-en un autre."
            CommunityError.NotSynced -> "La recette n’est pas encore envoyée. Réessayez dans un instant."
            is CommunityError.ContentIncomplete -> when (error.missing) {
                "ingredients" -> "Ajoutez au moins 3 ingrédients avant de publier."
                "steps" -> "Ajoutez au moins 2 étapes avant de publier."
                else -> "Ajoutez un titre, 3 ingrédients et 2 étapes avant de publier."
            }
            is CommunityError.PublishLimit ->
                error.retryAfterS
                    ?.let { seconds ->
                        val next = moment(now.plusSeconds(seconds.toLong()), now, zone)
                        "Limite de publication atteinte : prochaine publication $next."
                    }
                    ?: "Limite de publication atteinte. Réessayez plus tard."
            CommunityError.NotFound -> "Recette introuvable. Elle a peut-être été retirée."
            CommunityError.NotEligible ->
                "Pas encore possible : ajoutez la recette pour la noter ; pour vérifier, il faut un compte de " +
                    "7 jours avec 3 recettes."
            CommunityError.OwnRecipe -> "C’est votre recette."
            CommunityError.AlreadyReviewed -> "Vous avez déjà donné votre avis sur cette version."
            CommunityError.NotReviewable -> "Cette version n’attend plus d’avis."
            CommunityError.NotAdmin -> "Réservé à l’administrateur."
            CommunityError.AiUnavailable -> "La relecture par l’IA n’a pas abouti. Réessayez dans un instant."
            CommunityError.Unauthorized -> "Veuillez vous reconnecter."
            CommunityError.Network -> "Connexion nécessaire pour la communauté."
            CommunityError.Unknown -> "Une erreur est survenue. Réessayez."
        }

    /** « 4 publications restantes sur 7 jours », « Limite atteinte · prochaine publication demain à 9 h 30 ». */
    fun quota(q: PublishQuota, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): String {
        if (q.unlimited) return "Publications illimitées (administrateur)"
        if (!q.allowed) {
            val next = q.nextAt ?: return "Limite atteinte"
            return "Limite atteinte · prochaine publication ${moment(next, now, zone)}"
        }
        val remaining = q.remaining ?: return ""
        val window = when (q.windowHours) {
            DAY_HOURS -> "sur 24 h"
            WEEK_HOURS -> "sur 7 jours"
            null -> ""
            else -> "sur ${q.windowHours} h"
        }
        val noun = if (remaining > 1) "publications restantes" else "publication restante"
        return "$remaining $noun $window".trim()
    }

    /** Statut d'une publication, en une ligne. */
    fun status(p: MyPublication): String = when {
        p.hidden -> "Masquée après un signalement"
        else -> when (p.latestStatus) {
            PublicationStatus.VERIFIED -> "Vérifiée · visible par tous"
            PublicationStatus.UNVERIFIED -> if (p.currentNumber != null) {
                "Version ${p.latestNumber} en vérification · ${approvals(p.approveCount)}"
            } else {
                "En attente de vérification · ${approvals(p.approveCount)}"
            }
            PublicationStatus.AI_REJECTED -> "Refusée par l’IA"
            PublicationStatus.REJECTED -> "Refusée par la communauté"
            PublicationStatus.AI_REVIEW -> "Relecture par l’IA…"
            PublicationStatus.HIDDEN -> "Masquée après un signalement"
            PublicationStatus.SUPERSEDED, PublicationStatus.UNKNOWN -> "Publiée"
        }
    }

    /** Explication sous le statut (null : rien à ajouter). */
    fun statusDetail(p: MyPublication): String? = when {
        p.hidden -> "Elle n’est plus montrée en attendant la décision de l’administrateur."
        p.latestStatus == PublicationStatus.AI_REJECTED ->
            "Corrigez la recette puis renvoyez-la." +
                (p.currentNumber?.let { " La version $it vérifiée reste visible." } ?: "")
        p.latestStatus == PublicationStatus.REJECTED ->
            "Elle n’est pas montrée. Vous pouvez la corriger et la renvoyer."
        p.latestStatus == PublicationStatus.UNVERIFIED && p.currentNumber != null ->
            "La version ${p.currentNumber} reste visible pendant la vérification."
        p.latestStatus == PublicationStatus.UNVERIFIED ->
            "Visible seulement dans la recherche « Non vérifiées » d’ici là."
        else -> null
    }

    /** Message après « Publier ». */
    fun published(o: PublishOutcome): String = when (o.status) {
        PublicationStatus.VERIFIED -> "Publiée et vérifiée : visible par tous."
        PublicationStatus.UNVERIFIED -> "Publiée ! Elle sera visible de tous après $APPROVALS_NEEDED avis favorables."
        PublicationStatus.AI_REJECTED -> "L’IA a relevé des problèmes : corrigez la recette puis renvoyez-la."
        else -> "Publication envoyée."
    }

    private fun approvals(count: Int): String =
        "$count/$APPROVALS_NEEDED ${if (count > 1) "avis favorables" else "avis favorable"}"

    /** « aujourd’hui à 14 h 05 », « demain à 9 h 30 », « le 12 nov. à 8 h 00 ». */
    fun moment(at: Instant, now: Instant, zone: ZoneId): String {
        val time = at.atZone(zone)
        val days = ChronoUnit.DAYS.between(now.atZone(zone).toLocalDate(), time.toLocalDate())
        val hour = "${time.hour} h ${"%02d".format(time.minute)}"
        return when (days) {
            0L -> "aujourd’hui à $hour"
            1L -> "demain à $hour"
            else -> "le ${DAY.format(time)} à $hour"
        }
    }

    private const val DAY_HOURS = 24
    private const val WEEK_HOURS = 168
    private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.FRENCH)
}
