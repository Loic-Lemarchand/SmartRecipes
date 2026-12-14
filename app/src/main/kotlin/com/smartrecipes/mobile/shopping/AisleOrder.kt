package com.smartrecipes.mobile.shopping

import android.content.Context
import com.smartrecipes.shared.domain.model.Aisle
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Ordre des rayons de « mon magasin » (2026-12-07) : la liste suit le parcours de l'utilisateur.
 * Gardé sur l'appareil ; un rayon inconnu (ajouté plus tard) se range à la fin.
 */
@Singleton
class AisleOrder @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("shopping", Context.MODE_PRIVATE)
    private val _order = MutableStateFlow(complete(read()))
    val order: StateFlow<List<Aisle>> = _order.asStateFlow()

    fun set(order: List<Aisle>) {
        val next = complete(order)
        _order.value = next
        prefs.edit().putString(KEY, next.joinToString(",") { it.name }).apply()
    }

    fun reset() = set(Aisle.entries)

    private fun read(): List<Aisle> = prefs.getString(KEY, null).orEmpty().split(",")
        .mapNotNull { name -> Aisle.entries.firstOrNull { it.name == name } }

    companion object {
        private const val KEY = "aisle_order"

        /** Tous les rayons, une fois chacun : ceux de [order] d'abord, les autres dans l'ordre par défaut. */
        fun complete(order: List<Aisle>): List<Aisle> = (order + Aisle.entries).distinct()

        /** [aisle] déplacé d'une place vers le haut ([by] = -1) ou vers le bas (+1). */
        fun move(order: List<Aisle>, aisle: Aisle, by: Int): List<Aisle> {
            val from = order.indexOf(aisle)
            val to = from + by
            if (from < 0 || to !in order.indices) return order
            return order.toMutableList().apply { add(to, removeAt(from)) }
        }
    }
}
