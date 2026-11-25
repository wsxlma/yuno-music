package com.xiaoliu.yuno.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LineMotionTest {
    @Test
    fun startsAtOldPositionAndSettles() {
        assertEquals(1f, LineMotion.remaining(0, 5, 5), 1e-4f)
        assertEquals(0f, LineMotion.remaining(LineMotion.SETTLE_MS + 400, 9, 5), 0f)
    }

    @Test
    fun lowerRowsLag() {
        // 目标行下面的行在延迟里一动不动
        assertEquals(1f, LineMotion.remaining(30, 6, 5), 0f)
        // 同一时刻，越往下剩得越多（惯性）
        val a = LineMotion.remaining(120, 5, 5)
        val b = LineMotion.remaining(120, 7, 5)
        assertTrue(b > a)
    }

    @Test
    fun overshootsALittle() {
        var min = 1f
        for (t in 0L..1_200L step 5) min = minOf(min, LineMotion.remaining(t, 5, 5))
        assertTrue("应该有回弹", min < 0f)
        assertTrue("回弹不能太夸张", min > -0.12f)
    }
}
