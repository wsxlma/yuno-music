package com.xiaoliu.yuno.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.xiaoliu.yuno.core.model.Album
import com.xiaoliu.yuno.core.model.HomeMix
import com.xiaoliu.yuno.core.model.HomeMixKind
import com.xiaoliu.yuno.core.model.HomeSection
import com.xiaoliu.yuno.core.model.Track
import com.xiaoliu.yuno.core.playback.PlayHistoryStore
import com.xiaoliu.yuno.core.playback.PlaybackController
import com.xiaoliu.yuno.data.repository.CatalogRepository
import com.xiaoliu.yuno.data.repository.HomeCache
import com.xiaoliu.yuno.data.repository.LibraryRepository
import com.xiaoliu.yuno.data.repository.LocalCache
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeUiState(
    val loading: Boolean = true,
    val sections: List<HomeSection> = emptyList(),
    val error: String? = null
)

class HomeViewModel(
    private val catalog: CatalogRepository,
    private val library: LibraryRepository,
    private val history: PlayHistoryStore,
    private val cache: LocalCache,
    private val controller: PlaybackController
) : ViewModel() {

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    /**
     * cache-first（真机需求：不要每次进 App 都从零加载）：
     *   ① 磁盘缓存立即上屏（秒开、无 loading）
     *   ② 后台刷新网络结果 → 回写缓存 → 替换展示；失败且无缓存兜底才报错
     */
    fun refresh() {
        viewModelScope.launch {
            val cached = runCatching { cache.read("home") }.getOrNull()
                ?.let { runCatching { HomeCache.parse(it) }.getOrNull() }
            if (!cached.isNullOrEmpty()) {
                _state.update { it.copy(loading = false, sections = cached) }
            } else {
                _state.update { it.copy(loading = true) }
            }
            _state.update { it.copy(error = null) }

            runCatching { catalog.homeSections() }
                .onSuccess { sections ->
                    val enriched = buildMixes(sections)
                    cache.write("home", HomeCache.serialize(enriched))
                    _state.update { it.copy(loading = false, sections = enriched, error = null) }
                }
                .onFailure { e ->
                    _state.update {
                        it.copy(
                            loading = false,
                            // 有缓存兜底时不打断展示，只在没内容时才提示
                            error = if (it.sections.isEmpty())
                                (e.message ?: "加载失败，检查网络或登录状态")
                            else null
                        )
                    }
                }
        }
    }

    /**
     * 每日推荐 / 私人雷达 / 最近七天最常听。
     *
     * 数据不依赖新的 Apple 推荐端点：
     *   · 每日推荐 —— 资料库歌曲按「日期 + id」稳定排序，每天换一批但一天内不变；
     *   · 私人雷达 —— 常听艺人的、最近七天没听过的歌，资料库补足；
     *   · 最近七天最常听 —— 完全来自本地 [PlayHistoryStore]，没有历史就不出卡。
     * 选歌规则见 [HomeMixBuilder]。
     */
    private suspend fun buildMixes(sections: List<HomeSection>): List<HomeSection> {
        val recent = sections.filterIsInstance<HomeSection.RecentPlays>().flatMap { it.tracks }
        val libraryTracks = runCatching { library.librarySongs() }.getOrDefault(emptyList())
        val pool = (libraryTracks + recent).distinctBy { it.id }
        if (pool.isEmpty()) return sections

        val topArtists = runCatching { history.topArtists(days = 7, limit = 8) }.getOrDefault(emptyList())
        val weeklyTop = runCatching { history.topTracks(days = 7, limit = 40) }.getOrDefault(emptyList())
        val picks = HomeMixBuilder.build(
            pool = pool,
            weeklyTop = weeklyTop,
            topArtists = topArtists.map { it.name }.toSet(),
            daySeed = LocalDate.now().toEpochDay()
        )
        val dailyTracks = picks.daily
        val radarTracks = picks.radar
        val weeklyTracks = picks.weekly

        val daily = dailyTracks.takeIf { it.isNotEmpty() }?.let {
            HomeMix(
                kind = HomeMixKind.DAILY,
                title = "每日推荐",
                subtitle = it.map { t -> t.artist }.distinct().take(4).joinToString("，"),
                artworkUrl = it.first().artworkUrl,
                tracks = it
            )
        }
        val radar = radarTracks.takeIf { it.isNotEmpty() }?.let {
            HomeMix(
                kind = HomeMixKind.RADAR,
                title = "私人雷达",
                subtitle = it.map { t -> t.artist }.distinct().take(4).joinToString("，"),
                artworkUrl = it.first().artworkUrl,
                tracks = it
            )
        }
        val weekly = weeklyTracks.takeIf { it.isNotEmpty() }?.let {
            val lead = topArtists.firstOrNull()
            HomeMix(
                kind = HomeMixKind.WEEKLY,
                title = "最近七天最常听",
                subtitle = if (lead != null) "${lead.name} 与类似艺人" else "你最近常听的歌",
                artworkUrl = lead?.artworkUrl?.takeIf(String::isNotBlank) ?: it.first().artworkUrl,
                tracks = it
            )
        }

        val out = sections.toMutableList()
        if (daily != null || radar != null) {
            out.add(0, HomeSection.Highlights("为你而设", daily, radar))
        }
        if (weekly != null) {
            val recentIndex = out.indexOfFirst { it is HomeSection.RecentPlays }
            out.add(if (recentIndex >= 0) recentIndex + 1 else out.size, HomeSection.Weekly("最近七天", weekly))
        }
        return out
    }

    /** 混合集整集播放（每日推荐 / 私人雷达 / 最近七天最常听）。 */
    fun playMix(tracks: List<Track>, shuffle: Boolean) {
        if (tracks.isEmpty()) return
        viewModelScope.launch {
            controller.playQueue(if (shuffle) tracks.shuffled() else tracks, 0)
        }
    }

    /** 点某首歌 → 以所在货架为队列开播 */
    fun playTrack(track: Track, queue: List<Track>) {
        viewModelScope.launch {
            val q = queue.ifEmpty { listOf(track) }
            val index = q.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
            controller.playQueue(q, index)
        }
    }

    /** 点专辑卡 → 拉曲目整张播放 */
    fun playAlbum(album: Album) {
        viewModelScope.launch {
            catalog.albumDetail(album.id)?.let { detail ->
                controller.playQueue(detail.tracks, 0)
            }
        }
    }
}
