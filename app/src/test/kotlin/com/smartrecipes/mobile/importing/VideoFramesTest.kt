package com.smartrecipes.mobile.importing

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Recette depuis une vidéo : instants lus et images presque identiques écartées. */
class VideoFramesTest {

    @Test
    fun `instants repartis sans le debut ni la fin`() {
        val positions = VideoFrames.positions(durationMs = 60_000, count = 5)
        assertEquals(listOf(2_400L, 16_200L, 30_000L, 43_800L, 57_600L), positions)
        assertEquals(listOf(5_000L), VideoFrames.positions(10_000, count = 1))
        assertTrue(VideoFrames.positions(0).isEmpty())
    }

    @Test
    fun `images presque identiques ecartees`() {
        val dark = IntArray(16) { 10 }
        val almostDark = IntArray(16) { 14 }
        val bright = IntArray(16) { 200 }
        assertEquals(listOf(0, 2), VideoFrames.distinct(listOf(dark, almostDark, bright, bright)))
        assertEquals(255, VideoFrames.difference(dark, IntArray(3)))
    }

    @Test
    fun `au plus six images, reparties`() {
        assertEquals(listOf(0, 2, 4, 6, 8, 11), VideoFrames.spread((0..11).toList(), 6))
        assertEquals(listOf(1, 2), VideoFrames.spread(listOf(1, 2), 6))
    }
}
