package com.xiaoliu.yuno.feature.home

import com.xiaoliu.yuno.core.model.Track

/**
 * 每日推荐 / 私人雷达 / 最近七天最常听 的选歌规则（纯计算，JVM 单测直接测）。
 *
 * 3.0.1-r（审计 #6）：
 *  * 最近七天 = 本地历史里 7 天内播放次数最多的歌；**没有历史就不出这张卡**，不拿随机歌充数。
 *  * 私人雷达 = 常听艺人的、但最近七天**没听过**的歌，再用资料库补足；
 *    和最近七天天然不重叠，两张卡不会再是同一份歌单。
 *  * 每日推荐 = 资料库按「日期 + id」稳定排序，一天内不变。
 */
internal object HomeMixBuilder {

    data class Picks(
        val daily: List<Track>,
        val radar: List<Track>,
        val weekly: List<Track>
    )

    fun build(
        pool: List<Track>,
        weeklyTop: List<Track>,
        topArtists: Set<String>,
        daySeed: Long,
        limit: Int = 40
    ): Picks {
        val distinctPool = pool.distinctBy { it.id }
        val daily = distinctPool.sortedBy { mixKey(daySeed, SALT_DAILY, it.id) }.take(limit)

        val heard = weeklyTop.mapTo(HashSet()) { it.id }
        val fresh = distinctPool.filter { it.id !in heard }
        val radarSource = fresh.ifEmpty { distinctPool }
        val (fromTopArtists, others) = radarSource.partition { it.artist in topArtists }
        val radar = (
            fromTopArtists.sortedBy { mixKey(daySeed, SALT_RADAR, it.id) } +
                others.sortedBy { mixKey(daySeed, SALT_RADAR_FILL, it.id) }
            ).take(limit)

        val weekly = weeklyTop.distinctBy { it.id }.take(limit)
        return Picks(daily = daily, radar = radar, weekly = weekly)
    }

    private const val SALT_DAILY = 0x0D41L
    private const val SALT_RADAR = 0x7AD4L
    private const val SALT_RADAR_FILL = 0xF111L

    /**
     * 按「日期 + 用途 + 曲目 id」得到稳定的排序键。
     *
     * 旧写法是把日期拼在 id 前面再做 `h*31+c`：前缀只给同长度 id 加一个相同的偏移，
     * 排序几乎不变，每日推荐天天是同一批。这里用 splitmix64 充分打散，同一天稳定、换天重洗。
     */
    fun mixKey(daySeed: Long, salt: Long, id: String): Long =
        splitMix64(splitMix64(daySeed * 0x9E3779B97F4A7C15uL.toLong() xor salt) xor id.hashCode().toLong())

    private fun splitMix64(x: Long): Long {
        var z = x + 0x9E3779B97F4A7C15uL.toLong()
        z = (z xor (z ushr 30)) * 0xBF58476D1CE4E5B9uL.toLong()
        z = (z xor (z ushr 27)) * 0x94D049BB133111EBuL.toLong()
        return z xor (z ushr 31)
    }
}
