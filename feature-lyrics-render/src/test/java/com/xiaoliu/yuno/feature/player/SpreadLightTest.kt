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

    /** 审计 #2：渐变跨度只跟字宽有关，跟字在行里的位置无关（局部坐标）。 */
    @Test
    fun gradientSpanIsLocalToTheGlyph() {
        val (start, end) = SpreadLight.gradientSpan(0.5f, 40f)
        assertTrue("span must sit inside the glyph's own box, got $start..$end", start > -40f && end < 40f * 1.7f)
        assertTrue(end > start)
    }

    /** 审计 #3：右缘不会被截断成 0，接近唱完时连续逼近全亮，不跳。 */
    @Test
    fun rightEdgeRampsSmoothlyToFullyLit() {
        assertEquals(0.74f, SpreadLight.alphaAt(0.9f, 1f), 0.02f)
        var prev = 0f
        for (i in 1..100) {
            val a = SpreadLight.alphaAt(i / 100f, 1f)
            assertTrue("right edge must not decrease (i=$i)", a >= prev - 0.0001f)
            assertTrue("right edge must not jump (i=$i, ${a - prev})", a - prev <= 0.04f)
            prev = a
        }
    }

    /** 绘制与断言同源：按 gradientSpan 线性插值得到的值就是 alphaAt。 */
    @Test
    fun alphaMatchesTheDrawnGradient() {
        val w = 36f
        for (progress in listOf(0.1f, 0.4f, 0.7f, 0.95f)) {
            val (start, end) = SpreadLight.gradientSpan(progress, w)
            for (k in 0..12) {
                val xPx = w * k / 12f
                val drawn = ((end - xPx) / (end - start)).coerceIn(0f, 1f)
                assertEquals(drawn, SpreadLight.alphaAt(progress, xPx / w), 0.0001f)
            }
        }
    }
}
