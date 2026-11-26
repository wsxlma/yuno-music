package com.xiaoliu.yuno.feature.home

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Canvas
import kotlin.math.cos
import kotlin.math.sin
import com.xiaoliu.yuno.core.ui.component.ArtworkPalette
import com.xiaoliu.yuno.core.ui.component.boostSaturation
import com.xiaoliu.yuno.core.ui.transition.ContainerTransformBox
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import com.xiaoliu.yuno.core.ui.transition.LocalCoverHandoff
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
import com.xiaoliu.yuno.core.ui.component.rememberMergedPalette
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
    // 主页 Mix 集合页的一镜到底也走 CoverHandoff：起飞时藏源卡，落回那一帧再放出来。
    val handoff = LocalCoverHandoff.current
    // 审计 #5：只存 kind（能进 Bundle），从当前 sections 反查，转屏/进程重建都不丢。
    var openedKind by rememberSaveable { mutableStateOf<HomeMixKind?>(null) }
    val openedMix = remember(openedKind, state.sections) { state.sections.findMix(openedKind) }
    val mixScope = rememberCoroutineScope()
    val density = LocalDensity.current

    // ── 一镜到底（3.0.4-r：整页缩放，与专辑页同一套）─────────────────────
    // 旧版是「封面单独飞 + 页面淡入」两条曲线，返回时两头顿。现在集合页整页就是一张卡：
    // 从被点卡片的矩形等比放大到全屏，返回沿同一条进度缩回。集合页画在主页之上，主页一直垫在下面。
    // hero：0 = 缩在卡片上，1 = 铺满全屏。初值 1：转屏后直接是打开态。
    // mixBack：预测性返回拖动进度，页面随之轻微缩小。
    val hero = remember { Animatable(1f) }
    val mixBack = remember { Animatable(0f) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var sourceRect by remember { mutableStateOf<Rect?>(null) }
    var mixClosing by remember { mutableStateOf(false) }

    fun openMix(mix: HomeMix, rootRect: Rect) {
        sourceRect = rootRect.takeIf { it.width > 1f && it.height > 1f }?.translate(-origin)
        // 源卡立刻留白，飞行中的整页封面就是唯一一份。
        handoff?.hiddenKey = mix.kind.name
        handoff?.reveal = 0f
        mixClosing = false
        openedKind = mix.kind
        mixScope.launch {
            mixBack.snapTo(0f)
            hero.snapTo(0f)
            hero.animateTo(1f, tween(MIX_OPEN_MS, easing = MixEmphasized))
        }
    }

    fun closeMix() {
        if (mixClosing) return
        mixClosing = true
        mixScope.launch {
            launch { mixBack.animateTo(0f, tween(MIX_CLOSE_MS, easing = MixEmphasized)) }
            hero.animateTo(0f, tween(MIX_CLOSE_MS, easing = MixEmphasized)) {
                handoff?.reveal = ((0.12f - value) / 0.12f).coerceIn(0f, 1f)
            }
            // p=0：飞行层已经缩回卡片矩形且完全透明，同一帧放源卡，避免闪一下。
            handoff?.hiddenKey = null
            handoff?.reveal = 0f
            openedKind = null
            mixBack.snapTo(0f)
            hero.snapTo(1f)
            mixClosing = false
        }
    }

    // 预测性返回：拖动时页面实时缩向来源卡片；松手确认 → 封面沿原路飞回卡片；取消 → 弹回。
    PredictiveBackHandler(enabled = openedMix != null) { events ->
        try {
            events.collect { event -> mixBack.snapTo(event.progress) }
            closeMix()
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            mixScope.launch { mixBack.animateTo(0f, tween(MIX_CLOSE_MS, easing = MixEmphasized)) }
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
        // 底下的主页随集合页长大轻微压暗，给一点纵深
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = hero.value.coerceIn(0f, 1f) }
                .background(Color.Black.copy(alpha = 0.32f))
        )
        ContainerTransformBox(
            origin = sourceRect,
            progress = { hero.value },
            closing = { mixClosing },
            backShrink = { mixBack.value }
        ) {
            MixDetailScreen(
                mix = mix,
                onBack = { closeMix() },
                onPlayTrack = { track, queue -> vm.playTrack(track, queue) },
                onPlayAll = { tracks, shuffle -> vm.playMix(tracks, shuffle) },
                modifier = Modifier.fillMaxSize()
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
    val handoff = LocalCoverHandoff.current
    var bounds by remember { androidx.compose.runtime.mutableStateOf(Rect.Zero) }
    Box(
        Modifier
            .width(196.dp)
            .height(236.dp)
            .onGloballyPositioned { bounds = Rect(it.positionInRoot(), it.size.toSize()) }
            .clip(RoundedCornerShape(24.dp))
            .background(Color(0xFF1B1B1D))
            .graphicsLayer { alpha = if (handoff?.hiddenKey == mix.kind.name) handoff?.reveal ?: 0f else 1f }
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

/**
 * 「最近七天最常听」卡片与展开页共用同一批封面（3.2.8-r 起）。
 * 前 3 张决定卡面三颗圆图和整页主题色，展开页不能再另取一张封面。
 */
internal fun weeklyArtUrls(mix: HomeMix): List<String> =
    (listOfNotNull(mix.artworkUrl) + mix.tracks.take(3).mapNotNull { it.artworkUrl })
        .distinct()
        .take(3)

/**
 * 「最近七天最常听」的流动底：三团取色的径向光缓慢漂移。
 *
 * 3.0.9-r：上一版套的是歌词页那套面积加权 + 18dp 高斯模糊，
 * 三张封面的颜色平均成一锅灰、糊得看不出颜色。现在：
 *  * 每张封面各出一个代表色（见 rememberMergedPalette），不做平均；
 *  * 不挂高斯模糊，用径向渐变的自然柔边；
 *  * 只有一条无限过渡（7 秒一轮），每帧三次径向填充。
 */
@Composable
internal fun WeeklyFlowBackdrop(palette: ArtworkPalette, modifier: Modifier = Modifier) {
    val colors = remember(palette) {
        val list = palette.swatches.map { it.color.boostSaturation(1.25f, 1.05f) }
        if (list.size >= 3) list.take(3) else list + List(3 - list.size) { palette.dominant }
    }
    val transition = rememberInfiniteTransition(label = "weeklyFlow")
    val t by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(7000, easing = LinearEasing), RepeatMode.Reverse),
        label = "weeklyFlowT"
    )
    Canvas(modifier) {
        drawRect(Color.Black)
        val w = size.width
        val h = size.height
        val twoPi = (2.0 * Math.PI).toFloat()
        colors.forEachIndexed { i, c ->
            val phase = i * 2.0944f
            val cx = w * (0.32f + 0.30f * sin(twoPi * t + phase).toFloat())
            val cy = h * (0.50f + 0.42f * cos(twoPi * (t * 0.73f) + phase * 1.3f).toFloat())
            val r = maxOf(w, h) * (0.62f + 0.10f * i)
            drawCircle(
                brush = Brush.radialGradient(
                    0f to c.copy(alpha = 0.92f),
                    0.45f to c.copy(alpha = 0.55f),
                    1f to Color.Transparent,
                    center = Offset(cx, cy),
                    radius = r
                ),
                radius = r,
                center = Offset(cx, cy)
            )
        }
        // 压一层很薄的暗，保证白字可读
        drawRect(Color.Black.copy(alpha = 0.18f))
    }
}

/** 最近七天最常听：绿色主题卡，圆形头像 + 类似艺人文案。 */
@Composable
private fun WeeklyListenCard(mix: HomeMix, onMixClick: (HomeMix, Rect) -> Unit) {
    var bounds by remember { androidx.compose.runtime.mutableStateOf(Rect.Zero) }
    // 一镜到底：飞行期间这张卡要留白（和其他卡片同一套 hiddenKey 逻辑）
    val handoff = LocalCoverHandoff.current
    Column {
        SectionTitle(mix.title)
        // 背景色谱来自卡上这三张封面本身（3.0.8-r），不再写死墨绿
        val artUrls = remember(mix) { weeklyArtUrls(mix) }
        val palette = rememberMergedPalette(artUrls)
        Box(
            Modifier
                .padding(horizontal = 20.dp)
                .fillMaxWidth()
                .height(156.dp)
                .onGloballyPositioned { bounds = Rect(it.positionInRoot(), it.size.toSize()) }
                .clip(RoundedCornerShape(24.dp))
                .graphicsLayer { alpha = if (handoff?.hiddenKey == mix.kind.name) handoff?.reveal ?: 0f else 1f }
                .clickable {
                    onMixClick(mix, bounds)
                }
        ) {
            // 流动底：三团取色缓慢漂移的径向光（不用高斯模糊，小卡上开销可以忽略）
            WeeklyFlowBackdrop(palette, Modifier.fillMaxSize())
            // 右侧三枚圆形封面，部分出血，模仿 Cirro 的拼贴感。
            // ⚠️ 圆心按坐标算过：彼此至少留 8dp 间隙，不再叠在一起。
            AsyncImage(
                model = artUrls.getOrNull(0) ?: mix.artworkUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .offset(x = 34.dp, y = (-26).dp)
                    .size(112.dp)
                    .clip(CircleShape)
            )
            AsyncImage(
                model = artUrls.getOrNull(1) ?: mix.artworkUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .offset(x = (-84).dp, y = 44.dp)
                    .size(84.dp)
                    .clip(CircleShape)
            )
            AsyncImage(
                model = artUrls.getOrNull(2) ?: mix.artworkUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .offset(x = (-117).dp, y = (-44).dp)
                    .size(58.dp)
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
    // 3.0.4-r 一镜到底：记下封面矩形，点下时交给宿主（只在点击时读，不触发重组）
    val handoff = LocalCoverHandoff.current
    val coverRect = remember { arrayOf(Rect.Zero) }
    Column(
        Modifier
            .width(150.dp)
            .clickable {
                handoff?.offer(playlist.id, coverRect[0], playlist.artworkUrl.orEmpty())
                onClick()
            }
    ) {
        ArtworkImage(
            url = playlist.artworkUrl,
            modifier = Modifier
                .width(150.dp)
                .height(150.dp)
                .onGloballyPositioned { coverRect[0] = Rect(it.positionInRoot(), it.size.toSize()) }
                .graphicsLayer { alpha = if (handoff?.hiddenKey == playlist.id) handoff?.reveal ?: 0f else 1f }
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

private const val MIX_OPEN_MS = 620
private const val MIX_CLOSE_MS = 560
// 3.0.6-r：线性时间驱动，各层曲线在 core-ui ContainerTransform.phases 里套
private val MixEmphasized = LinearEasing
private const val BACK_SCALE = 0.1f

/** 与 [MixDetailScreen] 顶部大图同高。 */
internal val MIX_HERO_HEIGHT = 382.dp

/** 顶栏下方的羽化带：内容滑进这段时逐渐被模糊、压暗，没有硬切线。 */
private val HEADER_FADE = 18.dp
