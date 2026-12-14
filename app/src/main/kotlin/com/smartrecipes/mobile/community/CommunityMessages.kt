package com.smartrecipes.mobile.community

import com.smartrecipes.mobile.R
import com.smartrecipes.shared.domain.community.CommunityError
import com.smartrecipes.shared.domain.community.MyPublication
import com.smartrecipes.shared.domain.community.PublicationStatus
import com.smartrecipes.shared.domain.community.PublishOutcome
import com.smartrecipes.shared.domain.community.PublishQuota
import com.smartrecipes.shared.i18n.UiText
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Textes de la communauté (erreurs, statuts, limite de publication), traduits à l'affichage
 * ([UiText]). Heures et dates au format de la langue courante.
 */
object CommunityMessages {

    /** Avis favorables nécessaires pour qu'une version soit vérifiée (configuration serveur). */
    const val APPROVALS_NEEDED = 3

    fun of(error: CommunityError, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): UiText =
        when (error) {
            CommunityError.PseudoRequired -> UiText.of(R.string.community_error_pseudo_required)
            CommunityError.AccountRequired -> UiText.of(R.string.account_required_publish)
            CommunityError.PseudoInvalid -> UiText.of(R.string.community_error_pseudo_invalid)
            CommunityError.PseudoReserved -> UiText.of(R.string.community_error_pseudo_reserved)
            CommunityError.PseudoTaken -> UiText.of(R.string.community_error_pseudo_taken)
            CommunityError.NotSynced -> UiText.of(R.string.community_error_not_synced)
            is CommunityError.ContentIncomplete -> UiText.of(
                when (error.missing) {
                    "ingredients" -> R.string.community_error_need_ingredients
                    "steps" -> R.string.community_error_need_steps
                    else -> R.string.community_error_incomplete
                }
            )
            is CommunityError.PublishLimit ->
                error.retryAfterS
                    ?.let { seconds ->
                        val next = moment(now.plusSeconds(seconds.toLong()), now, zone)
                        UiText.of(R.string.community_error_limit_until, next)
                    }
                    ?: UiText.of(R.string.community_error_limit)
            CommunityError.NotFound -> UiText.of(R.string.community_error_not_found)
            CommunityError.NotEligible -> UiText.of(R.string.community_error_not_eligible)
            CommunityError.OwnRecipe -> UiText.of(R.string.community_error_own_recipe)
            CommunityError.AlreadyReviewed -> UiText.of(R.string.community_error_already_reviewed)
            CommunityError.NotReviewable -> UiText.of(R.string.community_error_not_reviewable)
            CommunityError.NotAdmin -> UiText.of(R.string.community_error_not_admin)
            CommunityError.AiUnavailable -> UiText.of(R.string.community_error_ai)
            CommunityError.Unauthorized -> UiText.of(R.string.error_sign_in_again)
            CommunityError.Network -> UiText.of(R.string.community_error_network)
            CommunityError.Unknown -> UiText.of(R.string.community_error_unknown)
        }

    /** « 4 publications restantes sur 7 jours », « Limite atteinte · prochaine publication demain à 09:30 ». */
    fun quota(q: PublishQuota, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): UiText {
        if (q.unlimited) return UiText.of(R.string.community_quota_unlimited)
        if (!q.allowed) {
            val next = q.nextAt ?: return UiText.of(R.string.community_quota_reached)
            return UiText.of(R.string.community_quota_reached_until, moment(next, now, zone))
        }
        val remaining = q.remaining ?: return UiText.Raw("")
        return when (q.windowHours) {
            DAY_HOURS -> UiText.Plural(R.plurals.community_quota_day, remaining)
            WEEK_HOURS -> UiText.Plural(R.plurals.community_quota_week, remaining)
            null -> UiText.Plural(R.plurals.community_quota_left, remaining)
            else -> UiText.Plural(R.plurals.community_quota_hours, remaining, listOf(remaining, q.windowHours ?: 0))
        }
    }

    /** Statut d'une publication, en une ligne. */
    fun status(p: MyPublication): UiText = when {
        p.hidden -> UiText.of(R.string.community_status_hidden)
        else -> when (p.latestStatus) {
            PublicationStatus.VERIFIED -> UiText.of(R.string.community_status_verified)
            PublicationStatus.UNVERIFIED -> if (p.currentNumber != null) {
                UiText.of(R.string.community_status_version_checking, p.latestNumber, approvals(p.approveCount))
            } else {
                UiText.of(R.string.community_status_pending, approvals(p.approveCount))
            }
            PublicationStatus.AI_REJECTED -> UiText.of(R.string.community_status_ai_rejected)
            PublicationStatus.REJECTED -> UiText.of(R.string.community_status_rejected)
            PublicationStatus.AI_REVIEW -> UiText.of(R.string.community_status_ai_review)
            PublicationStatus.HIDDEN -> UiText.of(R.string.community_status_hidden)
            PublicationStatus.SUPERSEDED, PublicationStatus.UNKNOWN -> UiText.of(R.string.community_status_published)
        }
    }

    /** Explication sous le statut (null : rien à ajouter). */
    fun statusDetail(p: MyPublication): UiText? = when {
        p.hidden -> UiText.of(R.string.community_detail_hidden)
        p.latestStatus == PublicationStatus.AI_REJECTED ->
            p.currentNumber?.let { UiText.of(R.string.community_detail_ai_rejected_visible, it) }
                ?: UiText.of(R.string.community_detail_ai_rejected)
        p.latestStatus == PublicationStatus.REJECTED -> UiText.of(R.string.community_detail_rejected)
        p.latestStatus == PublicationStatus.UNVERIFIED && p.currentNumber != null ->
            UiText.of(R.string.community_detail_version_visible, p.currentNumber!!)
        p.latestStatus == PublicationStatus.UNVERIFIED -> UiText.of(R.string.community_detail_unverified)
        else -> null
    }

    /** Message après « Publier ». */
    fun published(o: PublishOutcome): UiText = when (o.status) {
        PublicationStatus.VERIFIED -> UiText.of(R.string.community_published_verified)
        PublicationStatus.UNVERIFIED -> UiText.of(R.string.community_published_pending, APPROVALS_NEEDED)
        PublicationStatus.AI_REJECTED -> UiText.of(R.string.community_published_ai_rejected)
        else -> UiText.of(R.string.community_published_sent)
    }

    private fun approvals(count: Int): UiText =
        UiText.Plural(R.plurals.community_approvals, count, listOf(count, APPROVALS_NEEDED))

    /** « aujourd’hui à 14:05 », « demain à 09:30 », « le 12 nov. à 08:00 » (format de la langue). */
    fun moment(at: Instant, now: Instant, zone: ZoneId): UiText {
        val time = at.atZone(zone)
        val days = ChronoUnit.DAYS.between(now.atZone(zone).toLocalDate(), time.toLocalDate())
        val locale = Locale.getDefault()
        val hour = time.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale))
        return when (days) {
            0L -> UiText.of(R.string.moment_today, hour)
            1L -> UiText.of(R.string.moment_tomorrow, hour)
            else -> UiText.of(R.string.moment_on_day, DateTimeFormatter.ofPattern("d MMM", locale).format(time), hour)
        }
    }

    private const val DAY_HOURS = 24
    private const val WEEK_HOURS = 168
}
