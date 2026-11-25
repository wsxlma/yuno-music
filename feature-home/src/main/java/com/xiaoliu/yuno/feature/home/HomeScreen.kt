package com.xiaoliu.yuno.feature.home

import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.mutableIntStateOf
import dev.chrisbanes.haze.rememberHazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.ExperimentalHazeApi
import kotlin.math.roundToInt
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.geometry.Offset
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

@OptIn(ExperimentalHazeApi::class)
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
    val mixScope = rememberCoroutineScope()
    val density = LocalDensity.current

    // ── 一镜到底（卡片 ↔ 集合页）─────────────────────────────────────────
    // hero：0 = 封面停在来源卡片上，1 = 封面铺在集合页顶部。初值 1：转屏后直接是打开态。
    // mixBack：预测性返回拖动进度，页面随之缩小、偏移，封面跟着页面走。
    val hero = remember { Animatable(1f) }
    val mixBack = remember { Animatable(0f) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var sourceRect by remember { mutableStateOf<Rect?>(null) }
    var heroIdle by remember { mutableStateOf<Rect?>(null) }

    fun openMix(mix: HomeMix, rootRect: Rect) {
        sourceRect = rootRect.takeIf { it.width > 1f && it.height > 1f }?.translate(-origin)
        heroIdle = null
        openedKind = mix.kind
        mixScope.launch {
            mixBack.snapTo(0f)
            hero.snapTo(0f)
            hero.animateTo(1f, HeroSpring)
        }
    }

    fun closeMix() {
        mixScope.launch {
            hero.animateTo(0f, HeroSpring)
            openedKind = null
            mixBack.snapTo(0f)
            hero.snapTo(1f)
        }
    }

    // 预测性返回：拖动时页面实时缩向来源卡片；松手确认 → 封面沿原路飞回卡片；取消 → 弹回。
    PredictiveBackHandler(enabled = openedMix != null) { events ->
        try {
            events.collect { event -> mixBack.snapTo(event.progress) }
            closeMix()
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            mixScope.launch { mixBack.animateTo(0f, HeroSpring) }
            throw e
        }
    }

    val listState = rememberLazyListState()

    // ── 顶栏（3.0.2-r）────────────────────────────────────────────────
    // 真机反馈：卡片在「主页」标题下被硬切。现在列表铺满整页、从顶栏下面穿过，
    // 顶栏是一层覆盖：模糊强度自上而下 1→0（与 NowPlaying 顶部同参数），
    // 再叠一层底色→透明的竖向渐变，滚上去的内容被「渐冻」进顶栏，边缘没有分割线。
    val homeHaze = rememberHazeState()
    val homeTopGlass = remember {
        HazeBlurStyle {
            blurEnabled(true)
            blurRadius(32.dp)
            noiseFactor(0.02f)
            backgroundColor(Color(0x12000000))
            progressive(
                HazeProgressive.verticalGradient(startIntensity = 1f, endIntensity = 0f)
            )
        }
    }
    // 顶栏只记展开态的最大高度：标题折叠时列表内边距不跟着抖
    var headerHeightPx by remember { mutableIntStateOf(0) }
    val headerPad = if (headerHeightPx > 0) with(density) { headerHeightPx.toDp() } else 64.dp + WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val pageBg = MaterialTheme.colorScheme.background
    // M3 大标题折叠：列表滚动前 ~300px 内，标题 34sp → 21sp
    val collapseFraction = remember {
        derivedStateOf {
            (listState.firstVisibleItemScrollOffset +
                if (listState.firstVisibleItemIndex > 0) 420 else 0) / 300f
        }
    }

    Box(
        modifier
            .fillMaxSize()
            .onGloballyPositioned {
                origin = it.positionInRoot()
                containerSize = it.size
            }
    ) {
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(homeHaze),
            // 顶部留出顶栏高度（静止时不被遮）；底部留白让内容从底栏 + 迷你播放器下面穿过去
            contentPadding = PaddingValues(top = headerPad, bottom = 180.dp)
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
                        HomeHighlights(section) { mix, rect -> openMix(mix, rect) }
                    }

                    is HomeSection.Weekly -> item(key = "weekly") {
                        WeeklyListenCard(section.mix) { mix, rect -> openMix(mix, rect) }
                    }
                }
            }
        }

        Box(
            Modifier
                .fillMaxWidth()
                .onSizeChanged { if (it.height > headerHeightPx) headerHeightPx = it.height }
                .hazeBlur(input = HazeInput.Backdrop(homeHaze), style = homeTopGlass)
                .background(
                    Brush.verticalGradient(
                        0f to pageBg.copy(alpha = 0.88f),
                        0.55f to pageBg.copy(alpha = 0.62f),
                        1f to Color.Transparent
                    )
                )
        ) {
            Column {
                // 沉浸式：毛玻璃铺到状态栏后面，标题自己让到状态栏下方
                Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
                HomeHeader(scrollProvider = { collapseFraction.value })
                Spacer(Modifier.height(HEADER_FADE))
            }
        }
    }

    openedMix?.let { mix ->
        val heroHeightPx = with(density) { MIX_HERO_HEIGHT.toPx() }
        val backShiftPx = with(density) { BACK_SHIFT.toPx() }
        val cardCornerPx = with(density) { 24.dp.toPx() }
        val backCornerPx = with(density) { 28.dp.toPx() }
        val w = containerSize.width.toFloat()
        val h = containerSize.height.toFloat()

        // 终点：集合页顶部大图的实测矩形（没测到就按默认版式），再套上返回手势的缩放/位移。
        fun heroTarget(): Rect {
            val idle = heroIdle ?: Rect(0f, 0f, w, heroHeightPx)
            return HeroGeometry.underBack(idle, w, h, mixBack.value, BACK_SCALE, backShiftPx)
        }

        // 来源卡片滚出屏幕、或集合页大图已被滚走时不飞，退化为淡入淡出，不会凭空跳一下。
        fun flightActive(): Boolean {
            val src = sourceRect ?: return false
            val idle = heroIdle
            if (idle != null && idle.bottom <= 0f) return false
            if (src.bottom <= 0f || src.top >= h) return false
            return hero.isRunning || hero.value < 0.999f || mixBack.value > 0.0001f
        }

        MixDetailScreen(
            mix = mix,
            onBack = { closeMix() },
            onPlayTrack = { track, queue -> vm.playTrack(track, queue) },
            onPlayAll = { tracks, shuffle -> vm.playMix(tracks, shuffle) },
            heroAlpha = { if (flightActive()) 0f else 1f },
            onHeroBounds = { rootRect ->
                if (mixBack.value == 0f && !hero.isRunning) heroIdle = rootRect.translate(-origin)
            },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = HeroGeometry.pageAlpha(hero.value)
                    val s = 1f - BACK_SCALE * mixBack.value
                    scaleX = s
                    scaleY = s
                    translationX = mixBack.value * backShiftPx
                }
        )

        sourceRect?.let { src ->
            FlyingCover(
                url = mix.artworkUrl,
                imageWidthPx = w.roundToInt().coerceAtLeast(1),
                imageHeightPx = heroHeightPx.roundToInt().coerceAtLeast(1),
                rect = { HeroGeometry.lerpRect(src, heroTarget(), hero.value) },
                cornerPx = { HeroGeometry.lerp(cardCornerPx, backCornerPx * mixBack.value, hero.value) },
                alpha = { if (flightActive()) 1f else 0f }
            )
        }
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
            .onGloballyPositioned { bounds = Rect(it.positionInRoot(), it.size.toSize()) }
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
                .onGloballyPositioned { bounds = Rect(it.positionInRoot(), it.size.toSize()) }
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

private val HeroSpring = spring<Float>(dampingRatio = 0.86f, stiffness = 360f)
private const val BACK_SCALE = 0.1f
private val BACK_SHIFT = 18.dp

/** 与 [MixDetailScreen] 顶部大图同高。 */
internal val MIX_HERO_HEIGHT = 382.dp

/**
 * 飞行中的共享封面。
 *
 * 图片按终点（集合页大图）尺寸只测量、解码一次；飞行过程中只改外框位置、
 * 圆角和内部的等比缩放（等效 Crop），Coil 不会每帧重新请求，也不触发重组。
 */
@Composable
private fun FlyingCover(
    url: String,
    imageWidthPx: Int,
    imageHeightPx: Int,
    rect: () -> Rect,
    cornerPx: () -> Float,
    alpha: () -> Float
) {
    Box(
        Modifier
            .layout { measurable, _ ->
                val r = rect()
                val bw = r.width.roundToInt().coerceAtLeast(1)
                val bh = r.height.roundToInt().coerceAtLeast(1)
                val placeable = measurable.measure(Constraints.fixed(bw, bh))
                layout(bw, bh) { placeable.place(r.left.roundToInt(), r.top.roundToInt()) }
            }
            .graphicsLayer {
                this.alpha = alpha()
                shape = RoundedCornerShape(cornerPx().coerceAtLeast(0f))
                clip = true
            }
    ) {
        AsyncImage(
            model = url,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(Constraints.fixed(imageWidthPx, imageHeightPx))
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        placeable.place(
                            (constraints.maxWidth - imageWidthPx) / 2,
                            (constraints.maxHeight - imageHeightPx) / 2
                        )
                    }
                }
                .graphicsLayer {
                    val r = rect()
                    val k = HeroGeometry.cropScale(r.width, r.height, imageWidthPx.toFloat(), imageHeightPx.toFloat())
                    scaleX = k
                    scaleY = k
                }
        )
    }
}

/** 顶栏下方的羽化带：内容滑进这段时逐渐被模糊、压暗，没有硬切线。 */
private val HEADER_FADE = 18.dp
