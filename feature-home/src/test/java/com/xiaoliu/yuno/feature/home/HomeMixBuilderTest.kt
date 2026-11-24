package com.xiaoliu.yuno.feature.home

import com.xiaoliu.yuno.core.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeMixBuilderTest {
    private fun t(id: String, artist: String) =
        Track(id = id, title = id, artist = artist, album = "", artworkUrl = "", durationMs = 0L)

    private val pool = (0 until 60).map { t("s$it", if (it % 3 == 0) "孙燕姿" else "Other$it") }

    /** 审计 #6：雷达和七天的交集小于 50%（这里应当为 0）。 */
    @Test
    fun radarAndWeeklyDoNotOverlap() {
        val weekly = pool.filter { it.artist == "孙燕姿" }.take(8)
        val p = HomeMixBuilder.build(pool, weekly, setOf("孙燕姿"), daySeed = 20_000L)
        val overlap = p.radar.map { it.id }.intersect(p.weekly.map { it.id }.toSet())
        assertTrue("overlap=${overlap.size}", overlap.size * 2 < p.weekly.size.coerceAtLeast(1))
        assertTrue(p.radar.first().artist == "孙燕姿")
    }

    /** 没有历史就不生成七天卡，不拿随机歌充数。 */
    @Test
    fun noHistoryMeansNoWeeklyMix() {
        val p = HomeMixBuilder.build(pool, emptyList(), emptySet(), daySeed = 20_000L)
        assertTrue(p.weekly.isEmpty())
        assertTrue(p.daily.isNotEmpty() && p.radar.isNotEmpty())
    }

    @Test
    fun dailyIsStableWithinADayAndChangesNextDay() {
        val a = HomeMixBuilder.build(pool, emptyList(), emptySet(), 20_000L).daily
        val b = HomeMixBuilder.build(pool, emptyList(), emptySet(), 20_000L).daily
        val c = HomeMixBuilder.build(pool, emptyList(), emptySet(), 20_001L).daily
        assertEquals(a, b)
        assertTrue(a != c)
    }
}
