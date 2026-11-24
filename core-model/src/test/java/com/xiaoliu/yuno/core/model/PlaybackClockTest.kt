package com.xiaoliu.yuno.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackClockTest {
    @Test
    fun playingAdvancesFromAnchor() {
        val clock = PlaybackClock(10_000, 1_000, 1f, true, 200_000)
        assertEquals(10_500L, clock.positionAt(1_500))
    }

    @Test
    fun pausedNeverAdvances() {
        val clock = PlaybackClock(10_000, 1_000, 1f, false, 200_000)
        assertEquals(10_000L, clock.positionAt(9_000))
    }

    @Test
    fun speedScalesElapsedTime() {
        val clock = PlaybackClock(10_000, 1_000, 1.5f, true, 200_000)
        assertEquals(10_750L, clock.positionAt(1_500))
    }

    @Test
    fun positionIsClampedToDuration() {
        val clock = PlaybackClock(199_900, 0, 1f, true, 200_000)
        assertEquals(200_000L, clock.positionAt(5_000))
    }

    @Test
    fun negativeAnchorIsClampedToZero() {
        val clock = PlaybackClock(-100, 1_000, 1f, true, 0)
        assertEquals(0L, clock.positionAt(500))
    }

    @Test
    fun staleClockDoesNotRunBackward() {
        val clock = PlaybackClock(10_000, 2_000, 1f, true, 200_000)
        assertEquals(10_000L, clock.positionAt(1_000))
    }
}
