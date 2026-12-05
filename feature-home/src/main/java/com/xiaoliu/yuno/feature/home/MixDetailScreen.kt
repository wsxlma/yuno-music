package com.xiaoliu.yuno.feature.home

import com.xiaoliu.yuno.core.ui.transition.HeroBackdropImage
import com.xiaoliu.yuno.core.ui.transition.reportCoverHeight
import com.xiaoliu.yuno.core.ui.transition.LocalDetailClosing
import com.xiaoliu.yuno.core.ui.transition.LocalDetailReveal
import com.xiaoliu.yuno.core.ui.transition.LocalDetailBackdrop
import com.xiaoliu.yuno.core.ui.transition.detailReveal
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.BoxWithConstraints
import com.xiaoliu.yuno.core.ui.component.rememberMergedPalette
import androidx.compose.ui.geometry.Offset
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
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import com.xiaoliu.yuno.core.model.HomeMixKind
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.rememberAsyncImagePainter
import com.xiaoliu.yuno.core.model.HomeMix
import com.xiaoliu.yuno.core.model.Track
import com.xiaoliu.yuno.core.ui.component.rememberArtworkPalette

/** 每日推荐 / 私人雷达 / 最近七天最常听共用的集合详情页。 */
@Composable
fun MixDetailScreen(
    mix: HomeMix,
    onBack: () -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onPlayAll: (List<Track>, Boolean) -> Unit,
    modifier: Modifier = Modifier,
    /** 一镜到底飞行时为 0：顶部大图由共享封面代画，自己先隐身（绘制阶段读，不重组）。 */
    heroAlpha: () -> Float = { 1f },
    /** 顶部大图在根坐标里的矩形（位置 + 尺寸，不被滚动裁剪），作为共享封面的终点。 */
    onHeroBounds: (androidx.compose.ui.geometry.Rect) -> Unit = {}
) {
    val singlePalette = rememberArtworkPalette(mix.artworkUrl)
    // 3.2.9-r：最近七天页必须和卡面用同一批封面（weeklyArtUrls），
    // 主题色也从这三张的合并色板里挑，不能再退回单张封面。
    val weeklyUrls = remember(mix) { weeklyArtUrls(mix) }
    val weeklyPalette = rememberMergedPalette(weeklyUrls)
    val isWeekly = mix.kind == HomeMixKind.WEEKLY
    val themeSeed = if (isWeekly) {
        weeklyPalette.swatches.maxByOrNull { it.color.chroma() }?.color ?: weeklyPalette.edge
    } else {
        singlePalette.edge
    }
    val theme = com.xiaoliu.yuno.core.ui.theme.ArtworkTheme.from(themeSeed)

    com.xiaoliu.yuno.core.ui.theme.ProvideArtworkTheme(themeSeed) {
    Box(
        modifier
            .fillMaxSize()
            .background(theme.background)
    ) {
        // 3.3.6-r：模糊底图整页常驻，不跟列表滚走（与专辑页/歌单页同一套修法）。
        //   weekly 保持自己的多封面流动底，其它 Mix 用封面重模糊。
        if (isWeekly) {
            WeeklyFlowBackdrop(weeklyPalette, Modifier.fillMaxSize())
        } else {
            HeroBackdropImage(mix.artworkUrl, Modifier.fillMaxSize())
        }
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
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 160.dp)
        ) {
            item(key = "hero") {
                // 3.0.4-r：与专辑页同一版式。封面满宽 1:1 从屏幕最顶开始（状态栏图标浮在图上），
                // 底下是同图放大重模糊 + 主题色渐变；清晰封面自身底部 30% 用 DstIn 渐隐进模糊底，
                // 不再有单独的 180dp 模糊条（它的上边缘就是那条硬线）。
                val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                val detailMask = LocalDetailReveal.current
                val detailClosing = LocalDetailClosing.current
                val detailBackdrop = LocalDetailBackdrop.current
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val coverSize = maxWidth
                    // 3.0.9-r：封面按图片真实长宽比铺开，不再固定 1:1
                    val probe = rememberAsyncImagePainter(mix.artworkUrl)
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
                        // hero 里不再画自己的模糊底/实底 scrim：底图已经在整页层常驻，
                        // 这里再画一份就会出现"滚走一块、下面又一块"的硬接缝。
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(coverHeight)
                    .reportCoverHeight()
                                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                                .drawWithContent {
                                    drawContent()
                                    val mask = detailMask().coerceIn(0f, 1f)
                                    // 返回末段窗口已经缩到卡片大小，封面底部若还按详情页
                                    // 的规则渐隐，就会把整页的模糊底/主题底透出来；落地后
                                    // 主页卡片再补自己的黑色渐变，看起来像闪了一下。
                                    // 这里让渐隐随 cover 进度一起收掉：窗口落到卡片时封面
                                    // 是实心的，和源卡裁出来的那块图完全一致。
                                    val bottomFade = if (detailClosing()) {
                                        (1f - mask) *
                                            (detailBackdrop() / 0.48f).coerceIn(0f, 1f)
                                    } else {
                                        1f - mask
                                    }
                                    drawRect(
                                        brush = Brush.verticalGradient(
                                            0f to Color.Black,
                                            0.70f to Color.Black,
                                            1f to Color.Black.copy(alpha = bottomFade)
                                        ),
                                        blendMode = BlendMode.DstIn
                                    )
                                }
                        ) {
                            if (mix.kind == HomeMixKind.WEEKLY) {
                                WeeklyCollage(mix, detailMask)
                            } else {
                                AsyncImage(
                                    model = mix.artworkUrl,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                        // 顶部很淡的黑→透明，浅色封面上状态栏图标也看得清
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
                                .detailReveal(hideOnClosing = true)
                                .statusBarsPadding()
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            CircleButton(onBack) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = Color.White)
                            }
                        }
                    }
                }
            }
            item(key = "head") {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = mix.title,
                        color = Color.White,
                        fontSize = 27.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = mix.subtitle,
                        color = Color.White.copy(alpha = 0.82f),
                        fontSize = 17.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
            item(key = "actions") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 44.dp, vertical = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    CircleButton({ onPlayAll(mix.tracks, true) }) {
                        Icon(Icons.Rounded.Shuffle, "随机播放", tint = Color.White)
                    }
                    Box(
                        Modifier
                            .width(154.dp)
                            .height(62.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                            .clickable { onPlayAll(mix.tracks, false) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.PlayArrow, "播放", tint = Color.Black, modifier = Modifier.size(36.dp))
                    }
                    CircleButton({}) {
                        Icon(Icons.Rounded.StarBorder, "收藏", tint = Color.White)
                    }
                }
            }
            itemsIndexed(mix.tracks, key = { _, t -> t.id }) { index, track ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(theme.surface)
                        .clickable { onPlayTrack(track, mix.tracks) }
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = (index + 1).toString(),
                        color = Color.White.copy(alpha = 0.58f),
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
                    Text("⋮", color = Color.White.copy(alpha = 0.6f), fontSize = 20.sp)
                }
            }
        }
    }
    }
}

/**
 * 「最近七天最常听」的展开态封面（3.2.0-r）。
 *
 * 这块在主页上本来就是**三枚圆图**的拼贴，不是一张封面。所以展开后给它一套自己的
 * 构图：六七颗大小不一的圆形封面。前三颗的位置按主页卡片的比例摆，一镜到底放大/缩回
 * 时首尾对得上；其余几颗是展开态才有的，"放气球"——退出时随 reveal 往下掉、往外飘、
 * 一起淡出，回到三颗的样子。
 */
/** 展开态底图：和主页卡片同一套「多封面取色 + 漂移」，只是铺满整块 hero。 */
@Composable
private fun WeeklyGradientBackdrop(
    palette: com.xiaoliu.yuno.core.ui.component.ArtworkPalette,
    modifier: Modifier = Modifier
) {
    val colors = remember(palette) {
        palette.swatches.map { it.color }
            .ifEmpty { listOf(palette.dominant, palette.light) }
    }
    val transition = rememberInfiniteTransition(label = "weeklyHero")
    val t by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(7000, easing = LinearEasing), RepeatMode.Reverse),
        label = "weeklyHeroT"
    )
    androidx.compose.foundation.Canvas(modifier) {
        drawRect(Color.Black)
        val twoPi = (2.0 * Math.PI).toFloat()
        colors.forEachIndexed { i, c ->
            val phase = i * 2.0944f
            val cx = size.width * (0.32f + 0.30f * kotlin.math.sin(twoPi * t + phase).toFloat())
            val cy = size.height * (0.50f + 0.42f * kotlin.math.cos(twoPi * (t * 0.73f) + phase * 1.3f).toFloat())
            val r = maxOf(size.width, size.height) * (0.62f + 0.10f * i)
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
    }
}

@Composable
private fun WeeklyCollage(mix: HomeMix, reveal: () -> Float) {
    val urls = remember(mix) {
        (weeklyArtUrls(mix) + mix.tracks.mapNotNull { it.artworkUrl })
            .distinct()
            .take(7)
            .ifEmpty { listOf(mix.artworkUrl) }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = maxWidth
        val h = maxHeight
        val hPx = with(androidx.compose.ui.platform.LocalDensity.current) { h.toPx() }
        val wPx = with(androidx.compose.ui.platform.LocalDensity.current) { w.toPx() }
        // fx / fy = 圆心位置（相对宽高）；fr = 半径（相对宽）；extra = 展开态才出现
        val spots = listOf(
            floatArrayOf(0.92f, 0.32f, 0.20f, 0f),
            floatArrayOf(0.62f, 0.76f, 0.155f, 0f),
            floatArrayOf(0.55f, 0.22f, 0.10f, 0f),
            floatArrayOf(0.24f, 0.60f, 0.185f, 1f),
            floatArrayOf(0.36f, 0.87f, 0.12f, 1f),
            floatArrayOf(0.13f, 0.26f, 0.105f, 1f),
            floatArrayOf(0.80f, 0.60f, 0.075f, 1f)
        )
        spots.forEachIndexed { i, sp ->
            val url = urls[i % urls.size]
            val d = w * sp[2] * 2f
            val cx = w * sp[0]
            val cy = h * sp[1]
            val extra = sp[3] > 0.5f
            Box(
                Modifier
                    .offset(x = cx - d / 2f, y = cy - d / 2f)
                    .size(d)
                    .graphicsLayer {
                        if (extra) {
                            // 放气球：reveal 1 → 0 时向上飘、向外散、淡出
                            val v = reveal().coerceIn(0f, 1f)
                            alpha = v
                            translationY = -(1f - v) * hPx * 0.55f
                            translationX = (1f - v) * (if (i % 2 == 0) 1f else -1f) * wPx * 0.18f
                        }
                    }
                    .clip(CircleShape)
            ) {
                AsyncImage(
                    model = url,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

@Composable
private fun CircleButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier
            .size(56.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Color.White.copy(alpha = 0.10f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { content() }
}

private fun Color.darken(factor: Float) = Color(red * factor, green * factor, blue * factor, alpha)

/** 取三张合并色板里“最不像灰”的一色当主题种子。 */
private fun Color.chroma(): Float = maxOf(red, green, blue) - minOf(red, green, blue)

private fun Color.lighten(amount: Float) = Color(
    (red + (1f - red) * amount).coerceIn(0f, 1f),
    (green + (1f - green) * amount).coerceIn(0f, 1f),
    (blue + (1f - blue) * amount).coerceIn(0f, 1f),
    alpha
)