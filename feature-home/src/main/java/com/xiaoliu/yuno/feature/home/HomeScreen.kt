package com.xiaoliu.yuno.feature.home

import com.xiaoliu.yuno.core.model.HomeMixKind
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xiaoliu.yuno.core.model.Album
import com.xiaoliu.yuno.core.model.HomeMix
import com.xiaoliu.yuno.core.model.HomeSection
import com.xiaoliu.yuno.core.model.Playlist
import com.xiaoliu.yuno.core.ui.component.AlbumCard
import com.xiaoliu.yuno.core.ui.component.ArtworkImage
import com.xiaoliu.yuno.core.ui.component.CollapsingHeader
import com.xiaoliu.yuno.core.ui.component.GlassChip
import com.xiaoliu.yuno.core.ui.component.GlassSurface
import com.xiaoliu.yuno.core.ui.component.TrackCard
import com.xiaoliu.yuno.core.ui.theme.YunoTextSecondary

// ============================================================================
// 主页（For You / 最近播放）—— Material 3 质感：
//   · 折叠大标题（M3 LargeTopAppBar 式滚动收缩）
//   · 封面圆角卡 + 细描边 + 阴影；无任何纯色块
// ============================================================================

@Composable
fun HomeScreen(
    vm: HomeViewModel,
    onAlbumClick: (Album) -> Unit,
    onPlaylistClick: (Playlist) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state by vm.state.collectAsStateWithLifecycle()
    // 审计 #5：只存 kind（能进 Bundle），从当前 sections 反查，转屏/进程重建都不丢。
    var openedKind by rememberSaveable { mutableStateOf<HomeMixKind?>(null) }
    val openedMix = remember(openedKind, state.sections) { state.sections.findMix(openedKind) }
    val mixBack = remember { Animatable(0f) }
    val mixScope = rememberCoroutineScope()
    LaunchedEffect(openedMix) { mixBack.snapTo(0f) }
    // 预测性返回：手势拖动时实时跟随进度；松手确认才关闭，取消则弹回原位。
    PredictiveBackHandler(enabled = openedMix != null) { events ->
        try {
            events.collect { event -> mixBack.snapTo(event.progress) }
            openedKind = null
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            mixScope.launch { mixBack.animateTo(0f) }
            throw e
        }
    }

    val listState = rememberLazyListState()
    // M3 大标题折叠：列表滚动前 ~300px 内，标题 34sp → 21sp
    val collapseFraction = remember {
        derivedStateOf {
            (listState.firstVisibleItemScrollOffset +
                if (listState.firstVisibleItemIndex > 0) 420 else 0) / 300f
        }
    }

    Box(modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        HomeHeader(scrollProvider = { collapseFraction.value })

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            // 底部留白：列表内容能从 Liquid Glass 底栏 + 迷你播放器下面穿过去
            contentPadding = PaddingValues(bottom = 180.dp)
        ) {
            if (state.loading && state.sections.isEmpty()) {
                item(key = "loading") { HomeLoading() }
            }

            state.error?.takeIf { state.sections.isEmpty() }?.let { msg ->
                item(key = "error") { HomeError(msg, onRetry = vm::refresh) }
            }

            state.sections.forEach { section ->
                when (section) {
                    is HomeSection.RecentPlays -> item(key = "shelf-${section.title}") {
                        RecentPlaysShelf(section, vm)
                    }

                    is HomeSection.AlbumsShelf -> item(key = "shelf-${section.title}") {
                        AlbumsShelfSection(section, onAlbumClick)
                    }

                    is HomeSection.PlaylistsShelf -> item(key = "shelf-${section.title}") {
                        PlaylistsShelfSection(section, onPlaylistClick)
                    }

                    is HomeSection.Highlights -> item(key = "highlights") {
                        HomeHighlights(section) { mix, _ -> openedKind = mix.kind }
                    }

                    is HomeSection.Weekly -> item(key = "weekly") {
                        WeeklyListenCard(section.mix) { mix, _ -> openedKind = mix.kind }
                    }
                }
            }
        }
    }

    openedMix?.let { mix ->
        MixDetailScreen(
            mix = mix,
            onBack = {
                mixScope.launch {
                    mixBack.animateTo(1f, animationSpec = spring(stiffness = 700f))
                    openedKind = null
                }
            },
            onPlayTrack = { track, queue -> vm.playTrack(track, queue) },
            onPlayAll = { tracks, shuffle -> vm.playMix(tracks, shuffle) },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = 1f - mixBack.value
                    translationX = mixBack.value * 56.dp.toPx()
                    val s = 1f - 0.035f * mixBack.value
                    scaleX = s
                    scaleY = s
                }
        )
    }
    }
}

@Composable
private fun HomeHeader(scrollProvider: () -> Float) {
    // 干净的大标题，无问候语/提示语（真机反馈钦定）
    CollapsingHeader(
        title = "主页",
        collapseFractionProvider = scrollProvider,
        modifier = Modifier.padding(horizontal = 20.dp)
    )
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.headlineSmall,
        color = Color.White,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)
    )
}

/** 每日推荐 + 私人雷达：两张并排的大画幅卡（Cirro 风格）。 */
@Composable
private fun HomeHighlights(
    section: HomeSection.Highlights,
    onMixClick: (HomeMix, Rect) -> Unit
) {
    Column {
        SectionTitle(section.title)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            listOfNotNull(section.daily, section.radar).forEach { mix ->
                item(key = "mix-${mix.kind}") { MixCard(mix, onMixClick) }
            }
        }
    }
}

@Composable
private fun MixCard(mix: HomeMix, onMixClick: (HomeMix, Rect) -> Unit) {
    var bounds by remember { androidx.compose.runtime.mutableStateOf(Rect.Zero) }
    Box(
        Modifier
            .width(196.dp)
            .height(236.dp)
            .onGloballyPositioned { bounds = it.boundsInRoot() }
            .clip(RoundedCornerShape(24.dp))
            .background(Color(0xFF1B1B1D))
            .clickable { onMixClick(mix, bounds) }
    ) {
        AsyncImage(
            model = mix.artworkUrl,
            contentDescription = mix.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.45f to Color.Black.copy(alpha = 0.15f),
                        1f to Color.Black.copy(alpha = 0.82f)
                    )
                )
        )
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = 16.dp, vertical = 16.dp)
        ) {
            Text(
                text = mix.title,
                color = Color.White.copy(alpha = 0.86f),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = mix.subtitle,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** 最近七天最常听：绿色主题卡，圆形头像 + 类似艺人文案。 */
@Composable
private fun WeeklyListenCard(mix: HomeMix, onMixClick: (HomeMix, Rect) -> Unit) {
    var bounds by remember { androidx.compose.runtime.mutableStateOf(Rect.Zero) }
    Column {
        SectionTitle(mix.title)
        Box(
            Modifier
                .padding(horizontal = 20.dp)
                .fillMaxWidth()
                .height(156.dp)
                .onGloballyPositioned { bounds = it.boundsInRoot() }
                .clip(RoundedCornerShape(24.dp))
                .background(Color(0xFF1D4B3E))
                .clickable { onMixClick(mix, bounds) }
        ) {
            // 右侧两枚圆形封面，部分出血，模仿 Cirro 的拼贴感
            AsyncImage(
                model = mix.tracks.getOrNull(1)?.artworkUrl ?: mix.artworkUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .offset(x = 30.dp, y = (-26).dp)
                    .size(122.dp)
                    .clip(CircleShape)
            )
            AsyncImage(
                model = mix.artworkUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .offset(x = (-72).dp, y = 40.dp)
                    .size(76.dp)
                    .clip(CircleShape)
            )
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(18.dp)
            ) {
                Text(
                    text = mix.title,
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = 14.sp
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = mix.subtitle,
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** 最近播放：横向歌曲卡（点击以整个货架为队列起播） */
@Composable
private fun RecentPlaysShelf(
    section: HomeSection.RecentPlays,
    vm: HomeViewModel
) {
    Column {
        SectionTitle(section.title)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            items(section.tracks, key = { it.id }) { track ->
                TrackCard(
                    track = track,
                    onClick = { vm.playTrack(track, section.tracks) },
                    modifier = Modifier.width(140.dp),
                    coverSize = 140.dp
                )
            }
        }
    }
}

/** 为你推荐：两列专辑网格（玻璃质感卡片） */
@Composable
private fun AlbumsShelfSection(
    section: HomeSection.AlbumsShelf,
    onAlbumClick: (Album) -> Unit
) {
    Column {
        SectionTitle(section.title)
        Column(
            Modifier.padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            section.albums.chunked(2).forEach { row ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    row.forEach { album ->
                        AlbumCard(
                            album = album,
                            onClick = { onAlbumClick(album) },
                            coverSize = 150.dp,
                            modifier = Modifier.width(150.dp)
                        )
                    }
                    if (row.size == 1) Spacer(Modifier.width(150.dp))
                }
            }
        }
    }
}

/** 推荐歌单：横向封面卡 */
@Composable
private fun PlaylistsShelfSection(
    section: HomeSection.PlaylistsShelf,
    onPlaylistClick: (Playlist) -> Unit
) {
    Column {
        SectionTitle(section.title)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            items(section.playlists, key = { it.id }) { playlist ->
                PlaylistCard(playlist) { onPlaylistClick(playlist) }
            }
        }
    }
}

@Composable
private fun PlaylistCard(playlist: Playlist, onClick: () -> Unit) {
    Column(
        Modifier
            .width(150.dp)
            .clickable(onClick = onClick)
    ) {
        ArtworkImage(
            url = playlist.artworkUrl,
            modifier = Modifier
                .width(150.dp)
                .height(150.dp)
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = playlist.name,
            color = Color.White,
            fontSize = MaterialTheme.typography.titleSmall.fontSize,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
        Text(
            text = playlist.curator.ifBlank { "编辑推荐" },
            color = YunoTextSecondary,
            fontSize = MaterialTheme.typography.bodySmall.fontSize,
            maxLines = 1
        )
    }
}

// ---------------- 加载 / 出错 ----------------

@Composable
private fun HomeLoading() {
    Column(
        Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        repeat(2) {
            GlassSurface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(150.dp),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
                shadowElevation = 0.dp
            ) { }
        }
    }
}

@Composable
private fun HomeError(message: String, onRetry: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 24.dp)
    ) {
        GlassSurface(
            modifier = Modifier.fillMaxWidth(),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp)
        ) {
            Text(
                text = message,
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(12.dp))
            GlassChip(text = "重试", onClick = onRetry)
        }
    }
}

private fun List<HomeSection>.findMix(kind: HomeMixKind?): HomeMix? = when (kind) {
    null -> null
    HomeMixKind.DAILY -> filterIsInstance<HomeSection.Highlights>().firstNotNullOfOrNull { it.daily }
    HomeMixKind.RADAR -> filterIsInstance<HomeSection.Highlights>().firstNotNullOfOrNull { it.radar }
    HomeMixKind.WEEKLY -> filterIsInstance<HomeSection.Weekly>().firstOrNull()?.mix
}
