package com.xiaoliu.yuno.feature.detail

import com.xiaoliu.yuno.core.ui.transition.HeroBackdropImage
import com.xiaoliu.yuno.core.ui.transition.LocalDetailClosing
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xiaoliu.yuno.core.ui.component.rememberArtworkPalette
import com.xiaoliu.yuno.data.cache.SongCache
import com.xiaoliu.yuno.core.ui.theme.YunoTextSecondary
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource

// ============================================================================
// 歌单详情 —— 3.7.4-r 起与专辑详情完全同一套设计语言（CollectionDetail 共享件）：
//   满宽封面头图 + 居中标题块 + 三键操作行（随机 / 白色播放胶囊 / 下载）+ 主题色歌曲行。
// ============================================================================

@OptIn(ExperimentalHazeApi::class)
@Composable
fun PlaylistDetailScreen(
    vm: PlaylistDetailViewModel,
    onBack: () -> Unit,
    hazeState: HazeState,
    modifier: Modifier = Modifier
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val detail = state.detail
    val palette = rememberArtworkPalette(detail?.playlist?.artworkUrl)
    val pageTheme = com.xiaoliu.yuno.core.ui.theme.ArtworkTheme.from(palette.edge)
    val cacheProgress by SongCache.progress.collectAsStateWithLifecycle()

    Box(
        modifier
            .fillMaxSize()
            .hazeSource(hazeState)
            .background(pageTheme.background)
    ) {
        HeroBackdropImage(detail?.playlist?.artworkUrl.orEmpty(), Modifier.fillMaxSize())
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to pageTheme.background.copy(alpha = 0.50f),
                        0.20f to pageTheme.background.copy(alpha = 0.55f),
                        0.55f to pageTheme.background.copy(alpha = 0.68f),
                        1f to pageTheme.background.copy(alpha = 0.84f)
                    )
                )
        )

        val listState = rememberLazyListState()
        val closingLambda = LocalDetailClosing.current
        LaunchedEffect(Unit) {
            snapshotFlow { closingLambda() }.collect { closing ->
                if (closing) runCatching { listState.scrollToItem(0) }
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 168.dp)
        ) {
            item(key = "hero") {
                CollectionHero(
                    artworkUrl = detail?.playlist?.artworkUrl.orEmpty(),
                    theme = pageTheme.background,
                    onBack = onBack
                )
            }

            item(key = "head") {
                CollectionHead(
                    title = detail?.playlist?.name.orEmpty(),
                    artist = detail?.playlist?.curator.orEmpty(),
                    meta = buildPlaylistMeta(state)
                )
            }

            item(key = "actions") {
                CollectionActions(
                    onShuffle = { vm.playAll(shuffle = true) },
                    onPlay = { vm.playAll(shuffle = false) },
                    trailingIcon = Icons.Rounded.Download,
                    trailingDescription = "缓存整张歌单",
                    onTrailing = { vm.downloadAll() }
                )
            }

            val p = cacheProgress
            if (p != null) {
                item(key = "cache_progress") { CacheProgressRow(p) }
            }

            when {
                state.loading -> item(key = "loading") { PldLoading() }
                state.error != null -> item(key = "error") { PldHintText(state.error.orEmpty()) }
                detail != null && detail.tracks.isEmpty() ->
                    item(key = "empty") { PldHintText("这个歌单还没有歌") }
                detail != null -> itemsIndexed(
                    items = detail.tracks,
                    key = { _, t -> t.id }
                ) { index, track ->
                    CollectionTrackRow(
                        track = track,
                        index = index + 1,
                        theme = pageTheme.background,
                        onClick = { vm.playTrack(track) },
                        onPlayNext = { vm.playNext(track) },
                        onAddToQueue = { vm.addToQueue(track) }
                    )
                }
            }
        }
    }
}

@Composable
private fun CacheProgressRow(p: SongCache.Progress) {
    val phaseLabel = when (p.phase) {
        1 -> "第一遍"
        2 -> "限流重跑"
        else -> "逐首补下"
    }
    val text = if (p.done < p.total) {
        "正在缓存 $phaseLabel ${p.done}/${p.total}：${p.title}"
    } else {
        "缓存完成（失败 ${p.failed}）"
    }
    Text(
        text = text,
        color = Color.White.copy(alpha = 0.72f),
        fontSize = 13.sp,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp, vertical = 4.dp)
    )
    p.lastError?.takeIf { it.isNotBlank() }?.let { err ->
        Text(
            text = "最近失败原因：$err",
            color = Color.White.copy(alpha = 0.55f),
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 28.dp)
        )
    }
}

private fun buildPlaylistMeta(state: PlaylistDetailUiState): String {
    val detail = state.detail ?: return ""
    val count = if (detail.playlist.trackCount > 0) {
        detail.playlist.trackCount
    } else {
        detail.tracks.size
    }
    return if (count > 0) "$count 首" else ""
}

@Composable
private fun PldLoading() {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        com.xiaoliu.yuno.core.ui.component.YunoLoadingCircle()
        Text(
            text = "正在加载…",
            color = YunoTextSecondary,
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
private fun PldHintText(text: String) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = YunoTextSecondary,
            style = MaterialTheme.typography.bodyMedium
        )
    }
}