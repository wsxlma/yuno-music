package com.xiaoliu.yuno.feature.detail

import com.xiaoliu.yuno.core.ui.transition.HeroBackdropImage
import com.xiaoliu.yuno.core.ui.transition.reportCoverHeight
import com.xiaoliu.yuno.core.ui.transition.LocalDetailClosing
import com.xiaoliu.yuno.core.ui.transition.LocalDetailReveal
import com.xiaoliu.yuno.core.ui.transition.detailReveal
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.compose.rememberAsyncImagePainter
import com.xiaoliu.yuno.core.model.Track
import com.xiaoliu.yuno.core.ui.component.ArtworkImage
import com.xiaoliu.yuno.core.ui.component.YunoLoadingCircle
import com.xiaoliu.yuno.core.ui.component.rememberArtworkPalette
import com.xiaoliu.yuno.core.ui.theme.YunoTextSecondary
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.hazeSource

// ============================================================================
// 专辑详情 —— Cirro 式集合页：
//   顶部封面铺满 → 模糊/渐变过渡 → 主题纯色下半页
//   居中标题/艺人/年份 → 随机、白色播放胶囊、收藏 → 主题色歌曲行
// ============================================================================

@OptIn(ExperimentalHazeApi::class)
@Composable
fun AlbumDetailScreen(
    vm: AlbumDetailViewModel,
    onBack: () -> Unit,
    hazeState: dev.chrisbanes.haze.HazeState,
    modifier: Modifier = Modifier,
    onCoverBounds: ((Rect) -> Unit)? = null,
    /** 一镜到底飞行时为 0：顶部封面由飞行封面代画（绘制阶段读，不重组） */
    coverAlpha: () -> Float = { 1f }
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val detail = state.detail
    val palette = rememberArtworkPalette(detail?.album?.artworkUrl)
    val theme = com.xiaoliu.yuno.core.ui.theme.ArtworkTheme.from(palette.edge)

    com.xiaoliu.yuno.core.ui.theme.ProvideArtworkTheme(palette.edge) {
    Box(
        modifier
            .fillMaxSize()
            // 3.4.2-r：根层迷你控制栏的液态玻璃要采样这一页。之前专辑页只接了 hazeState
            //   却从未标记 hazeSource，玻璃采到空白 → 真机上就是一块纯透明胶囊。
            .hazeSource(hazeState)
            .background(theme.background)
    ) {
        // 3.3.6-r：模糊底图改成整页常驻，不再塞在 hero 里。
        //   旧版模糊只活在头部那块（高 = 封面 + 48dp），列表一滚就跟着滚走，
        //   它底下的硬边和接近纯黑的主题底色立刻变成"大黑边"。
        //   现在底图铺满整页、不随列表滚动，列表文字直接浮在模糊图上。
        HeroBackdropImage(detail?.album?.artworkUrl.orEmpty(), Modifier.fillMaxSize())
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to theme.background.copy(alpha = 0.50f),
                        0.20f to theme.background.copy(alpha = 0.55f),
                        0.55f to theme.background.copy(alpha = 0.68f),
                        1f to theme.background.copy(alpha = 0.84f)
                    )
                )
        )
        val listState = rememberLazyListState()
        val closingLambda = LocalDetailClosing.current
        // 收起时立刻滚回顶部：一镜到底缩回的窗口里必须是封面，不能是当前滚到的曲目行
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
                    artworkUrl = detail?.album?.artworkUrl.orEmpty(),
                    theme = theme.background,
                    onBack = onBack,
                    onCoverBounds = onCoverBounds,
                    coverAlpha = coverAlpha
                )
            }

            item(key = "head") {
                CollectionHead(
                    title = detail?.album?.title.orEmpty(),
                    artist = detail?.album?.artist.orEmpty(),
                    meta = buildMeta(state),
                    theme = theme.background
                )
            }

            item(key = "actions") {
                CollectionActions(
                    onShuffle = { vm.playAll(shuffle = true) },
                    onPlay = { vm.playAll(shuffle = false) },
                    onStar = { vm.addToLibrary() },
                    starred = state.addedToLibrary,
                    theme = theme.surface
                )
            }

            val notes = detail?.album?.editorialNotes.orEmpty()
                .replace(Regex("<[^>]+>"), "")
                .trim()
            if (notes.isNotEmpty()) {
                item(key = "notes") { CollectionNotes(notes) }
            }

            when {
                state.loading && detail == null -> item(key = "loading") { AlbumLoading() }
                state.error != null && detail == null -> item(key = "error") { HintText(state.error.orEmpty()) }
                detail != null -> itemsIndexed(
                    items = detail.tracks,
                    key = { _, t -> t.id }
                ) { index, track ->
                    CollectionTrackRow(
                        track = track,
                        index = index + 1,
                        theme = theme.background,
                        onClick = { vm.playTrack(track) }
                    )
                }
            }
        }
    }
    }
}

/**
 * 专辑页顶部（3.0.2-r）。
 *
 * 真机反馈：方图塞进「满宽 × 390dp」的 Crop 框，上下被裁；底下另叠一条 190dp 模糊图，
 * 它自己的上边缘就是那条硬线。现在：
 *  * 底层：同图放大 + 重模糊，铺满整个顶部（含状态栏），再压一层主题色竖向渐变到纯色；
 *  * 清晰封面：1:1，避开状态栏往下挪，整张图都在屏幕里；
 *  * 清晰封面自身用 DstIn 竖向遮罩，底部 30% 渐隐进模糊底 —— 没有任何单独的模糊条。
 * 上报给一镜到底的是位置 + 尺寸（不用会被列表裁剪的 boundsInRoot）。
 */
@Composable
private fun CollectionHero(
    artworkUrl: String,
    theme: Color,
    onBack: () -> Unit,
    onCoverBounds: ((Rect) -> Unit)?,
    coverAlpha: () -> Float = { 1f }
) {
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val detailMask = LocalDetailReveal.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val coverSize = maxWidth
        // 3.0.9-r：封面不再固定 1:1。魔杰座这种竖版封面被裁成正方 → 头都被切了。
        //  按图片真实长宽比铺开（最宽 1:1、最高 0.74:1，避免长图吃掉整屏）。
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
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(coverHeight)
                    .reportCoverHeight()
                    .onGloballyPositioned {
                        onCoverBounds?.invoke(Rect(it.positionInRoot(), it.size.toSize()))
                    }
                    .graphicsLayer {
                        compositingStrategy = CompositingStrategy.Offscreen
                        alpha = coverAlpha()
                    }
                    .drawWithContent {
                        drawContent()
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to Color.Black,
                                0.70f to Color.Black,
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
            // 沉浸式：状态栏图标直接浮在封面上；顶部压一层很淡的黑→透明，浅色封面也看得清图标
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
                    .detailReveal()
                    .statusBarsPadding()
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                GlassCircle(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = Color.White)
                }
                Spacer(Modifier.size(48.dp))
            }
        }
    }
}

@Composable
private fun CollectionHead(title: String, artist: String, meta: String, theme: Color) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = title,
            color = Color.White,
            fontSize = 27.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = artist,
            color = Color.White.copy(alpha = 0.86f),
            fontSize = 18.sp,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = meta,
            color = Color.White.copy(alpha = 0.55f),
            fontSize = 14.sp,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun CollectionActions(
    onShuffle: () -> Unit,
    onPlay: () -> Unit,
    onStar: () -> Unit,
    starred: Boolean,
    theme: Color
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 44.dp, vertical = 26.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Box(
            Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Color.White.copy(alpha = 0.10f))
                .clickable(onClick = onShuffle),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Shuffle, "随机播放", tint = Color.White, modifier = Modifier.size(24.dp))
        }
        Box(
            Modifier
                .width(154.dp)
                .height(62.dp)
                .clip(CircleShape)
                .background(Color.White)
                .clickable(onClick = onPlay),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.PlayArrow, "播放", tint = Color.Black, modifier = Modifier.size(36.dp))
        }
        Box(
            Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(if (starred) Color.White.copy(alpha = 0.26f) else Color.White.copy(alpha = 0.10f))
                .clickable(onClick = onStar),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Rounded.StarBorder,
                "收藏",
                tint = if (starred) Color(0xFFFFD76A) else Color.White,
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

@Composable
private fun CollectionNotes(notes: String) {
    Text(
        text = notes,
        color = Color.White.copy(alpha = 0.78f),
        fontSize = 15.sp,
        lineHeight = 22.sp,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 2.dp)
    )
    Text(
        text = "更多",
        color = Color.White.copy(alpha = 0.56f),
        fontSize = 14.sp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 8.dp),
        textAlign = TextAlign.End
    )
}

@Composable
private fun CollectionTrackRow(track: Track, index: Int, theme: Color, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(theme.lighten(0.16f).copy(alpha = 0.62f))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = index.toString(),
            color = Color.White.copy(alpha = 0.58f),
            fontSize = 16.sp,
            modifier = Modifier.width(26.dp)
        )
        Text(
            text = track.title,
            color = Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(text = "⋮", color = Color.White.copy(alpha = 0.6f), fontSize = 20.sp)
    }
}

@Composable
private fun GlassCircle(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.24f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { content() }
}

private fun Color.darken(factor: Float): Color =
    Color(red * factor, green * factor, blue * factor, alpha)

private fun Color.lighten(amount: Float): Color =
    Color(
        (red + (1f - red) * amount).coerceIn(0f, 1f),
        (green + (1f - green) * amount).coerceIn(0f, 1f),
        (blue + (1f - blue) * amount).coerceIn(0f, 1f),
        alpha
    )

private fun buildMeta(state: AlbumDetailUiState): String {
    val album = state.detail?.album ?: return ""
    val year = album.releaseDate.take(4)
    return listOfNotNull(
        year.takeIf { it.length == 4 },
        album.trackCount.takeIf { it > 0 }?.let { "$it 首" },
        album.genreName.takeIf { it.isNotBlank() }
    ).joinToString(" · ")
}

@Composable
private fun AlbumLoading() {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        YunoLoadingCircle()
        Text("正在加载…", color = YunoTextSecondary, fontSize = 13.sp)
    }
}

@Composable
private fun HintText(text: String) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text = text, color = YunoTextSecondary, fontSize = 14.sp)
    }
}