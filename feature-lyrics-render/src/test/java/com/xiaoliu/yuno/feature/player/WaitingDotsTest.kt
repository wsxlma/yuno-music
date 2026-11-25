package com.xiaoliu.yuno.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WaitingDotsTest {
    private val start = 2_000L
    private val end = 14_000L          // D = 12s
    private val d = end - start

    @Test
    fun eachDotIsFullyLitAtItsQuarter() {
        assertEquals(1f, WaitingDots.level(0, start + d / 4, start, end), 1e-4f)
        assertEquals(1f, WaitingDots.level(1, start + d / 2, start, end), 1e-4f)
        assertEquals(1f, WaitingDots.level(2, start + d * 3 / 4, start, end), 1e-4f)
        // 前一颗没亮满之前，后一颗还没开始
        assertEquals(0f, WaitingDots.level(1, start + d / 4, start, end), 1e-4f)
        assertEquals(0f, WaitingDots.level(2, start + d / 2, start, end), 1e-4f)
    }

    @Test
    fun levelsNeverGoDown() {
        for (i in 0..2) {
            var prev = 0f
            var pos = start
            while (pos <= end) {
                val v = WaitingDots.level(i, pos, start, end)
                assertTrue("dot $i dropped at $pos", v + 1e-6f >= prev)
                prev = v
                pos += 37
            }
        }
    }

    @Test
    fun goneTheMomentTheFirstLineStarts() {
        assertEquals(0f, WaitingDots.presence(end, start, end), 0f)
        assertEquals(1f, WaitingDots.presence(start + d / 2, start, end), 0f)
        assertEquals(0f, WaitingDots.presence(start, start, end), 0f)
    }

    @Test
    fun breathStaysInRange() {
        for (t in 0L..4_000L step 50) {
            val s = WaitingDots.breath(start + t, start)
            assertTrue(s in 1f..WaitingDots.BREATH_SCALE + 1e-4f)
        }
        assertEquals(1f, WaitingDots.breath(start, start), 1e-4f)
    }
}
