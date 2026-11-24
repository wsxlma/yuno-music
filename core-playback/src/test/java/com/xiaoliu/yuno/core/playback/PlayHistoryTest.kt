package com.xiaoliu.yuno.core.playback

import com.xiaoliu.yuno.core.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class PlayHistoryTest {
    private fun t(id: String, artist: String = "A") =
        Track(id = id, title = id, artist = artist, album = "", artworkUrl = "", durationMs = 0L)

    /** 审计 #7：连播 3 首（含自动切歌），历史里正好 3 条，最新的在最前。 */
    @Test
    fun threeConsecutivePlaysGiveThreeEntries() {
        var e = emptyList<PlayHistoryStore.Entry>()
        val base = 1_000_000L
        listOf("a", "b", "c").forEachIndexed { i, id -> e = PlayHistory.append(e, t(id), base + i * 200_000L, 800) }
        assertEquals(listOf("c", "b", "a"), e.map { it.track.id })
    }

    @Test
    fun sameTrackWithinWindowIsRecordedOnce() {
        val first = PlayHistory.append(emptyList(), t("a"), 0L, 800)
        val again = PlayHistory.append(first, t("a"), PlayHistory.DEDUPE_WINDOW_MS - 1, 800)
        assertSame(first, again)
        val later = PlayHistory.append(first, t("a"), PlayHistory.DEDUPE_WINDOW_MS + 1, 800)
        assertEquals(2, later.size)
    }

    @Test
    fun historyIsCappedAtMax() {
        var e = emptyList<PlayHistoryStore.Entry>()
        repeat(10) { e = PlayHistory.append(e, t("id$it"), it * 1_000_000L, 5) }
        assertEquals(5, e.size)
        assertEquals("id9", e.first().track.id)
    }

    @Test
    fun topTracksCountsPlaysWithinWindowOnly() {
        val day = 24L * 60 * 60 * 1000
        val now = 30 * day
        val e = listOf(
            PlayHistoryStore.Entry(t("x"), now - 1 * day),
            PlayHistoryStore.Entry(t("y"), now - 2 * day),
            PlayHistoryStore.Entry(t("x"), now - 3 * day),
            PlayHistoryStore.Entry(t("old"), now - 9 * day),
        )
        assertEquals(listOf("x", "y"), PlayHistory.topTracks(e, 7, 10, now).map { it.id })
        assertEquals(3, PlayHistory.topArtists(e, 7, 10, now).single().plays)
    }
}
