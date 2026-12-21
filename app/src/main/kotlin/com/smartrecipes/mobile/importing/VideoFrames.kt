package com.smartrecipes.mobile.importing

import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Recette depuis une vidéo partagée (2026-12-07, #1 de l'étude), sur le téléphone : quelques images
 * clés de la vidéo partent dans l'import photo (les vidéos de recettes affichent souvent ingrédients
 * et étapes à l'écran). Rien n'est téléchargé depuis TikTok ou Instagram : seul le fichier que
 * l'utilisateur partage est lu. Calculs purs (instants, images presque identiques), testables.
 */
object VideoFrames {

    /** Instants lus ; au plus [ImageSizing.MAX_VIDEO_IMAGES] images différentes sont gardées. */
    const val SAMPLES = 24
    private const val START = 0.04
    private const val END = 0.96

    /** Instants (ms) à lire : [count] répartis entre 4 % et 96 % de la vidéo (ni fondu ni générique). */
    fun positions(durationMs: Long, count: Int = SAMPLES): List<Long> {
        if (durationMs <= 0 || count <= 0) return emptyList()
        if (count == 1) return listOf(durationMs / 2)
        val first = durationMs * START
        val step = durationMs * (END - START) / (count - 1)
        return (0 until count).map { (first + it * step).roundToLong() }.distinct()
    }

    /**
     * Garde une image quand elle diffère assez de la précédente gardée : [signatures] sont des
     * vignettes en niveaux de gris (même taille). Renvoie les indices gardés, dans l'ordre.
     */
    fun distinct(signatures: List<IntArray>, threshold: Int = DIFFERENCE): List<Int> {
        val kept = mutableListOf<Int>()
        for ((index, signature) in signatures.withIndex()) {
            val last = kept.lastOrNull()?.let(signatures::get)
            if (last == null || difference(last, signature) >= threshold) kept += index
        }
        return kept
    }

    /** Au plus [max] éléments de [items], répartis du début à la fin (premier et dernier gardés). */
    fun <T> spread(items: List<T>, max: Int): List<T> {
        if (items.size <= max || max <= 0) return items.take(max.coerceAtLeast(0))
        if (max == 1) return listOf(items.first())
        return (0 until max).map { items[it * (items.size - 1) / (max - 1)] }
    }

    /** Écart moyen entre deux vignettes (0 : identiques, 255 : opposées). */
    fun difference(a: IntArray, b: IntArray): Int {
        if (a.isEmpty() || a.size != b.size) return MAX_DIFFERENCE
        return (a.indices.sumOf { abs(a[it] - b[it]).toLong() } / a.size).toInt()
    }

    const val SIGNATURE_SIZE = 16
    private const val DIFFERENCE = 12
    private const val MAX_DIFFERENCE = 255
}
