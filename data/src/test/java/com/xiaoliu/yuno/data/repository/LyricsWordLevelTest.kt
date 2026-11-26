package com.xiaoliu.yuno.data.repository

import com.xiaoliu.yuno.core.model.LyricLine
import com.xiaoliu.yuno.core.model.Word
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsWordLevelTest {
    private fun wordLine(text: String) = LyricLine(
        startMs = 0L,
        words = listOf(Word(text, 0L, 500L)),
        isLineLevel = false
    )

    private fun lineLevel(text: String) = LyricLine(
        startMs = 0L,
        words = listOf(Word(text, 0L, 3000L)),
        isLineLevel = true
    )

    @Test fun allWordLinesAccepted() {
        assertTrue(isWordLevel(listOf(wordLine("晴天"), wordLine("周杰伦"))))
    }

    @Test fun plainLrcRejected() {
        assertFalse(isWordLevel(listOf(lineLevel("晴天"), lineLevel("周杰伦"))))
    }

    @Test fun majorityWordLinesAccepted() {
        assertTrue(isWordLevel(listOf(wordLine("一"), wordLine("二"), lineLevel("三"))))
    }

    @Test fun fewEnhancedLinesRejected() {
        assertFalse(isWordLevel(listOf(wordLine("一"), lineLevel("二"), lineLevel("三"))))
    }
}
