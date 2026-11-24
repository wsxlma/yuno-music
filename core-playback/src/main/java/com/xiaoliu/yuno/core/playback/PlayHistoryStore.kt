package com.xiaoliu.yuno.core.playback

import android.content.Context
import com.xiaoliu.yuno.core.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * 本地播放历史（最近 7 天最常听的数据源）。
 *
 * 只记录真正开始播放的曲目，按时间倒序保留最近 800 条；
 * 同一首歌短时间内重复播放只记一次（5 分钟窗口），避免拖动进度条刷次数。
 *
 * 3.0.1-r（审计 #7）：
 *  * 记录点从 `playQueue` 挪到播放器的媒体切换回调，自动切歌、上一首/下一首都算；
 *  * 读写全部在 IO 线程，内存里留一份解析好的列表，点歌不再整份解析 800 条 JSON。
 */
class PlayHistoryStore(context: Context) {

    data class Entry(val track: Track, val playedAt: Long)

    data class ArtistCount(val name: String, val plays: Int, val artworkUrl: String)

    private val prefs = context.applicationContext
        .getSharedPreferences("yuno_play_history", Context.MODE_PRIVATE)

    private val mutex = Mutex()
    private var cache: List<Entry>? = null

    suspend fun record(track: Track, now: Long = System.currentTimeMillis()) {
        if (track.id.isBlank()) return
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val before = loadLocked()
                val after = PlayHistory.append(before, track, now, MAX_ENTRIES)
                if (after !== before) {
                    cache = after
                    prefs.edit().putString(KEY, encode(after)).apply()
                }
            }
        }
    }

    suspend fun entries(): List<Entry> = withContext(Dispatchers.IO) { mutex.withLock { loadLocked() } }

    suspend fun topArtists(days: Int = 7, limit: Int = 6, now: Long = System.currentTimeMillis()) =
        PlayHistory.topArtists(entries(), days, limit, now)

    suspend fun topTracks(days: Int = 7, limit: Int = 40, now: Long = System.currentTimeMillis()) =
        PlayHistory.topTracks(entries(), days, limit, now)

    private fun loadLocked(): List<Entry> = cache ?: decode(prefs.getString(KEY, null)).also { cache = it }

    private fun encode(entries: List<Entry>): String {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(JSONObject().apply {
                put("id", entry.track.id)
                put("title", entry.track.title)
                put("artist", entry.track.artist)
                put("album", entry.track.album)
                put("artwork", entry.track.artworkUrl)
                put("duration", entry.track.durationMs)
                put("at", entry.playedAt)
            })
        }
        return array.toString()
    }

    private fun decode(raw: String?): List<Entry> = runCatching {
        if (raw == null) return emptyList()
        val array = JSONArray(raw)
        buildList {
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                add(
                    Entry(
                        Track(
                            id = o.optString("id"),
                            title = o.optString("title"),
                            artist = o.optString("artist"),
                            album = o.optString("album"),
                            artworkUrl = o.optString("artwork"),
                            durationMs = o.optLong("duration")
                        ),
                        o.optLong("at")
                    )
                )
            }
        }
    }.getOrDefault(emptyList())

    private companion object {
        const val KEY = "entries"
        const val MAX_ENTRIES = 800
    }
}

/** 播放历史的纯计算部分（不碰 Android，JVM 单测直接测）。 */
object PlayHistory {
    const val DEDUPE_WINDOW_MS = 5 * 60_000L
    private const val DAY_MS = 24L * 60 * 60 * 1000

    /** 新条目插到最前；同一首 5 分钟内重复不记，返回原列表（同一引用）。 */
    fun append(
        entries: List<PlayHistoryStore.Entry>,
        track: Track,
        now: Long,
        max: Int
    ): List<PlayHistoryStore.Entry> {
        val last = entries.firstOrNull()
        if (last != null && last.track.id == track.id && now - last.playedAt < DEDUPE_WINDOW_MS) return entries
        return (listOf(PlayHistoryStore.Entry(track, now)) + entries).take(max)
    }

    fun topArtists(
        entries: List<PlayHistoryStore.Entry>,
        days: Int,
        limit: Int,
        now: Long
    ): List<PlayHistoryStore.ArtistCount> {
        val since = now - days * DAY_MS
        return entries.asSequence()
            .filter { it.playedAt >= since && it.track.artist.isNotBlank() }
            .groupBy { it.track.artist }
            .map { (artist, list) ->
                PlayHistoryStore.ArtistCount(artist, list.size, list.first().track.artworkUrl)
            }
            .sortedByDescending { it.plays }
            .take(limit)
    }

    /** 最近 [days] 天按播放次数排序的歌（次数相同按最近一次播放）。 */
    fun topTracks(
        entries: List<PlayHistoryStore.Entry>,
        days: Int,
        limit: Int,
        now: Long
    ): List<Track> {
        val since = now - days * DAY_MS
        return entries.asSequence()
            .filter { it.playedAt >= since }
            .groupBy { it.track.id }
            .values
            .sortedWith(compareByDescending<List<PlayHistoryStore.Entry>> { it.size }
                .thenByDescending { list -> list.maxOf { it.playedAt } })
            .map { it.first().track }
            .take(limit)
    }
}
