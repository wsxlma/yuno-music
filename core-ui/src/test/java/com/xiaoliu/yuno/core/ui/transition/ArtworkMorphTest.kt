package com.xiaoliu.yuno.core.ui.transition

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Test

class ArtworkMorphTest {
    private val from = Rect(20f, 40f, 82f, 102f)
    private val to = Rect(120f, 300f, 820f, 1000f)

    @Test
    fun endpointsMatchTheTwoOwners() {
        assertEquals(from, ArtworkMorph.frame(from, to, 10f, 16f, 0f).rect)
        assertEquals(to, ArtworkMorph.frame(from, to, 10f, 16f, 1f).rect)
    }

    @Test
    fun midpointIsAContinuousRectAndCorner() {
        val frame = ArtworkMorph.frame(from, to, 10f, 16f, 0.5f)
        assertEquals(Rect(70f, 170f, 451f, 551f), frame.rect)
        assertEquals(13f, frame.cornerPx, 0.001f)
    }

    @Test
    fun progressIsClampedForInterruptedReverse() {
        assertEquals(from, ArtworkMorph.frame(from, to, 10f, 16f, -1f).rect)
        assertEquals(to, ArtworkMorph.frame(from, to, 10f, 16f, 2f).rect)
    }
}
