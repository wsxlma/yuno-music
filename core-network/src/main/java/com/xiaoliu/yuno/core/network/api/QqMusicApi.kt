package com.xiaoliu.yuno.core.network.api

import com.xiaoliu.yuno.core.network.Http
import com.xiaoliu.yuno.core.network.lyrics.QrcDecrypt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.IOException
import java.util.Base64

/** QQ 音乐：匿名搜索 + GetPlayLyricInfo 的 QRC 逐字歌词。 */
object QqMusicApi {
    data class Song(
        val id: Long,
        val mid: String,
        val title: String,
        val artist: String,
        val albumName: String,
        val durationMs: Long
    )

    private val json = Json { ignoreUnknownKeys = true }
    private const val URL = "https://u.y.qq.com/cgi-bin/musicu.fcg"
    private val HEADERS = mapOf(
        "User-Agent" to "okhttp/3.14.9",
        "Cookie" to "tmeLoginType=-1;"
    )

    private fun b64(s: String): String = Base64.getEncoder().encodeToString(s.toByteArray(Charsets.UTF_8))

    private fun comm() = buildJsonObject {
        put("ct", 11)
        put("cv", "1003006")
        put("v", "1003006")
        put("os_ver", "15")
        put("phonetype", "24122RKC7C")
        put("rom", "Redmi/miro/miro:15/AE3A.240806.005/OS2.0.102.0.VOMCNXM:user/release-keys")
        put("tmeAppID", "qqmusiclight")
        put("nettype", "NETWORK_WIFI")
        put("udid", "0")
        put("uid", "0")
    }

    private suspend fun request(method: String, module: String, param: JsonObject): JsonObject? {
        val payload = buildJsonObject {
            put("comm", comm())
            put("request", buildJsonObject {
                put("method", method)
                put("module", module)
                put("param", param)
            })
        }
        val text = Http.postJson(URL, payload.toString(), HEADERS)
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        if (root["code"]?.jsonPrimitive?.intOrNull != 0) return null
        val request = root["request"]?.jsonObject ?: return null
        if (request["code"]?.jsonPrimitive?.intOrNull != 0) return null
        return request["data"]?.jsonObject
    }

    /** 搜索并挑一首最匹配的歌；宁缺毋滥，标题/歌手至少一项匹配。 */
    suspend fun searchBestSong(title: String, artist: String, durationMs: Long): Song? = withContext(Dispatchers.IO) {
        val param = buildJsonObject {
            put("search_id", System.currentTimeMillis().toString())
            put("remoteplace", "search.android.keyboard")
            put("query", "$title $artist".trim().take(60))
            put("search_type", 7)
            put("num_per_page", 8)
            put("page_num", 1)
            put("highlight", 0)
            put("nqc_flag", 0)
            put("page_id", 1)
            put("grp", 1)
        }
        val data = request("DoSearchForQQMusicLite", "music.search.SearchCgiService", param)
            ?: return@withContext null
        val items = data["body"]?.jsonObject?.get("item_song")?.jsonArray ?: return@withContext null
        var best: Song? = null
        var bestScore = 0
        val cleanTitle = title.trim()
        val cleanArtist = artist.trim()
        for (el in items) {
            val obj = el as? JsonObject ?: continue
            val name = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val singers = obj["singer"]?.jsonArray?.mapNotNull {
                (it as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull
            }.orEmpty()
            val artistName = singers.joinToString(",")
            val album = obj["album"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty()
            val id = obj["id"]?.jsonPrimitive?.longOrNull ?: continue
            val mid = obj["mid"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val interval = obj["interval"]?.jsonPrimitive?.longOrNull ?: 0L
            var score = 0
            if (name == cleanTitle) score += 100
            else if (name.contains(cleanTitle) || cleanTitle.contains(name)) score += 60
            if (artistName.contains(cleanArtist) || cleanArtist.contains(artistName)) score += 40
            if (durationMs > 0 && interval > 0 && kotlin.math.abs(interval * 1000 - durationMs) < 5_000L) score += 30
            if (score > bestScore) {
                bestScore = score
                best = Song(id, mid, name, artistName, album, interval * 1000)
            }
        }
        best?.takeIf { bestScore >= 40 && it.mid.isNotBlank() }
    }

    /** 取 QRC 原文（已解密），不是逐字格式就返回 null。 */
    suspend fun fetchQrc(song: Song): String? = withContext(Dispatchers.IO) {
        val param = buildJsonObject {
            put("albumName", b64(song.albumName))
            put("crypt", 1)
            put("ct", 19)
            put("cv", 2111)
            put("interval", (song.durationMs / 1000L).toInt())
            put("lrc_t", 0)
            put("qrc", 1)
            put("qrc_t", 0)
            put("roma", 1)
            put("roma_t", 0)
            put("singerName", b64(song.artist))
            put("songID", song.id)
            put("songName", b64(song.title))
            put("trans", 1)
            put("trans_t", 0)
            put("type", 0)
        }
        val data = runCatching { request("GetPlayLyricInfo", "music.musichallSong.PlayLyricInfo", param) }
            .getOrNull() ?: return@withContext null
        val encrypted = data["lyric"]?.jsonPrimitive?.contentOrNull ?: return@withContext null
        runCatching { QrcDecrypt.decrypt(encrypted) }.getOrNull()
    }
}
