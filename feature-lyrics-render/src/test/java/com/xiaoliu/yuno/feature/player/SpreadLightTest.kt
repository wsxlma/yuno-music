package com.xiaoliu.yuno.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpreadLightTest {
    @Test
    fun unsungCharacterHasNoLight() {
        assertEquals(0f, SpreadLight.alphaAt(0f, 0.5f), 0.0001f)
        assertEquals(0f, SpreadLight.alphaAt(0f, 0f), 0.0001f)
    }

    @Test
    fun finishedCharacterIsFullyLit() {
        for (x in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) {
            assertEquals(1f, SpreadLight.alphaAt(1f, x), 0.0001f)
        }
    }

    /** 「唱到的地方就是 10」：光头左边一律全亮，不再半亮。 */
    @Test
    fun sungPartIsFullyLitImmediately() {
        for (p in listOf(0.1f, 0.3f, 0.5f, 0.8f, 0.95f)) {
            for (k in 0..10) {
                val x = p * k / 10f
                assertEquals("p=$p x=$x", 1f, SpreadLight.alphaAt(p, x), 0.0001f)
            }
        }
    }

    /** 软边只在光头前面一小段，越过就是暗底。 */
    @Test
    fun unsungPartBeyondEdgeStaysDark() {
        val p = 0.4f
        assertEquals(0f, SpreadLight.alphaAt(p, p + SpreadLight.EDGE + 0.01f), 0.0001f)
        assertEquals(0f, SpreadLight.alphaAt(p, 0.95f), 0.0001f)
        val mid = SpreadLight.alphaAt(p, p + SpreadLight.EDGE / 2f)
        assertTrue(mid in 0.3f..0.7f)
    }

    @Test
    fun lightFallsOffMonotonicallyLeftToRight() {
        val samples = (0..40).map { it / 40f }
        for (progress in listOf(0.05f, 0.35f, 0.5f, 0.75f, 0.9f)) {
            val alphas = samples.map { SpreadLight.alphaAt(progress, it) }
            assertTrue("progress=$progress", alphas.zipWithNext().all { (a, b) -> a >= b - 0.0001f })
        }
    }

    /** 刚进字不凭空亮一块：亮区总面积随进度连续增长，从 0 开始。 */
    @Test
    fun litAreaGrowsContinuouslyFromZero() {
        fun area(p: Float) = (0..200).sumOf { SpreadLight.alphaAt(p, it / 200f).toDouble() } / 201.0
        assertTrue(area(0.01f) < 0.03)
        var prev = 0.0
        for (i in 1..100) {
            val a = area(i / 100f)
            assertTrue("i=$i", a >= prev - 0.0001)
            assertTrue("jump at i=$i", a - prev <= 0.03)
            prev = a
        }
    }

    @Test
    fun gradientSpanIsLocalToTheGlyph() {
        val (start, end) = SpreadLight.gradientSpan(0.5f, 40f)
        assertEquals(20f, start, 0.001f)
        assertTrue(end > start && end <= 40f * (0.5f + SpreadLight.EDGE) + 0.001f)
    }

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

    /** 放大与亮度解耦：短字也至少用 GROW_MIN_MS 平滑长大，不弹。 */
    @Test
    fun growIsSmoothAndHasMinimumDuration() {
        val start = 1000L
        val shortEnd = start + 60L
        assertEquals(0f, SpreadLight.growAt(start, start, shortEnd), 0.0001f)
        assertTrue(SpreadLight.growAt(shortEnd, start, shortEnd) < 0.2f)
        assertEquals(1f, SpreadLight.growAt(start + SpreadLight.GROW_MIN_MS, start, shortEnd), 0.0001f)
        var prev = 0f
        for (t in 0..SpreadLight.GROW_MIN_MS.toInt() step 8) {
            val g = SpreadLight.growAt(start + t, start, shortEnd)
            assertTrue(g >= prev - 0.0001f)
            assertTrue("t=$t jump ${g - prev}", g - prev <= 0.06f)
            prev = g
        }
    }

    /** 真机「求」字：当前句里唱到的部分第一帧就是 1，不等整行淡入。 */
    @Test
    fun sungPartOfCurrentLineIsFullyLitRegardlessOfFocus() {
        for (f in listOf(0f, 0.1f, 0.3f, 0.6f, 1f)) {
            assertEquals("focus=$f", 1f, SpreadLight.litAlpha(true, f), 0.0001f)
        }
    }

    @Test
    fun pastLineFadesBackToOtherDim() {
        assertEquals(SpreadLight.OTHER_DIM, SpreadLight.litAlpha(false, 0f), 0.0001f)
        assertEquals(1f, SpreadLight.litAlpha(false, 1f), 0.0001f)
    }

    /** 三档分明：其他句 < 当前句未唱 < 唱到；暗底连续过渡、不越档。 */
    @Test
    fun threeBrightnessTiersAreDistinctAndContinuous() {
        assertTrue(SpreadLight.OTHER_DIM < SpreadLight.CURRENT_DIM - 0.15f)
        assertTrue(SpreadLight.CURRENT_DIM < 0.6f)
        assertEquals(SpreadLight.OTHER_DIM, SpreadLight.dimAlpha(0f), 0.0001f)
        assertEquals(SpreadLight.CURRENT_DIM, SpreadLight.dimAlpha(1f), 0.0001f)
        var prev = SpreadLight.dimAlpha(0f)
        for (i in 1..50) {
            val a = SpreadLight.dimAlpha(i / 50f)
            assertTrue(a >= prev - 0.0001f && a - prev < 0.01f)
            prev = a
        }
    }
}
