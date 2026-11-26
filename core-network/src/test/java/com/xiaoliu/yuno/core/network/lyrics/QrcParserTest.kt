package com.xiaoliu.yuno.core.network.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class QrcParserTest {
    @Test
    fun parsesWordTimestamps() {
        val qrc = """
            <QrcInfos><LyricInfo LyricContent="[ti:晴天]
[0,2250]晴(0,160)天(160,160) (320,160)周(800,160)杰(960,160)伦(1120,160)
[2250,2250]下(2250,450)一(2700,450)句(3150,450)"/>
        """.trimIndent()
        val lines = QrcParser.parse(qrc)
        assertNotNull(lines)
        require(lines != null)
        assertEquals(2, lines.size)
        assertEquals("晴天 周杰伦", lines[0].plainText)
        assertEquals(0L, lines[0].words[0].startMs)
        assertEquals(160L, lines[0].words[0].endMs)
        assertEquals(160L, lines[0].words[1].startMs)
        assertEquals(320L, lines[0].words[1].endMs)
        assertEquals(2250L, lines[1].startMs)
        assertEquals(false, lines[0].isLineLevel)
    }

    @Test
    fun singleSegmentLineIsLineLevel() {
        // QQ 有些歌只给整行一个时间段：必须当行级，不能冒充逐字
        val qrc = """
            <QrcInfos><LyricInfo LyricContent="[0,3000]晴天(0,3000)
[3000,2500]周杰伦(3000,2500)"/>
        """.trimIndent()
        val lines = QrcParser.parse(qrc)
        assertNotNull(lines)
        require(lines != null)
        assertEquals(2, lines.size)
        assertEquals(true, lines[0].isLineLevel)
        assertEquals(true, lines[1].isLineLevel)
        assertEquals("晴天", lines[0].plainText)
    }
}
