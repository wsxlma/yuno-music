package com.xiaoliu.yuno.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsTimelineGapTest {
    private fun line(start: Long, end: Long, text: String = "字") =
        LyricLine(startMs = start, words = listOf(Word(text, start, end)))

    private val timeline = LyricsTimeline(
        listOf(
            line(3_000, 4_000),
            line(10_000, 11_000),   // 与上一句间隔 6s → 间奏
            line(13_000, 14_000)    // 间隔 2s → 不算
        )
    )

    @Test
    fun introRunsFromZeroToFirstLine() {
        assertEquals(LyricGap(0, 3_000, 0), timeline.gapAt(0))
        assertEquals(LyricGap(0, 3_000, 0), timeline.gapAt(2_999))
        assertNull(timeline.gapAt(3_000))
    }

    @Test
    fun longInterludeIsAGapShortOneIsNot() {
        assertEquals(LyricGap(4_000, 10_000, 1), timeline.gapAt(5_000))
        assertNull(timeline.gapAt(10_000))
        assertNull(timeline.gapAt(12_000))
        assertEquals(2, timeline.gaps.size)
    }

    @Test
    fun shortIntroHasNoDots() {
        val t = LyricsTimeline(listOf(line(500, 1_000)))
        assertTrue(t.gaps.isEmpty())
        assertNull(t.gapAt(100))
    }
}
