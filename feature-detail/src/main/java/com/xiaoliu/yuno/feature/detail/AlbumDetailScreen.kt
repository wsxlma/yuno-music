package com.xiaoliu.yuno.feature.detail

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
import com.xiaoliu.yuno.core.model.Track
import com.xiaoliu.yuno.core.ui.component.ArtworkImage
import com.xiaoliu.yuno.core.ui.component.YunoLoadingCircle
import com.xiaoliu.yuno.core.ui.component.rememberArtworkPalette
import com.xiaoliu.yuno.core.ui.theme.YunoTextSecondary

// ============================================================================
// 专辑详情 —— Cirro 式集合页：
//   顶部封面铺满 → 模糊/渐变过渡 → 主题纯色下半页
//   居中标题/艺人/年份 → 随机、白色播放胶囊、收藏 → 主题色歌曲行
// ============================================================================

@Composable
fun AlbumDetailScreen(
    vm: AlbumDetailViewModel,
    onBack: () -> Unit,
    hazeState: dev.chrisbanes.haze.HazeState,
    modifier: Modifier = Modifier,
    onCoverBounds: ((Rect) -> Unit)? = null
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val detail = state.detail
    val palette = rememberArtworkPalette(detail?.album?.artworkUrl)
    val theme = com.xiaoliu.yuno.core.ui.theme.ArtworkTheme.from(palette.dominant)

    com.xiaoliu.yuno.core.ui.theme.ProvideArtworkTheme(palette.dominant) {
    Box(
        modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0f to theme.backgroundTop,
                    0.42f to theme.background,
                    1f to theme.background
                )
            )
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 168.dp)
        ) {
            item(key = "hero") {
                CollectionHero(
                    artworkUrl = detail?.album?.artworkUrl.orEmpty(),
                    theme = theme.background,
                    onBack = onBack,
                    onCoverBounds = onCoverBounds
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

@Composable
private fun CollectionHero(
    artworkUrl: String,
    theme: Color,
    onBack: () -> Unit,
    onCoverBounds: ((Rect) -> Unit)?
) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(438.dp)
    ) {
        // 主封面：铺满整宽
        AsyncImage(
            model = artworkUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .height(390.dp)
                .onGloballyPositioned { onCoverBounds?.invoke(it.boundsInRoot()) }
        )
        // 模糊副本只负责把封面底边"化开"到主题色，避免硬切线
        AsyncImage(
            model = artworkUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .height(190.dp)
                .align(Alignment.BottomCenter)
                .blur(28.dp)
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.62f to theme.copy(alpha = 0.08f),
                        0.82f to theme.copy(alpha = 0.82f),
                        1f to theme
                    )
                )
        )
        Row(
            Modifier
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