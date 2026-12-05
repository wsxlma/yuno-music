package com.xiaoliu.yuno.data.cache

import android.content.Context
import com.xiaoliu.yuno.core.model.Track
import com.xiaoliu.yuno.core.network.CachePref
import com.xiaoliu.yuno.core.network.Http
import com.xiaoliu.yuno.core.network.YunoLog
import com.xiaoliu.yuno.core.network.api.ApplePlaybackApi
import com.xiaoliu.yuno.core.network.api.isWidevinePlayable
import com.xiaoliu.yuno.core.network.api.keyLineOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * 歌曲缓存（用户钦定 2026-12-06）。
 *
 * 原理：Apple 全曲是 HLS（清单 + 加密 fMP4 分片，KEY 是清单内嵌的 data: key ID）。
 * 下载 = 取 lease 清单 → 把清单引用到的媒体文件全部落到本地目录 → 本地清单原样保存
 * （URI 改成同目录文件名）。播放时 [AppleStreamResolver] 优先返回本地清单的 file:// URI，
 * Media3 照常走 StreamRewriterDataSource → Widevine（授权仍需联网，但音频流量不再重复拉）。
 *
 * 单例：feature-detail / feature-search / data 三处都要用，按项目既有的偏好对象风格提供。
 */
object SongCache {

    data class Entry(
        val id: String,
        val title: String,
        val artist: String,
        val album: String,
        val artworkUrl: String,
        val bytes: Long,
        val savedAtMs: Long
    )

    data class Progress(
        val done: Int,
        val total: Int,
        val title: String,
        val failed: Int = 0,
        val lastError: String? = null,
        /** 1 = 第一遍全量；2 = 限流堆叠重跑；3 = 逐首补下 */
        val phase: Int = 1
    )

    private const val MANIFEST = "manifest.m3u8"
    private const val INDEX = "index.json"
    /** 解密转存后的明文音频（3.8.0-r） */
    private const val AUDIO_WAV = "audio.wav"

    // —— 限流友好的节奏（小刘钦定：宁可多等，也不频繁重试，避免账号被封）——
    /** 第一遍：歌与歌之间隔 8 秒 */
    private const val SPACING_MS = 8_000L
    /** 第二遍（把被限流的堆在一起重跑）开始前等 2 分钟，歌间隔 15 秒 */
    private const val BATCH_WAIT_MS = 120_000L
    private const val BATCH_SPACING_MS = 15_000L
    /** 第三遍（逐首补下）每首之前等 1 分钟 */
    private const val SINGLE_WAIT_MS = 60_000L

    @Volatile
    private var lastFailure: String? = null

    private val headers = mapOf(
        "User-Agent" to
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36",
        "Origin" to "https://music.apple.com",
        "Referer" to "https://music.apple.com/"
    )

    private val mutex = Mutex()

    private lateinit var root: File
    private lateinit var playbackApi: ApplePlaybackApi
    private lateinit var appContext: android.content.Context

    @Volatile
    private var initialized = false

    private val _entries = MutableStateFlow<List<Entry>>(emptyList())
    val entries: StateFlow<List<Entry>> = _entries.asStateFlow()

    private val _progress = MutableStateFlow<Progress?>(null)
    val progress: StateFlow<Progress?> = _progress.asStateFlow()

    fun init(context: Context, api: ApplePlaybackApi) {
        if (initialized) return
        appContext = context.applicationContext
        root = File(context.filesDir, "song_cache").apply { mkdirs() }
        playbackApi = api
        _entries.value = runCatching { loadIndex() }.getOrDefault(emptyList())
        initialized = true
    }

    fun totalBytes(): Long = _entries.value.sumOf { it.bytes }

    fun isCached(songId: String): Boolean =
        localAudio(songId) != null || localManifest(songId) != null

    /** 解密后的明文 WAV；存在则播放不需要任何授权（可真离线）。 */
    fun localAudio(songId: String): File? {
        if (!initialized) return null
        val f = File(File(root, songId), AUDIO_WAV)
        return f.takeIf { it.exists() && it.length() > 0 }
    }

    /** 本地清单；存在即可离线取流（授权另说）。 */
    fun localManifest(songId: String): File? {
        if (!initialized) return null
        val f = File(File(root, songId), MANIFEST)
        return f.takeIf { it.exists() && it.length() > 0 }
    }

    /**
     * 整张歌单缓存 —— 三段式，绝不硬刚 Apple 的限流：
     *   第一遍：完整过一遍，歌与歌之间留间隔；
     *   第二遍：把第一遍没下来的堆在一起，隔一段时间再整批跑；
     *   第三遍：还剩的逐首补下，每首之前等更久。
     * 单次请求**不重试**（频繁重试最容易触发封号）。
     */
    suspend fun downloadAll(tracks: List<Track>) {
        if (!initialized || tracks.isEmpty()) return
        val pending = tracks.toMutableList()
        var done = 0
        var failed = 0

        suspend fun runPass(list: List<Track>, phase: Int, spacing: Long) {
            list.forEachIndexed { index, track ->
                val ok = runCatching { download(track) }.getOrDefault(false)
                done++
                if (!ok) failed++
                _progress.value = Progress(
                    done = done,
                    total = tracks.size,
                    title = track.title,
                    failed = failed,
                    lastError = if (ok) null else lastFailure,
                    phase = phase
                )
                if (index < list.lastIndex) delay(spacing)
            }
        }

        _progress.value = Progress(0, tracks.size, "", phase = 1)
        runPass(pending.toList(), phase = 1, spacing = SPACING_MS)

        // 第二遍：只跑没下来的
        val round2 = pending.filterNot { isCached(it.id) }
        if (round2.isNotEmpty()) {
            delay(BATCH_WAIT_MS)
            runPass(round2, phase = 2, spacing = BATCH_SPACING_MS)
        }

        // 第三遍：还剩的逐首慢慢补
        val round3 = pending.filterNot { isCached(it.id) }
        if (round3.isNotEmpty()) {
            round3.forEach { track ->
                delay(SINGLE_WAIT_MS)
                runPass(listOf(track), phase = 3, spacing = 0L)
            }
        }

        delay(1500)
        _progress.value = null
    }

    /** 单首缓存：每个请求只打一次，失败就交给下一遍，不在原地重试。 */
    suspend fun download(track: Track): Boolean = mutex.withLock {
        if (!initialized) return@withLock false
        if (isCached(track.id)) return@withLock true

        val leaseUrl = playbackApi.fetchStreamUrl(
            songId = track.id,
            allowAtmos = com.xiaoliu.yuno.core.network.AudioQuality.dolbyAtmosEnabled,
            quality = CachePref.toAudioQuality()
        )
        if (leaseUrl == null) {
            lastFailure = "取流授权失败（可能被限流）"
            YunoLog.e("Cache", "lease failed ${track.title} (${track.id})")
            return@withLock false
        }

        val tmp = File(root, ".tmp_${track.id}")
        tmp.deleteRecursively()
        tmp.mkdirs()
        try {
            val manifestText = cacheManifest(leaseUrl, tmp, depth = 0)
            File(tmp, MANIFEST).writeText(manifestText, Charsets.UTF_8)

            // 解密转存：成功就只留明文 WAV（播放不再需要证书），失败则保留加密缓存兜底
            decryptIfPossible(tmp, manifestText, track.id)

            val finalDir = File(root, track.id)
            finalDir.deleteRecursively()
            if (!tmp.renameTo(finalDir)) {
                tmp.copyRecursively(finalDir, overwrite = true)
                tmp.deleteRecursively()
            }
            val bytes = finalDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            val entry = Entry(
                id = track.id,
                title = track.title,
                artist = track.artist,
                album = track.album,
                artworkUrl = track.artworkUrl,
                bytes = bytes,
                savedAtMs = System.currentTimeMillis()
            )
            _entries.value = _entries.value.filterNot { it.id == track.id } + entry
            saveIndex()
            YunoLog.d("Cache", "cached ${track.title} (${track.id}) ${bytes / 1024 / 1024}MB")
            true
        } catch (e: Exception) {
            runCatching { tmp.deleteRecursively() }
            lastFailure = e.message ?: e::class.simpleName
            YunoLog.e("Cache", "download failed ${track.title} (${track.id}): ${e.message}")
            false
        }
    }

    suspend fun delete(songId: String) = mutex.withLock {
        File(root, songId).deleteRecursively()
        _entries.value = _entries.value.filterNot { it.id == songId }
        saveIndex()
    }

    // ---------------- 解密转存 ----------------

    /**
     * 把刚下载好的加密分片解密成明文 WAV；成功就删掉加密文件与清单。
     * 3.8.3-r：首选 [OfflineDecryptor] 离线解文件（自解析 fMP4 + MediaDrm + MediaCodec，
     * 全程不碰播放器）；它对不上时才退回播放器链路兜底。
     * 都失败就什么都不删——保留加密缓存，播放链路照旧。
     */
    private suspend fun decryptIfPossible(dir: File, manifestText: String, adamId: String) {
        val manifest = File(dir, MANIFEST)
        if (!manifest.exists()) return
        // 清单总时长：解完用它核对落盘是否完整
        val expectedSeconds = Regex("#EXTINF:([0-9.]+)")
            .findAll(manifestText)
            .sumOf { it.groupValues[1].toDoubleOrNull() ?: 0.0 }
            .takeIf { it > 0 }
        val wav = File(dir, AUDIO_WAV)
        val ok = com.xiaoliu.yuno.core.playback.OfflineDecryptor.decryptToWav(
            dir,
            manifestText,
            adamId,
            wav,
            expectedSeconds
        ) || com.xiaoliu.yuno.core.playback.OfflineCapture.decodeToWav(
            appContext,
            android.net.Uri.fromFile(manifest).toString(),
            adamId,
            wav,
            expectedSeconds
        )
        if (!ok) return
        // 明文已落盘：加密文件与清单都不再需要
        dir.listFiles()?.forEach { if (it.name != AUDIO_WAV) it.delete() }
    }

    // ---------------- 清单与媒体下载 ----------------

    /** 递归处理清单：master 清单先跟随第一个 variant，再逐行重写为本地文件名。 */
    private suspend fun cacheManifest(url: String, dir: File, depth: Int): String {
        if (depth > 1) throw IOException("manifest nesting too deep")
        val text = getText(url)
        // FairPlay（skd:// + SAMPLE-AES）清单缓存下来也播不了，直接判失败，
        // 免得把一份解不了的加密文件写进磁盘（3.7.4-r 真机 65/65 失败根因）。
        if (!isWidevinePlayable(text)) {
            throw IOException("manifest is not Widevine-playable: ${keyLineOf(text)?.take(120)}")
        }
        if (text.contains("#EXT-X-STREAM-INF")) {
            val variant = text.lineSequence()
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
                ?: throw IOException("master playlist without variant")
            val variantUrl = resolve(url, variant)
            return cacheManifest(variantUrl, dir, depth + 1)
        }

        val out = StringBuilder()
        val names = HashMap<String, String>()
        val used = HashSet<String>()

        fun localName(resolved: String): String {
            names[resolved]?.let { return it }
            val raw = runCatching { java.net.URI(resolved).path }.getOrNull()
                ?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "asset"
            var name = raw.substringBefore('?')
            if (!used.add(name)) {
                name = "${used.size}_$name"
                used.add(name)
            }
            names[resolved] = name
            return name
        }

        for (rawLine in text.lineSequence()) {
            val line = rawLine.trimEnd('\r')
            when {
                line.startsWith("#EXT-X-KEY:") -> {
                    val uri = attr(line, "URI")
                    if (uri != null && !uri.startsWith("data:")) {
                        val resolved = resolve(url, uri)
                        val name = localName(resolved)
                        downloadFile(resolved, File(dir, name))
                        out.append(line.replace("URI=\"$uri\"", "URI=\"$name\""))
                    } else {
                        out.append(line)
                    }
                }
                line.startsWith("#EXT-X-MAP:") -> {
                    val uri = attr(line, "URI")
                    if (uri != null && !uri.startsWith("data:")) {
                        val resolved = resolve(url, uri)
                        val name = localName(resolved)
                        downloadFile(resolved, File(dir, name))
                        out.append(line.replace("URI=\"$uri\"", "URI=\"$name\""))
                    } else {
                        out.append(line)
                    }
                }
                line.isNotBlank() && !line.startsWith("#") -> {
                    val resolved = resolve(url, line.trim())
                    val name = localName(resolved)
                    downloadFile(resolved, File(dir, name))
                    out.append(name)
                }
                else -> out.append(line)
            }
            out.append('\n')
        }
        return out.toString()
    }

    private fun attr(line: String, key: String): String? =
        Regex("$key=\"([^\"]+)\"").find(line)?.groupValues?.getOrNull(1)

    private fun resolve(base: String, ref: String): String =
        runCatching { java.net.URI(base).resolve(ref).toString() }.getOrDefault(ref)

    private suspend fun downloadFile(url: String, target: File) = withContext(Dispatchers.IO) {
        if (target.exists() && target.length() > 0) return@withContext
        // 只允许 http(s)：skd:// 之类的 key URI 交给 OkHttp 会直接抛异常
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            throw IOException("unsupported scheme: ${url.take(60)}")
        }
        val request = Request.Builder().url(url).get().apply {
            headers.forEach { (k, v) -> header(k, v) }
        }.build()
        // 只打一次：失败不原地重试，交给 downloadAll 的下一遍
        Http.client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val body = resp.body ?: throw IOException("empty body")
            target.parentFile?.mkdirs()
            body.byteStream().use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
        }
    }

    /** 清单文本：同样只打一次。 */
    private suspend fun getText(url: String): String = Http.get(url, headers)

    // ---------------- 索引 ----------------

    private fun loadIndex(): List<Entry> {
        val f = File(root, INDEX)
        if (!f.exists()) return emptyList()
        val arr = JSONArray(f.readText())
        return (0 until arr.length()).mapNotNull { i ->
            runCatching {
                val o = arr.getJSONObject(i)
                Entry(
                    id = o.getString("id"),
                    title = o.optString("title"),
                    artist = o.optString("artist"),
                    album = o.optString("album"),
                    artworkUrl = o.optString("artworkUrl"),
                    bytes = o.optLong("bytes"),
                    savedAtMs = o.optLong("savedAtMs")
                )
            }.getOrNull()
        }
    }

    private fun saveIndex() {
        val arr = JSONArray()
        _entries.value.forEach { e ->
            arr.put(
                JSONObject()
                    .put("id", e.id)
                    .put("title", e.title)
                    .put("artist", e.artist)
                    .put("album", e.album)
                    .put("artworkUrl", e.artworkUrl)
                    .put("bytes", e.bytes)
                    .put("savedAtMs", e.savedAtMs)
            )
        }
        runCatching { File(root, INDEX).writeText(arr.toString(), Charsets.UTF_8) }
    }
}