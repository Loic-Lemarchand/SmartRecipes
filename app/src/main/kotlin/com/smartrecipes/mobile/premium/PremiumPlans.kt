package com.smartrecipes.mobile.premium

import java.security.MessageDigest

/**
 * Offre « Faitout Premium » (offre-payante.md) : un abonnement Google Play [PRODUCT_ID] avec deux
 * formules de base, mensuelle [MONTHLY] et annuelle [YEARLY] (décision du propriétaire, 2026-12-14).
 * Les prix, essais gratuits et promotions se règlent dans Play Console ; ce fichier ne fait que lire
 * ce que Google renvoie. Pur, sans dépendance à la bibliothèque Play Billing (testable).
 */
object PremiumPlans {
    const val PRODUCT_ID = "faitout_premium"
    const val MONTHLY = "mensuel"
    const val YEARLY = "annuel"

    private const val PERCENT = 100
    private const val MONTHS_PER_YEAR = 12
    private const val DAYS_PER_WEEK = 7
    private const val DAYS_PER_MONTH = 30
    private const val DAYS_PER_YEAR = 365

    /** Phase de prix d'une offre (copie de `ProductDetails.PricingPhase`). */
    data class Phase(val priceMicros: Long, val formattedPrice: String, val billingPeriod: String)

    /** Offre d'une formule (copie de `ProductDetails.SubscriptionOfferDetails`). */
    data class Offer(val basePlanId: String, val offerId: String?, val offerToken: String, val phases: List<Phase>)

    enum class Period { MONTHLY, YEARLY }

    /** Formule proposée à l'écran. */
    data class Plan(
        val period: Period,
        val offerToken: String,
        /** Prix récurrent (« 2,99 € »). */
        val price: String,
        val priceMicros: Long,
        /** Jours d'essai gratuit de l'offre retenue, ou null. */
        val freeTrialDays: Int?
    )

    /**
     * Une formule par période, dans l'ordre mensuel puis annuel. Pour chaque formule : l'offre avec
     * essai gratuit si Play Console en propose une (l'utilisateur y a droit, sinon Google ne la
     * renverrait pas), sinon l'offre de base. Formule inconnue ou sans prix : ignorée.
     */
    fun plans(offers: List<Offer>): List<Plan> = listOf(MONTHLY to Period.MONTHLY, YEARLY to Period.YEARLY)
        .mapNotNull { (basePlan, period) ->
            val candidates = offers.filter { it.basePlanId == basePlan && it.phases.isNotEmpty() }
            val chosen = candidates.firstOrNull { trialDays(it) != null }
                ?: candidates.firstOrNull { it.offerId == null }
                ?: candidates.firstOrNull()
            chosen?.let {
                val recurring = it.phases.last()
                Plan(period, it.offerToken, recurring.formattedPrice, recurring.priceMicros, trialDays(it))
            }
        }

    /** Économie de la formule annuelle par rapport à 12 mois, en pour cent arrondi ; null si nulle. */
    fun yearlySavingPercent(plans: List<Plan>): Int? {
        val monthly = plans.firstOrNull { it.period == Period.MONTHLY }?.priceMicros ?: return null
        val yearly = plans.firstOrNull { it.period == Period.YEARLY }?.priceMicros ?: return null
        val full = monthly * MONTHS_PER_YEAR
        if (full <= 0 || yearly >= full) return null
        return (((full - yearly) * PERCENT + full / 2) / full).toInt().takeIf { it > 0 }
    }

    private fun trialDays(offer: Offer): Int? =
        offer.phases.firstOrNull()?.takeIf { it.priceMicros == 0L && offer.phases.size > 1 }
            ?.let { periodDays(it.billingPeriod) }

    /** Durée ISO 8601 (« P7D », « P1W », « P1M », « P1Y ») en jours approchés ; null si illisible. */
    fun periodDays(iso: String): Int? {
        val match = Regex("""^P(?:(\d+)Y)?(?:(\d+)M)?(?:(\d+)W)?(?:(\d+)D)?$""").matchEntire(iso) ?: return null
        val units = listOf(DAYS_PER_YEAR, DAYS_PER_MONTH, DAYS_PER_WEEK, 1)
        val days = units.withIndex().sumOf { (i, perUnit) -> (match.groupValues[i + 1].toIntOrNull() ?: 0) * perUnit }
        return days.takeIf { it > 0 }
    }

    /**
     * Identifiant de compte confié à Google à l'achat : SHA-256 hexadécimal de l'id Supabase. Le
     * serveur (`verify-purchase`) calcule le même et refuse un achat rattaché à un autre compte.
     */
    fun obfuscatedAccountId(userId: String): String =
        MessageDigest.getInstance("SHA-256").digest(userId.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    /** Page Google Play de gestion de l'abonnement (résilier, changer de moyen de paiement). */
    fun manageUrl(packageName: String): String =
        "https://play.google.com/store/account/subscriptions?sku=$PRODUCT_ID&package=$packageName"
}
