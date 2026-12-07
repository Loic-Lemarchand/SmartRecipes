package com.smartrecipes.mobile.pricing

import android.content.Context
import com.smartrecipes.shared.domain.pricing.CostEstimator
import com.smartrecipes.shared.domain.pricing.PriceAdjust
import com.smartrecipes.shared.domain.pricing.PriceBasis
import com.smartrecipes.shared.domain.pricing.PriceCatalog
import dagger.hilt.android.qualifiers.ApplicationContext
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Prix estimés (2026-12-07, `prix-estimes.md`) : catalogue embarqué et prix saisis par
 * l'utilisateur (« Je paie plutôt… »), gardés sur l'appareil, prioritaires sur les moyennes
 * nationales pour cet utilisateur.
 */
@Singleton
class Prices @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("user_prices", Context.MODE_PRIVATE)

    val catalog: PriceCatalog by lazy { PriceCatalog.fromResources() }

    private val _userPrices = MutableStateFlow(read())
    val userPrices: StateFlow<Map<String, Double>> = _userPrices.asStateFlow()

    /** Réglages des prix (fichier séparé : `user_prices` ne contient que des prix). */
    private val settings = context.getSharedPreferences("price_settings", Context.MODE_PRIVATE)

    private val _adjustPercent = MutableStateFlow(PriceAdjust.clamp(settings.getInt(KEY_ADJUST, 0)))

    /** « Mes prix par rapport à la moyenne », en pour cent (+20 : 20 % plus cher). Réglage de l'appareil. */
    val adjustPercent: StateFlow<Int> = _adjustPercent.asStateFlow()

    fun setAdjustPercent(percent: Int) {
        val value = PriceAdjust.clamp(percent)
        settings.edit().putInt(KEY_ADJUST, value).apply()
        _adjustPercent.value = value
    }

    fun estimator(user: Map<String, Double> = _userPrices.value, adjust: Int = _adjustPercent.value) =
        CostEstimator(catalog, user, adjust)

    private companion object {
        const val KEY_ADJUST = "average_adjust_percent"
    }

    /** Prix de l'utilisateur pour [key] (euros par unité du catalogue) ; null : revenir à la moyenne. */
    fun setUserPrice(key: String, price: Double?) {
        val editor = prefs.edit()
        if (price == null || price <= 0) editor.remove(key) else editor.putFloat(key, price.toFloat())
        editor.apply()
        _userPrices.value = read()
    }

    private fun read(): Map<String, Double> =
        prefs.all.mapNotNull { (k, v) -> (v as? Float)?.let { k to it.toDouble() } }.toMap()
}

/** « 2,40 € » selon la langue de l'appareil. */
fun formatEuro(value: Double, locale: Locale = Locale.getDefault()): String =
    NumberFormat.getCurrencyInstance(locale).apply { currency = Currency.getInstance("EUR") }.format(value)

/** Libellé de l'unité d'un prix : « kg », « l », « pièce ». */
fun PriceBasis.unitLabel(): Int = when (this) {
    PriceBasis.KG -> com.smartrecipes.mobile.R.string.price_unit_kg
    PriceBasis.L -> com.smartrecipes.mobile.R.string.price_unit_l
    PriceBasis.PIECE -> com.smartrecipes.mobile.R.string.price_unit_piece
}
