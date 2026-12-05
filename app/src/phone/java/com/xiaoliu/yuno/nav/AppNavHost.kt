package com.xiaoliu.yuno.nav

import com.xiaoliu.yuno.core.ui.transition.ContainerTransform
import com.xiaoliu.yuno.core.ui.transition.PlayerSheet
import androidx.compose.runtime.DisposableEffect
import androidx.compose.animation.core.LinearEasing
import com.xiaoliu.yuno.core.ui.transition.ContainerTransformBox
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.EnterTransition
import com.xiaoliu.yuno.core.ui.transition.LocalCoverHandoff
import com.xiaoliu.yuno.core.ui.transition.CoverHandoff
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.width
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.xiaoliu.yuno.core.model.Track
import kotlin.math.roundToInt
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.xiaoliu.yuno.core.model.Album
import com.xiaoliu.yuno.core.model.Playlist
import com.xiaoliu.yuno.core.playback.PlaybackStateHub
import com.xiaoliu.yuno.core.ui.component.BottomTab
import com.xiaoliu.yuno.core.ui.component.LiquidGlassBottomBar
import com.xiaoliu.yuno.core.ui.theme.YunoInk
import com.xiaoliu.yuno.di.AppGraph
import com.xiaoliu.yuno.feature.detail.AlbumDetailScreen
import com.xiaoliu.yuno.feature.detail.AlbumDetailViewModel
import com.xiaoliu.yuno.feature.detail.PlaylistDetailScreen
import com.xiaoliu.yuno.feature.detail.PlaylistDetailViewModel
import com.xiaoliu.yuno.feature.home.HomeScreen
import com.xiaoliu.yuno.feature.home.HomeViewModel
import com.xiaoliu.yuno.feature.library.AlbumWallScreen
import com.xiaoliu.yuno.feature.library.AlbumWallViewModel
import com.xiaoliu.yuno.feature.player.FullPlayerScreen
import com.xiaoliu.yuno.feature.player.MiniBarRow
import com.xiaoliu.yuno.feature.player.MiniPlayer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.xiaoliu.yuno.feature.player.PlayerViewModel
import com.xiaoliu.yuno.feature.search.SearchScreen
import com.xiaoliu.yuno.feature.search.SearchViewModel
import com.xiaoliu.yuno.ui.shareYunoLog
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * 根导航：
 *   main（三 Tab 主壳 + 迷你播放器 + Liquid Glass 底栏）
 *   ├── player（全屏播放页：Apple 风格歌词 + M3 毛玻璃控制栏）
 *   ├── album/{albumId}（专辑详情）
 *   └── playlist/{playlistId}（歌单详情）
 * 二级界面（album/playlist）共享 root 层的迷你播放器（真机反馈：
 * 进二级页后底部也要有控制器胶囊），主壳自己的迷你条在此时隐藏。
 */
@Composable
fun AppNavHost(graph: AppGraph, autoOpenPlayer: Boolean = false) {
    val rootNav = rememberNavController()

    // 播放器 VM 提升到根级：歌词只加载一次，迷你播放器与全屏页共享同一实例
    val playerVm: PlayerViewModel = viewModel(factory = graph.viewModelFactory)

    val entry by rootNav.currentBackStackEntryAsState()
    val currentRootRoute = entry?.destination?.route
    val onDetailScreen =
        currentRootRoute == "album/{albumId}" || currentRootRoute == "playlist/{playlistId}"

    // 二级页面的采样层（详情页与 root 迷你播放器共用同一 hazeState）
    val rootHazeState = rememberHazeState()

    val hasTrack by remember {
        PlaybackStateHub.state.map { it.hasTrack }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)

    // ——— 播放页 "跟手" sheet（回滚到 1.0.59 稳定模型） ———
    // 1.0.60~1.0.62 三轮"按手绘图重做"（面板上移/迷你条上滑/Tab 下推联动）
    // 真机全部失败（面板卡上半屏、底栏消失），按用户指令回滚：
    // 播放页整页位移 = 收起进度 × (SHEET_TRAVEL + 84dp)，从屏幕底部长开，
    // 底栏随进度下沉 + 淡出（sheetCover）。跟手/甩开手感（1.0.24 钦定）保留。
    val sheetProgress = remember { Animatable(1f) }
    var sheetVisible by remember { mutableStateOf(false) }
    // 一镜到底：迷你胶囊的真实矩形就是播放页的出生点。
    var miniBounds by remember { mutableStateOf<Rect?>(null) }
    var miniCoverBounds by remember { mutableStateOf<Rect?>(null) }
    // 打开/拖动一开始就冻结起点：底栏会随 sheet 下沉，实时矩形会让封面一路漂。
    var heroStartBounds by remember { mutableStateOf<Rect?>(null) }
    var heroStartCover by remember { mutableStateOf<Rect?>(null) }
    val heroTrack by playerVm.trackFlow.collectAsStateWithLifecycle(initialValue = null)
    val isPlaying by playerVm.isPlayingFlow.collectAsStateWithLifecycle(initialValue = false)
    // 审计 #4：旧法 remember{} 首帧可能取到 0 且永远是 0；Compose insets 会随分发重组更新。
    val statusBarTopPx = WindowInsets.statusBars.getTop(LocalDensity.current)
    // 播放页隐藏状态栏后 insets 归零；共享头部必须用播放页自己记录的进入时高度。
    var playerStatusBarTopPx by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val screenWidthPx = with(density) { configuration.screenWidthDp.dp.toPx() }
    val screenHeightPx = with(density) { configuration.screenHeightDp.dp.toPx() }
    val sheetTravelPx = with(density) { 260.dp.toPx() }

    // ── 一镜到底（3.0.4-r：整页缩放，对照 Cirro）────────────────────────
    // 旧版是「封面单独飞 + 页面淡出 + 主页淡入」三条曲线各走各的，返回时两头顿、中间全黑。
    // 现在详情页整页就是一张卡：从被点卡片的矩形按比例放大到全屏，返回沿同一条进度缩回去。
    // 卡片点下时把矩形交给 coverHandoff；打开详情页时取出来，作为这一页的起点。
    val coverHandoff = remember { CoverHandoff() }
    val rootOrigin = remember { arrayOf(Offset.Zero) }
    // 只在打开那一刻写、详情页首次组合时读一次：普通容器，不触发重组
    val pendingOrigin = remember { arrayOf<Rect?>(null) }
    val pendingKey = remember { arrayOf<String?>(null) }
    val pendingCornerPx = remember { arrayOf(0f) }
    val pendingReturnFade = remember { arrayOf(false) }

    fun openDetail(route: String, key: String) {
        val offer = coverHandoff.take(key)
        pendingOrigin[0] = offer?.rect?.translate(-rootOrigin[0])
        pendingKey[0] = offer?.key
        // 源卡自己的圆角（墙上格子是 2dp，普通卡片是 24dp）；窗口从起飞就该同形。
        pendingCornerPx[0] = offer?.cornerPx?.takeIf { it > 0f }
            ?: with(density) { 24.dp.toPx() }
        // 只有墙上那种和详情页卡面差异大的源卡才做末段交接。
        pendingReturnFade[0] = offer?.returnFade == true
        rootNav.navigate(route)
    }

    fun openAlbum(album: Album) = openDetail("album/${album.id}", album.id)

    // 3.1.2-r：详情页一镜到底的进度放在**根级**。
    //   真机两个症状同源：①先退栈 → 作用域被取消，动画冻在半路；
    //   ②改成播完再退栈 → 底下主页早被移出组合，动画全程黑底。
    //   现在：退栈立刻做（主页马上回来当背景），动画由活着更久的 scope 驱动，两边都对。
    val detailP = remember { Animatable(0f) }
    var detailClosing by remember { mutableStateOf(false) }

    fun openDetailProgress() {
        detailClosing = false
        coverHandoff.reveal = 0f
        scope.launch {
            detailP.snapTo(0f)
            detailP.animateTo(1f, tween(DETAIL_OPEN_MS, easing = LinearEasing))
        }
    }

    fun closeDetail(fadeOnReturn: Boolean = false) {
        if (detailClosing) return
        detailClosing = true
        rootNav.popBackStack()
        scope.launch {
            // 普通卡片：源卡全程藏着，只在动画最后一帧交接（最后一帧已经同矩形同图）。
            // 墙上的格子：卡面样式（2dp 直角、Fit+模糊延伸、叠字）和详情页差得多，
            // 强制最后一帧硬切一定会闪；这类源卡在末段做一次很短的交叉交接。
            detailP.animateTo(0f, tween(DETAIL_CLOSE_MS, easing = LinearEasing)) {
                if (fadeOnReturn) {
                    coverHandoff.reveal = ((DETAIL_RETURN_FADE - value) / DETAIL_RETURN_FADE)
                        .coerceIn(0f, 1f)
                } else if (value <= 0.002f) {
                    coverHandoff.reveal = 1f
                }
            }
            coverHandoff.reveal = 1f
            coverHandoff.hiddenKey = null
            coverHandoff.reveal = 0f
            // 不要在这里把 detailClosing 置回 false：退栈的详情页还在组合里活几百毫秒，
            // 一置回 false 它的状态就跟着跳一下。下一次 openDetailProgress 会重置。
        }
    }

    fun captureHeroStart() {
        if (heroStartBounds == null) {
            heroStartBounds = miniBounds
            heroStartCover = miniCoverBounds
        }
    }

    fun openPlayer() {
        captureHeroStart()
        if (!sheetVisible) sheetVisible = true
        scope.launch {
            sheetProgress.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = 0.92f,
                    stiffness = Spring.StiffnessMedium
                )
            )
        }
    }

    fun closePlayer() {
        captureHeroStart()
        scope.launch {
            sheetProgress.animateTo(1f, tween(300, easing = FastOutLinearInEasing))
            sheetVisible = false
            heroStartBounds = null
            heroStartCover = null
        }
    }

    // 通知点击跳转（"open_lyrics" extra）：App 启动后若有正在播放的歌 → 自动打开歌词页
    LaunchedEffect(Unit) {
        if (autoOpenPlayer && hasTrack) {
            kotlinx.coroutines.delay(200L)   // 等首帧渲染完再弹歌词页
            openPlayer()
        }
    }

    // 迷你条累计位移（向上为负）→ 只走 SHEET_TRAVEL 这段，拖一点就够
    val onMiniDrag: (Float) -> Unit = { totalPx ->
        if (!sheetVisible) captureHeroStart()
        val p = (1f + totalPx / sheetTravelPx).coerceIn(0f, 1f)
        if (p < 1f && !sheetVisible) sheetVisible = true
        scope.launch { sheetProgress.snapTo(p) }
    }
    // 松手：速度优先 —— 向上甩（< -350px/s）无论拖多少都展开；
    // 否则过半展开、不过半回弹
    val onMiniDragEnd: (Float) -> Unit = { velocity ->
        val upwardFling = velocity < -350f
        val halfway = sheetProgress.value < 0.5f
        if (upwardFling || halfway) {
            openPlayer()
        } else {
            scope.launch {
                sheetProgress.animateTo(1f, tween(220, easing = FastOutLinearInEasing))
                sheetVisible = false
                heroStartBounds = null
                heroStartCover = null
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { rootOrigin[0] = it.positionInRoot() }
    ) {
        NavHost(
            navController = rootNav,
            startDestination = "main",
            // 3.0.4-r：真正的转场由 DetailHost 的整页缩放驱动；这里的淡入淡出几乎不改透明度，
            // 只用来让「下面那一页」在动画期间保持组合 —— 打开时主页留在底下，
            // 返回时立刻退栈、主页原地就在（不淡入不缩放），详情页留着播完缩回。
            enterTransition = { DetailEnter },
            exitTransition = { DetailKeepUnder },
            popEnterTransition = { EnterTransition.None },
            popExitTransition = { DetailPopExit }
        ) {
            composable(route = "main") {
                CompositionLocalProvider(LocalCoverHandoff provides coverHandoff) {
                MainShell(
                    graph = graph,
                    playerVm = playerVm,
                    onAlbumClick = { album -> openAlbum(album) },
                    onPlaylistClick = { playlist -> openDetail("playlist/${playlist.id}", playlist.id) },
                    onOpenPlayer = { openPlayer() },
                    miniPlayerHidden = onDetailScreen,
                    onMiniDrag = onMiniDrag,
                    onMiniDragEnd = onMiniDragEnd,
                    onMiniBounds = { miniBounds = it },
                    onMiniCoverBounds = { miniCoverBounds = it },
                    // 只在播放页存在期间推底栏；关掉后归零，不能把底栏永久顶下去
                    sheetCover = { if (sheetVisible) 1f - sheetProgress.value else 0f },
                    sheetOpen = sheetVisible
                )
                }
            }

            composable(
                route = "album/{albumId}",
                arguments = listOf(navArgument("albumId") { type = NavType.StringType })
            ) {
                val origin = remember { pendingOrigin[0].also { pendingOrigin[0] = null } }
                val hideKey = remember { pendingKey[0].also { pendingKey[0] = null } }
                val cornerPx = remember { pendingCornerPx[0].also { pendingCornerPx[0] = 0f } }
                val returnFade = remember {
                    pendingReturnFade[0].also { pendingReturnFade[0] = false }
                }
                DetailHost(
                    progress = { detailP.value },
                    closing = { detailClosing },
                    origin = origin,
                    handoff = coverHandoff,
                    hideKey = hideKey,
                    cardCorner = with(density) { cornerPx.toDp() },
                    returnFade = returnFade,
                    onOpen = { openDetailProgress() },
                    onClose = { closeDetail(returnFade) }
                ) { close ->
                    val vm: AlbumDetailViewModel = viewModel(factory = graph.viewModelFactory)
                    AlbumDetailScreen(
                        vm = vm,
                        onBack = close,
                        hazeState = rootHazeState
                    )
                }
            }

            // 歌单详情（资料库歌单点开）
            composable(
                route = "playlist/{playlistId}",
                arguments = listOf(navArgument("playlistId") { type = NavType.StringType })
            ) {
                val origin = remember { pendingOrigin[0].also { pendingOrigin[0] = null } }
                val hideKey = remember { pendingKey[0].also { pendingKey[0] = null } }
                val cornerPx = remember { pendingCornerPx[0].also { pendingCornerPx[0] = 0f } }
                val returnFade = remember {
                    pendingReturnFade[0].also { pendingReturnFade[0] = false }
                }
                DetailHost(
                    progress = { detailP.value },
                    closing = { detailClosing },
                    origin = origin,
                    handoff = coverHandoff,
                    hideKey = hideKey,
                    cardCorner = with(density) { cornerPx.toDp() },
                    returnFade = returnFade,
                    onOpen = { openDetailProgress() },
                    onClose = { closeDetail(returnFade) }
                ) { close ->
                    val vm: PlaylistDetailViewModel = viewModel(factory = graph.viewModelFactory)
                    PlaylistDetailScreen(
                        vm = vm,
                        onBack = close,
                        hazeState = rootHazeState
                    )
                }
            }
        }

        // 二级界面的迷你控制器（真机反馈：这里也要有播放胶囊；离底留一点气口）
        if (onDetailScreen && hasTrack) {
            MiniPlayer(
                vm = playerVm,
                onExpand = { openPlayer() },
                hazeState = rootHazeState,
                onDragUpdate = onMiniDrag,
                onDragEnd = onMiniDragEnd,
                onBoundsChange = { miniBounds = it },
                onCoverBoundsChange = { miniCoverBounds = it },
                modifier = Modifier
                    .graphicsLayer { alpha = if (sheetVisible) 0f else 1f }
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(bottom = 10.dp)
            )
        }

        // ——— 播放页 sheet（1.0.59 稳定模型：整页位移 + 缩放 + 渐隐） ———
        // 真机反馈修正：播放页要从"迷你控制器所在的位置"长出来，不是从屏幕最底下。
        // 所以收起态只往下挪到迷你条那一带（SHEET_TRAVEL），剩下的靠缩放/渐隐收干净。
        if (sheetVisible) {
            val start = heroStartBounds ?: miniBounds
            val startWidth = start?.width ?: (screenWidthPx * 0.9f)
            val startHeight = start?.height ?: with(density) { 64.dp.toPx() }
            val startLeft = start?.left ?: (screenWidthPx - startWidth) / 2f
            val startTop = start?.top ?: (screenHeightPx - startHeight - with(density) { 96.dp.toPx() })
            // 3.0.8-r：真机「拉开很难看、有形变」的根因是**非等比缩放**——
            //   scaleX 从 0.95 起、scaleY 从 0.08 起，整页被压扁再抻开。
            // 现在只做两件事：① 等比缩放（只跟宽度，0.95→1）；② 一扇从迷你胶囊
            //   长到全屏的圆角窗（clip），内容只在窗里露出来。没有拉伸、没有形变。
            // ⚠️ 方向：p = 1 是**收起**（嵌回迷你胶囊），p = 0 才是全屏。
            //    上一版把两个端点写反了 → 展开时窗口越缩越小、页面往下退，最后整页不见了。
            val capsule = Rect(startLeft, startTop, startLeft + startWidth, startTop + startHeight)
            // 3.3.3-r：窗口和位移都在 graphicsLayer 里按帧计算。
            // 组合阶段不再读 sheetProgress.value，歌词/Haze 不再跟着拖动逐帧重组。
            // 圆角常驻：收起时正好是胶囊的 26dp，展开后仍是 26dp
            val cornerPx = with(density) { 26.dp.toPx() }
            PlayerSheetWindow(
                capsule = capsule,
                progress = { sheetProgress.value },
                cornerPx = PlayerSheet.corner(cornerPx, 0f)
            ) {
                // 正文（歌词页）：保持全屏约束，窗口只负责显示范围，避免拖动时歌词重排。
                FullPlayerScreen(
                    vm = playerVm,
                    onClose = { closePlayer() },
                    modifier = Modifier.fillMaxSize(),
                    heroProgress = { sheetProgress.value },
                    onStatusBarTopPx = { playerStatusBarTopPx = it }
                )
            }
        }

        // 共享头部：迷你条原有的封面/歌名，从胶囊位置连续长成播放页顶栏那一份。
        // 进度读取收在 PlayerHeroHeader 内部，父级 AppNavHost 不跟着每帧重组。
        val hero = heroTrack
        if (sheetVisible && hero != null) {
            val start = heroStartCover ?: miniCoverBounds ?: miniBounds?.let { b ->
                val pad = with(density) { 12.dp.toPx() }
                val side = with(density) { 40.dp.toPx() }
                Rect(b.left + pad, b.top + pad, b.left + pad + side, b.top + pad + side)
            }
            if (start != null) {
                val top = if (sheetVisible) playerStatusBarTopPx.toFloat()
                else statusBarTopPx.toFloat()
                PlayerHeroHeader(
                    track = hero,
                    start = start,
                    endLeftPx = with(density) { 20.dp.toPx() },
                    endTopPx = top + with(density) { 14.dp.toPx() },
                    endCoverPx = with(density) { 62.dp.toPx() },
                    endTextX = with(density) { 96.dp.toPx() },
                    endTextCenterY = top + with(density) { 45.dp.toPx() },
                    screenWidthPx = screenWidthPx,
                    progress = { sheetProgress.value }
                )
            }
        }

    }
}

/**
 * 播放页圆角窗：外层把窗口放到宿主坐标，内层只在自己的窗口局部坐标裁切。
 * 正文仍按全屏尺寸测量，避免拖动过程中歌词/Haze 重新排版。
 */
@Composable
private fun PlayerSheetWindow(
    capsule: Rect,
    progress: () -> Float,
    cornerPx: Float,
    content: @Composable () -> Unit
) {
    val density = LocalDensity.current
    val corner = with(density) { cornerPx.toDp() }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val pageWidthPx = with(density) { maxWidth.toPx() }.roundToInt().coerceAtLeast(1)
        val pageHeightPx = with(density) { maxHeight.toPx() }.roundToInt().coerceAtLeast(1)
        Layout(
            modifier = Modifier.fillMaxSize(),
            content = {
                Layout(
                    modifier = Modifier.clip(RoundedCornerShape(corner)),
                    content = content,
                    measurePolicy = { measurables, _ ->
                        val win = PlayerSheet.window(
                            capsule,
                            progress(),
                            pageWidthPx.toFloat(),
                            pageHeightPx.toFloat()
                        )
                        val child = measurables.single().measure(
                            Constraints.fixed(pageWidthPx, pageHeightPx)
                        )
                        layout(
                            win.width.roundToInt().coerceAtLeast(1),
                            win.height.roundToInt().coerceAtLeast(1)
                        ) {
                            child.place(0, 0)
                        }
                    }
                )
            },
            measurePolicy = { measurables, constraints ->
                val win = PlayerSheet.window(
                    capsule,
                    progress(),
                    pageWidthPx.toFloat(),
                    pageHeightPx.toFloat()
                )
                val window = measurables.single().measure(
                    Constraints.fixed(
                        win.width.roundToInt().coerceAtLeast(1),
                        win.height.roundToInt().coerceAtLeast(1)
                    )
                )
                layout(constraints.maxWidth, constraints.maxHeight) {
                    window.place(win.left.roundToInt(), win.top.roundToInt())
                }
            }
        )
    }
}

/**
 * 播放页共享头部：封面与歌名/艺人从迷你条原位连续长到顶栏位置。
 * 只在 0.02 < p < 0.92 的交接区间绘制，端点与迷你封面、顶栏封面一致。
 */
@Composable
private fun PlayerHeroHeader(
    track: Track,
    start: Rect,
    endLeftPx: Float,
    endTopPx: Float,
    endCoverPx: Float,
    endTextX: Float,
    endTextCenterY: Float,
    screenWidthPx: Float,
    progress: () -> Float
) {
    val d = LocalDensity.current
    // 只有这个轻量共享头会随进度重组；FullPlayerScreen 只拿到 lambda，不重组。
    val p = progress()
    if (p < 0.001f || p >= 0.92f) return
    val t = ((0.92f - p) / 0.90f).coerceIn(0f, 1f)
    // 3.3.9-r：不再在 p=0.02~0.06 与播放页顶栏交叉淡入淡出 —— 那样中途会"换一份"、
    //   坐标差一点就会闪/跳。现在共享头一路画到 p=0，播放页顶栏同时保持隐藏，
    //   最后一帧才换回它（同一位置、同一张图）。
    val alpha = 1f
    val tt = t.coerceIn(0f, 1f)
    fun mix(a: Float, b: Float) = a + (b - a) * tt

    val coverSide = mix(start.width, endCoverPx).coerceAtLeast(1f)
    val coverLeft = mix(start.left, endLeftPx)
    val coverTop = mix(start.top, endTopPx)
    val cornerPx = mix(with(d) { 11.dp.toPx() }, with(d) { 10.dp.toPx() })
    val textLeft = mix(start.right + with(d) { 11.dp.toPx() }, endTextX)
    val titleSp = mix(15f, 20f)
    val artistSp = mix(12f, 16f)
    val textCenterY = mix(start.center.y, endTextCenterY)
    val titlePx = with(d) { titleSp.sp.toPx() }
    val artistPx = with(d) { artistSp.sp.toPx() }
    val textTop = textCenterY - (titlePx + artistPx) * 0.60f
    val textWidthPx = (screenWidthPx - textLeft - with(d) { 120.dp.toPx() })
        .coerceAtLeast(with(d) { 48.dp.toPx() })

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { this.alpha = alpha.coerceIn(0f, 1f) }
    ) {
        AsyncImage(
            model = track.artworkUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .offset { IntOffset(coverLeft.roundToInt(), coverTop.roundToInt()) }
                .size(with(d) { coverSide.toDp() })
                .clip(RoundedCornerShape(with(d) { cornerPx.toDp() }))
        )
        Column(
            Modifier
                .offset { IntOffset(textLeft.roundToInt(), textTop.roundToInt()) }
                .width(with(d) { textWidthPx.toDp() })
        ) {
            Text(
                text = track.title,
                color = Color.White,
                fontSize = titleSp.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = track.artist,
                color = Color.White.copy(alpha = 0.72f),
                fontSize = artistSp.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * 主壳：三 Tab 内导航 + 迷你播放器 + Liquid Glass 底栏。
 *
 * 玻璃装配（Haze 2.x 关键步骤）：
 *   内容区 Modifier.hazeSource(hazeState)          ← 声明"可被采样的背板"
 *   底栏 / 迷你播放器 hazeGlass(input = Backdrop)  ← 在后面做折射+模糊+着色
 *   内容不消费 Scaffold 的 bottom padding —— 列表从玻璃底下穿过，这是液玻的灵魂。
 */
@OptIn(ExperimentalHazeApi::class)
@Composable
private fun MainShell(
    graph: AppGraph,
    playerVm: PlayerViewModel,
    onAlbumClick: (Album) -> Unit,
    onPlaylistClick: (Playlist) -> Unit,
    onOpenPlayer: () -> Unit,
    miniPlayerHidden: Boolean = false,
    onMiniDrag: (Float) -> Unit = {},
    onMiniDragEnd: (Float) -> Unit = {},
    onMiniBounds: ((Rect) -> Unit)? = null,
    onMiniCoverBounds: ((Rect) -> Unit)? = null,
    sheetCover: () -> Float = { 0f },
    /** 播放页是否在场：在场时主壳的迷你条一律让位（避免和播放页顶栏叠成两份） */
    sheetOpen: Boolean = false
) {
    val hazeState = rememberHazeState()
    val innerNav = rememberNavController()
    val entry by innerNav.currentBackStackEntryAsState()
    val currentRoute = entry?.destination?.route


    // 有曲目才浮出迷你播放器（低频流，别整页订阅 50ms 的进度流）
    val hasTrack by remember {
        PlaybackStateHub.state.map { it.hasTrack }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)

    Scaffold(
        containerColor = YunoInk,
        bottomBar = {
            // 播放页展开时，底部控制区（迷你条 + 胶囊 Tab）被"推下去"：
            // 随 sheet 进度整体下沉 + 淡出，而不是被播放页生硬盖住
            Column(
                Modifier.graphicsLayer {
                    val push = sheetCover()
                    translationY = push * 96.dp.toPx()
                    alpha = (1f - push * 1.6f).coerceIn(0f, 1f)
                }
            ) {
                // 二级界面时迷你条交给 root 层显示（此处隐藏避免双份）
                if (hasTrack && !miniPlayerHidden) {
                    MiniPlayer(
                        vm = playerVm,
                        onExpand = onOpenPlayer,
                        hazeState = hazeState,
                        // 3.1.1-r：播放页一拉起就快速隐去胶囊（25% 内淡完），
                        // 这样只有"从它位置长出来的那一份"，不会两份叠在一起
                        modifier = Modifier.graphicsLayer {
                            // 播放页一出现，原位置的胶囊立刻让位（同一矩形、同一张封面，
                            // 看起来就是它被拉起来），不允许两份同时在场
                            alpha = if (sheetOpen && sheetCover() > 0.08f) 0f else 1f
                        },
                        onDragUpdate = onMiniDrag,
                        onDragEnd = onMiniDragEnd,
                        onBoundsChange = onMiniBounds,
                        onCoverBoundsChange = onMiniCoverBounds
                    )
                }
                LiquidGlassBottomBar(
                    currentRoute = currentRoute,
                    onNavigate = { tab ->
                        innerNav.navigate(tab.route) {
                            popUpTo(innerNav.graph.startDestinationId) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    hazeState = hazeState
                )
            }
        }
    ) { innerPadding ->
        // 底栏（迷你控制器 + 胶囊 Tab）实际高度：内容区要让出来。
        // 之前这里用 `{ _ -> }` 把 innerPadding 扔掉，内容一路铺到屏幕底，
        // 专辑墙/三排墙才会被 tab 栏压住、胶囊按钮掉到最下面。
        val bottomBarHeight = innerPadding.calculateBottomPadding()
        Box(
            Modifier
                .fillMaxSize()
                .hazeSource(hazeState)
        ) {
            // 背景：纯黑（真机反馈：要"像素全关"的真黑，不要渐变灰）
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black)
            )
            NavHost(
                navController = innerNav,
                startDestination = BottomTab.HOME.route,
                enterTransition = { fadeIn(tween(220)) + scaleIn(tween(220), initialScale = 0.992f) },
                exitTransition = { fadeOut(tween(150)) },
                popEnterTransition = { fadeIn(tween(200)) },
                popExitTransition = { fadeOut(tween(150)) },
                // 3.0.3-r 沉浸式：不再统一避让状态栏（那就是状态栏下那条大黑边的来源）。
                // 内容画到屏幕最顶，各页自己把标题/按钮让到状态栏下方。
                modifier = Modifier.fillMaxSize()
            ) {
                composable(BottomTab.HOME.route) {
                    val vm: HomeViewModel = viewModel(factory = graph.viewModelFactory)
                    HomeScreen(
                        vm = vm,
                        onAlbumClick = onAlbumClick,
                        onPlaylistClick = onPlaylistClick
                    )
                }
                // 2026-10-29 2.8.0b1：资料库页整页换成专辑墙（旧 LibraryScreen 已删除）
                composable(BottomTab.LIBRARY.route) {
                    val vm: AlbumWallViewModel = viewModel(factory = graph.viewModelFactory)
                    AlbumWallScreen(
                        vm = vm,
                        hazeState = hazeState,
                        bottomInset = bottomBarHeight,
                        onAlbumDetail = onAlbumClick,
                        onPlaylistDetail = onPlaylistClick
                    )
                }
                composable(BottomTab.SEARCH.route) {
                    val vm: SearchViewModel = viewModel(factory = graph.viewModelFactory)
                    val context = LocalContext.current
                    SearchScreen(
                        vm = vm,
                        onAlbumClick = onAlbumClick,
                        hazeState = hazeState,
                        onExportLogs = { shareYunoLog(context) },
                        onLogout = { graph.logoutNow() }
                    )
                }
            }
        }
    }
}

// ============================================================================
// 二级界面的自研转入/转出动画 —— 真机反馈：系统返回动画是"缩小到中间一闪消失"，
// 观感生硬。这里把动画拿回来自己做：
//   进入：轻微向右滑 + 渐显（弹簧感）
//   退出：先缩小（1 → 0.96）+ 渐隐 260ms，播完才真正退栈 —— 系统返回键与
//   页面返回按钮都走这条 close() 路径，不再出现"闪现"。
// ============================================================================

@Composable
private fun DetailHost(
    /** 根级持有的进度（0 = 卡片，1 = 全屏），退栈后仍由根级 scope 继续推进 */
    progress: () -> Float,
    closing: () -> Boolean,
    /** 被点卡片在根坐标里的矩形；null = 没有来源卡片，走轻微侧滑 + 渐显 */
    origin: Rect? = null,
    handoff: CoverHandoff? = null,
    /** 起飞时藏起来的源卡片 key；落回卡片那一帧再显示 */
    hideKey: String? = null,
    /** 源卡自己的圆角；默认 24dp */
    cardCorner: Dp = 24.dp,
    /** 返回末段飞行层淡出，和源卡交叉；墙上格子用 */
    returnFade: Boolean = false,
    onOpen: () -> Unit,
    onClose: () -> Unit,
    content: @Composable (close: () -> Unit) -> Unit
) {
    DisposableEffect(Unit) {
        if (origin != null && hideKey != null) handoff?.hiddenKey = hideKey
        onOpen()
        onDispose {
            // 退栈动画仍由根级 scope 驱动时，详情页可能先 dispose；此时不能
            // 提前显示源卡，否则飞行层尚未落地就会出现双封面/闪帧。
            if (!closing() && hideKey != null && handoff?.hiddenKey == hideKey) {
                handoff.hiddenKey = null
            }
        }
    }

    BackHandler(enabled = !closing()) { onClose() }

    Box(Modifier.fillMaxSize()) {
        // 底下的主页随页面长大轻微压暗，给一点纵深
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = if (origin != null) {
                        ContainerTransform.phases(progress(), closing()).cover
                    } else {
                        progress()
                    }
                }
                .background(Color.Black.copy(alpha = 0.32f))
        )
        // 3.0.5-r：桌面图标式打开 —— 卡片外框 + 先封面、后控件（见 core-ui ContainerTransform）
        ContainerTransformBox(
            origin = origin,
            progress = progress,
            closing = closing,
            cardCorner = cardCorner,
            closingAlpha = {
                if (returnFade) {
                    (progress() / DETAIL_RETURN_FADE).coerceIn(0f, 1f)
                } else {
                    1f
                }
            }
        ) {
            content({ onClose() })
        }
    }
}

private const val DETAIL_OPEN_MS = 620
private const val DETAIL_CLOSE_MS = 560
/** 墙卡返回末段交叉交接占整段返回的比例 */
private const val DETAIL_RETURN_FADE = 0.28f
private val DETAIL_CARD_CORNER = 24.dp
private val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)

// 透明度几乎不变的「占时」转场：真正的动画在 DetailHost 里
private val DetailEnter = fadeIn(tween(DETAIL_OPEN_MS), initialAlpha = 0.999f)
private val DetailKeepUnder = fadeOut(tween(DETAIL_OPEN_MS + 40), targetAlpha = 0.999f)
// 退栈后仍把详情页留在上面播完缩回（动画由根级 scope 驱动，不会被取消）
private val DetailPopExit = fadeOut(tween(DETAIL_CLOSE_MS + 40), targetAlpha = 0.999f)
