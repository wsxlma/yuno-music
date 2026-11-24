package com.xiaoliu.yuno.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpreadLightTest {
    @Test
    fun unsungCharacterHasNoLight() {
        assertEquals(0f, SpreadLight.alphaAt(0f, 0.5f), 0.0001f)
    }

    @Test
    fun finishedCharacterIsFullyLit() {
        for (x in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) {
            assertEquals(1f, SpreadLight.alphaAt(1f, x), 0.0001f)
        }
    }

    @Test
    fun lightFallsOffMonotonicallyLeftToRight() {
        val samples = (0..20).map { it / 20f }
        for (progress in listOf(0.15f, 0.35f, 0.5f, 0.75f, 0.9f)) {
            val alphas = samples.map { SpreadLight.alphaAt(progress, it) }
            assertTrue("progress=$progress must not increase to the right", alphas.zipWithNext().all { (a, b) -> a >= b - 0.0001f })
        }
    }

    @Test
    fun halfSungKeepsRightSideDark() {
        val left = SpreadLight.alphaAt(0.5f, 0.1f)
        val middle = SpreadLight.alphaAt(0.5f, 0.6f)
        val right = SpreadLight.alphaAt(0.5f, 0.95f)
        assertTrue(left > middle && middle > right)
    }

    @Test
    fun transitionBandIsWiderThanAHardCut() {
        assertTrue(SpreadLight.FEATHER >= 0.5f)
    }
}