package com.xiaoliu.yuno.feature.detail

import com.xiaoliu.yuno.core.ui.transition.HeroBackdropImage
import com.xiaoliu.yuno.core.ui.transition.reportCoverHeight
import com.xiaoliu.yuno.core.ui.transition.LocalDetailClosing
import com.xiaoliu.yuno.core.ui.transition.LocalDetailReveal
import com.xiaoliu.yuno.core.ui.transition.detailReveal
import coil3.compose.AsyncImage
import coil3.compose.rememberAsyncImagePainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.blur
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.background
import com.xiaoliu.yuno.core.ui.formatDuration
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xiaoliu.yuno.core.ui.component.ArtworkImage
import com.xiaoliu.yuno.core.ui.component.GlassIconButton
import com.xiaoliu.yuno.core.ui.component.TrackRow
import com.xiaoliu.yuno.core.ui.component.YunoLoadingCircle
import com.xiaoliu.yuno.core.ui.component.rememberArtworkPalette
import com.xiaoliu.yuno.core.ui.component.rememberLiquidGlassStyle
import com.xiaoliu.yuno.core.ui.theme.YunoInk
import com.xiaoliu.yuno.core.ui.theme.YunoTextSecondary
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.hazeGlass
import dev.chrisbanes.haze.hazeSource

// ============================================================================
// 歌单详情 —— 与专辑详情同工艺（M3 质感 + 液态玻璃信息卡）：
//   · 资料库歌单点进来 → 封面头图 + 信息卡 + 曲目列表
//   · 「播放全部 / 随机播放」直接整单入队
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

    Box(
        modifier
            .fillMaxSize()
            .hazeSource(hazeState)
    ) {
        // 3.0.4-r：底色与专辑页同一套取色（封面底部种子 + 深色档降饱和）
        val pageTheme = com.xiaoliu.yuno.core.ui.theme.ArtworkTheme.from(palette.edge)
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to pageTheme.backgroundTop,
                        0.55f to pageTheme.backgroundTop,
                        1f to YunoInk
                    )
                )
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            // 底部留出迷你播放器的高度（64dp 胶囊 + 间距 + 导航栏），
            // 否则最后一首歌会被控制器永久挡住、点不到
            contentPadding = PaddingValues(bottom = 140.dp)
        ) {
            item(key = "hero") {
                PldHero(
                    artworkUrl = detail?.playlist?.artworkUrl.orEmpty(),
                    theme = pageTheme.background,
                    onBack = onBack,
                    hazeState = hazeState
                )
            }

            item(key = "head") {
                PldTitleBlock(
                    title = detail?.playlist?.name.orEmpty(),
                    curator = detail?.playlist?.curator.orEmpty(),
                    meta = buildPlaylistMeta(state)
                )
            }

            item(key = "actions") { PldActionRow(vm = vm, hazeState = hazeState) }

            when {
                state.loading -> item(key = "loading") { PldLoading() }
                state.error != null -> item(key = "error") { PldHintText(state.error.orEmpty()) }
                detail != null && detail.tracks.isEmpty() ->
                    item(key = "empty") { PldHintText("这个歌单还没有歌") }
                detail != null -> itemsIndexed(
                    items = detail.tracks,
                    key = { _, t -> t.id }
                ) { index, track ->
                    TrackRow(
                        track = track,
                        onClick = { vm.playTrack(track) },
                        modifier = Modifier.padding(horizontal = 12.dp),
                        leadingIndex = index + 1,
                        leadingArtwork = true,
                        trailingText = formatDuration(track.durationMs),
                        onAddToQueue = { vm.addToQueue(it) },
                        onPlayNext = { vm.playNext(it) }
                    )
                }
            }
        }
    }
}

/**
 * 歌单页顶部（3.0.4-r，与专辑页 / 集合页同一版式）。
 * 封面满宽 1:1 从屏幕最顶开始（状态栏图标浮在图上）；底下同图放大重模糊 + 主题色渐变；
 * 清晰封面底部 30% 用 DstIn 渐隐进模糊底。替换掉旧版中间那个圆角方框 + 玻璃信息卡。
 */
@Composable
private fun PldHero(
    artworkUrl: String,
    theme: Color,
    onBack: () -> Unit,
    hazeState: HazeState
) {
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val detailMask = LocalDetailReveal.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val coverSize = maxWidth
        // 3.0.9-r：封面按图片真实长宽比铺开，不再固定 1:1（竖版封面会被裁掉上下）
        val probe = rememberAsyncImagePainter(artworkUrl)
        val intrinsic = probe.intrinsicSize
        val aspect = if (intrinsic.width > 0f && intrinsic.height > 0f) {
            intrinsic.width / intrinsic.height
        } else 1f
        val coverHeight = coverSize / aspect.coerceIn(0.72f, 1f)
        Box(
            Modifier
                .fillMaxWidth()
                .height(coverHeight + 48.dp)
                .clipToBounds()
        ) {
            HeroBackdropImage(artworkUrl, Modifier.fillMaxSize())
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to theme.copy(alpha = 0.30f),
                            0.62f to theme.copy(alpha = 0.45f),
                            0.90f to theme.copy(alpha = 0.90f),
                            1f to theme
                        )
                    )
            )
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(coverHeight)
                    .reportCoverHeight()
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to Color.Black,
                                0.74f to Color.Black,
                                1f to Color.Black.copy(alpha = 1f - detailMask().coerceIn(0f, 1f))
                            ),
                            blendMode = BlendMode.DstIn
                        )
                    }
            ) {
                AsyncImage(
                    model = artworkUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(statusTop + 56.dp)
                    .detailReveal()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.42f),
                            1f to Color.Transparent
                        )
                    )
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .detailReveal()
                    .statusBarsPadding()
                    .padding(start = 14.dp, top = 12.dp)
            ) {
                GlassIconButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    onClick = onBack,
                    hazeState = hazeState
                )
            }
        }
    }
}

@Composable
private fun PldTitleBlock(title: String, curator: String, meta: String) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = title,
            color = Color.White,
            fontSize = MaterialTheme.typography.headlineSmall.fontSize,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
        if (curator.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = curator,
                color = Color.White.copy(alpha = 0.78f),
                fontSize = MaterialTheme.typography.bodyLarge.fontSize,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (meta.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = meta,
                color = Color.White.copy(alpha = 0.5f),
                fontSize = MaterialTheme.typography.bodySmall.fontSize,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun PldActionRow(vm: PlaylistDetailViewModel, hazeState: HazeState) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        PldPillAction(
            text = "播放全部",
            icon = Icons.Rounded.PlayArrow,
            onClick = { vm.playAll(shuffle = false) },
            hazeState = hazeState,
            modifier = Modifier.weight(1f)
        )
        PldPillAction(
            text = "随机播放",
            icon = Icons.Rounded.Shuffle,
            onClick = { vm.playAll(shuffle = true) },
            hazeState = hazeState,
            modifier = Modifier.weight(1f)
        )
    }
}

@OptIn(ExperimentalHazeApi::class)
@Composable
private fun PldPillAction(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    hazeState: HazeState,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(999.dp)
    val style = rememberLiquidGlassStyle(shape = shape)
    Row(
        modifier = modifier
            .height(46.dp)
            .hazeGlass(
                input = HazeInput.Backdrop(hazeState),
                style = style
            )
            .clip(shape)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text = text,
            color = Color.White,
            fontSize = MaterialTheme.typography.labelLarge.fontSize,
            fontWeight = FontWeight.SemiBold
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
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        YunoLoadingCircle()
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

