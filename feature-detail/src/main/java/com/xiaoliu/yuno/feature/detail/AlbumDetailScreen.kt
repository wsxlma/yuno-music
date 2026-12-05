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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
                    meta = buildMeta(state)
                )
            }

            item(key = "actions") {
                CollectionActions(
                    onShuffle = { vm.playAll(shuffle = true) },
                    onPlay = { vm.playAll(shuffle = false) },
                    trailingIcon = Icons.Rounded.StarBorder,
                    trailingDescription = "收藏",
                    onTrailing = { vm.addToLibrary() },
                    trailingActive = state.addedToLibrary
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
                        onClick = { vm.playTrack(track) },
                        onPlayNext = { vm.playNext(track) },
                        onAddToQueue = { vm.addToQueue(track) }
                    )
                }
            }
        }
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