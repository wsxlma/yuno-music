package com.xiaoliu.yuno.core.network.lyrics

import com.xiaoliu.yuno.core.model.LyricLine
import com.xiaoliu.yuno.core.model.Word

/** QQ 音乐 QRC（逐字）解析：行 [start,duration]，字 (相对行 start,duration)。 */
object QrcParser {
    private val LINE = Regex("""\[(\d+),(\d+)](.*)""")
    private val WORD = Regex("""\((-?\d+),(-?\d+)\)""")

    fun parse(text: String): List<LyricLine>? {
        // QQ 的 lyric 字段是 XML 包一层，也可能直接给 QRC 文本。
        val content = Regex("""LyricContent="([\s\S]*)"""").find(text)
            ?.groupValues?.get(1) ?: text
        val out = ArrayList<LyricLine>()
        for (raw in content.lines()) {
            val m = LINE.matchEntire(raw.trim()) ?: continue
            val lineStart = m.groupValues[1].toLongOrNull() ?: continue
            val body = m.groupValues[3]
            val words = ArrayList<Word>()
            var plainStart = 0
            for (match in WORD.findAll(body)) {
                val plain = body.substring(plainStart, match.range.first)
                val ws = match.groupValues[1].toLongOrNull() ?: continue
                val dur = match.groupValues[2].toLongOrNull() ?: 0L
                if (plain.isNotEmpty()) {
                    words += Word(plain, lineStart + ws, lineStart + ws + dur)
                }
                plainStart = match.range.last + 1
            }
            if (words.isNotEmpty()) {
                // 3.4.0-r：只有一段时间的 QRC 行本质是**行级**（整行一个"字"）。
                //   以前一律标 isLineLevel=false，isWordLevel() 就把这种 QQ 歌词误判成逐字，
                //   AUTO 直接采用 → 逐字渲染器只有单字、行级渲染器又不接管，真机就是两边都不显示。
                //   现在单片段行按行级存，AUTO 会继续去 Apple 找真正的逐字；真没逐字时也能按行显示。
                out += LyricLine(
                    startMs = lineStart,
                    words = words,
                    isLineLevel = words.size <= 1
                )
            }
        }
        return out.ifEmpty { null }
    }
}
