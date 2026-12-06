package com.xiaoliu.yuno.feature.player

import androidx.compose.animation.core.FastOutSlowInEasing
import com.xiaoliu.yuno.core.ui.easeOutCubic
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.os.Build
import com.xiaoliu.yuno.core.model.LyricGap
import com.xiaoliu.yuno.core.model.LyricLine
import com.xiaoliu.yuno.core.model.LyricsTimeline
import com.xiaoliu.yuno.core.ui.component.LyricFont
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.withTimeoutOrNull

// ============================================================================
// 【Apple Music 风格·竖屏歌词页】—— 2.0.0 逐字渲染重写
//
// 对照官方 Apple Music 6.5.2（REA 逆向）的真机制：
//   · 逐字高亮 = notifyWordHighlight(lineId, wordId, **duration**, isSung)
//     —— **每个字的点亮是带时长的渐变**，不是瞬间跳白。这就是
//     "从左到右渐渐亮起来"的真身。
//   · 已亮字用 LinkedHashSet 增量记录，**不重排整行**（不逐帧重算）。
//
// 2.0.0 根治的三个真机 bug（病根都在「词 vs 字」粒度混乱）：
//   bug1 逐字按词组整组亮  → 粒度改成**字**，一字一时间域
//   bug2 卡拉OK左→右渐亮丢失 → 恢复字内 reveal 渐变（不是跳白）
//   bug3 有些字唱到后消失    → 裁剪框不再可能反转（跨折行的字不裁剪）
//
// 性能约定（不变）：只有「当前行 / 唱过行」读 50ms 进度流，
// 未唱到的行走零状态 StaticLyricLine。
// ============================================================================

// 排版参数
private val LyricFontSize = 34.sp
/**
 * 句与句之间的竖向间距（每行上下各一份，所以实际句间距 = 本值 × 2）。
 *
 * 真机 Beta7：句间距收到原来的 4/7（去掉 3/7）—— 28dp → 16dp。
 */
private val LyricLineSpacing = 16.dp

internal const val UNSUNG_ALPHA = 0.20f     // 未唱字：偏黑灰，背景可透
private const val INACTIVE_ALPHA = 0.18f
// ↑ 非当前行统一暗档（真机 v2：未唱句全部同一档「非常暗、非常通透」
//   —— 不允许下一句有中间亮；唱到才亮起）
private const val BG_VOCAL_ALPHA = 0.55f   // 背景人声（x-bg）
private const val BG_FONT_SCALE = 0.82f

/**
 * 字放大终值（已唱字锁定值，「花开不谢」不回弹）。
 *
 * 真机 Beta7 微调：1.08 → **1.036**（用户给的目标值 1.0358 四舍五入）。
 * 行级歌词 [SyncedLine] 唱完保持的放大同步改成同一数值，两处观感一致。
 */
internal const val CHAR_SCALE = 1.036f
/** 长按进浮动歌词的判定时长（真机反馈：系统默认 ~500ms 太短易误触） */
private const val LONG_PRESS_MS = 700L

/** 放大后字间最小留白（px） */
private const val CHAR_GAP = 12f

// 真机 Beta7：字与字之间的左右间距略窄 → 整体放大 0.023 倍（×1.023）
private val KARAOKE_LETTER_SPACING = 2.046.sp
private val BG_LETTER_SPACING = 0.5115.sp

private val KaraokeStyle = TextStyle(
    fontSize = LyricFontSize,
    // 折行间距与静态行同一公式（收到 3/5），避免一句里动态/静态切换时行距跳变
    lineHeight = (LyricFontSize.value + (LyricFontSize.value * 0.32f + 12f) * 0.6f).sp,
    fontWeight = FontWeight.Medium,
    letterSpacing = KARAOKE_LETTER_SPACING
)

private val LineLevelStyle = TextStyle(
    fontSize = LyricFontSize,
    lineHeight = (LyricFontSize.value * 1.25f + 12f).sp,
    fontWeight = FontWeight.Medium,
    letterSpacing = BG_LETTER_SPACING
)

/**
 * 折行行高（真机 Beta7）：两行之间的**间距**收到原来的 3/5。
 *
 * 间距 = lineHeight − 字号；旧版间距偏大（见 [StaticLyricLine]），
 * 这里统一按 `字号 + 旧间距 × 0.6` 重算，逐字行与静态行都用它，
 * 避免同一句里动态/静态切换时行距跳变。
 */
private fun wrappedLineHeight(fontScale: Float): TextUnit {
    val fs = LyricFontSize.value * fontScale
    val oldLineHeight = LineLevelStyle.lineHeight.value * fontScale + 12f
    val oldGap = oldLineHeight - fs
    return (fs + oldGap * 0.6f).sp
}

/*
 * 3.0.7-r 统一排版：静态 / 逐字 / 行级三种行用**同一套**字重、字距、行高、宽度。
 * 旧版三套参数各不相同（Light/Medium、0.51/2.046sp、100%/92%），每句开唱那一帧
 * 都从静态行切成逐字行 → 整句重排、字往右跳，最右边的字被挤出去切掉。
 */
// 3.2.1-r：改回 100%（行本身已有 24dp 内边距）。
//   0.86 时静态行与逐字行的可用宽度差了几像素，唱到那一句会突然折行
//   ——「至少我很堅強我很坦蕩」一行 → 「坦蕩」被挤到第二行。
private const val LINE_WIDTH_FRACTION = 1f
private val LYRIC_LETTER_SPACING = 1.02.sp
/**
 * 3.0.9-r：SemiBold 真机看「字太粗」，回到 Medium；
 * 逐字行与静态行仍是同一个字重，换句不会因为字重不同重排。
 */
private val LYRIC_WEIGHT = FontWeight.Medium

/** 唱到的字上浮量（字号比例）：随字自己的进度 smoothstep 浮起，只位移不放大 */
private const val CHAR_RISE_EM = 0.08f

/** 下一句提前这么久切成逐字行：只为预热文字测量，不影响亮度 */
private const val PREWARM_MS = 240L

/** 景深：离锚点行越远越暗、越虚；DEPTH_ROWS 行以外封顶 */
private const val DEPTH_ROWS = 4
private const val DEPTH_DIM = 0.45f
private val DEPTH_BLUR = 4.4.dp

/** 等待球用的「·」：中文字体里偏小，单独放大；三颗中心间距按字号比例 */
// 3.0.10-r：真机「三个特别小的点，观感极差」→ 放大到 2.6 倍字号（墨迹约 10dp），
// 间距按**基础字号**算，不跟着放大倍数一起变宽。
private const val DOT_FONT_SCALE = 3.4f
private const val DOT_STEP_EM = 0.70f

private fun lyricTextStyle(
    family: FontFamily?,
    fontScale: Float = 1f,
    fontStyle: FontStyle = FontStyle.Normal
) = TextStyle(
    color = Color.White,
    fontSize = LyricFontSize * fontScale,
    lineHeight = wrappedLineHeight(fontScale),
    fontWeight = LYRIC_WEIGHT,
    fontStyle = fontStyle,
    letterSpacing = (LYRIC_LETTER_SPACING.value * fontScale).sp,
    fontFamily = family
)

// ============================================================================
// 字级模型 —— bug1 的根治点
// ============================================================================

/**
 * 一个字（渲染的最小单位），有**自己独立的时间域**。
 *
 * 1.0.75 的 `Word.text` 可以是词组（"AB"），一个 Word 一个格子一个点亮时刻
 * → 唱到 A 就连着 B 一起亮一起放大。这里把最小单位钉死成「字」，
 * 词只是字的分组，不再决定点亮粒度。
 */
data class LyricChar(
    val text: String,
    val startMs: Long,
    val endMs: Long
) {
    /** 字内进度 0..1 —— 卡拉 OK「从左到右渐渐亮」的唯一输入 */
    fun progressAt(posMs: Long): Float = when {
        posMs <= startMs -> 0f
        posMs >= endMs -> 1f
        else -> {
            val span = (endMs - startMs).coerceAtLeast(1L)
            ((posMs - startMs).toFloat() / span).coerceIn(0f, 1f)
        }
    }
}

/**
 * 把一行展开成**字序列**。
 *
 * 源数据只给词级时间戳时（Apple TTML 的 span / 网易云 YRC / 增强 LRC），
 * 在词内均分成字级 —— 这样「从左到右渐渐亮」在词内部也能逐字推进，
 * 不会退化成「词组一起亮」。
 */
fun expandChars(line: LyricLine): List<LyricChar> {
    val out = ArrayList<LyricChar>(line.words.sumOf { it.text.length })
    for (w in line.words) {
        // ⚠️ 必须按**码点**拆，不能用 toList() 按 UTF-16 码元拆。
        // 增补平面字符（emoji / CJK 扩展 B 等 > U+FFFF）会被拆成两个孤立代理项：
        //   · 各自单独测量绘制 → 各画一个 U+FFFD 菱形（真机 3.8.6-r：「最??的事」两个豆腐块）
        //   · 低位代理的字格取自整行布局的**簇中间偏移**，Skia 返回簇右边缘 = 下一个字的左边缘
        //     → 菱形正好压在下一个汉字上（两层都是白，汉字只露边缘，看着像被盖住）
        val chars = ArrayList<String>(w.text.length)
        var i = 0
        while (i < w.text.length) {
            val cp = w.text.codePointAt(i)
            val len = Character.charCount(cp)
            chars += w.text.substring(i, i + len)
            i += len
        }
        val n = chars.size
        if (n == 0) continue
        // 每个字至少 1ms，避免 0 时长导致 progress 恒 1（整组瞬间点亮）
        val endMs = maxOf(w.endMs, w.startMs + n)
        val span = endMs - w.startMs
        chars.forEachIndexed { idx, text ->
            val st = w.startMs + span * idx / n
            val e = w.startMs + span * (idx + 1) / n
            out += LyricChar(text, st, maxOf(e, st + 1))
        }
    }
    return out
}

/** 单个字的格子（从整行布局读坐标，折行位置对齐） */
data class WordCell(
    val top: Float,
    val bottom: Float,
    val left: Float,
    val right: Float,
    /** 该字是否**跨越折行** —— 跨行时裁剪矩形无法定义，必须整字不裁剪画 */
    val wraps: Boolean = false,
    /**
     * 该字所在行的基线（相对整行 textLayout 顶部）。
     * 逐字画的时候用它把单字 layout 的基线钉回整行位置，
     * 避免单字布局的行高/上沿和整行布局不一致导致第二行跳。
     */
    val baseline: Float = 0f
) {
    /** 安全宽度：只由该字在本行的可见宽度决定，不再因 wraps 直接归 0。
 * 行尾字（结束恰好落在下一行起点）也必须能左到右推光。
 */
    val safeWidth: Float get() = (right - left).coerceAtLeast(0f)
}

// ============================================================================
// 歌词列表
// ============================================================================

/**
 * 歌词列表。
 *
 * @param positionMs 播放进度（State 形式传入，实现"只有当前行重组"）
 * @param onLineClick 点击某行 → seek 到该行
 * @param onLineLongPress 长按某行 → 进入歌词聚焦
 * @param scrollPaused 聚焦态时冻结自动滚动
 * @param peekFraction 上一条"唱过、滚上去"的歌词露出比例（竖屏 3/4，横屏 1/3）
 * @param waitForLyrics 引擎侧等待态（歌词尚未到达）→ 等待球优先占位
 */
@Composable
fun LyricsView(
    timeline: LyricsTimeline,
    positionMs: State<Long>,
    modifier: Modifier = Modifier,
    onLineClick: ((LyricLine) -> Unit)? = null,
    onLineLongPress: ((LyricLine, Offset, Rect) -> Unit)? = null,
    scrollPaused: Boolean = false,
    focusProgress: Float = 0f,
    topInsetPx: Float = 0f,
    peekFraction: Float = 0.75f,
    waitForLyrics: Boolean = false
) {
    val listState = rememberLazyListState()
    val lines = remember(timeline) { timeline.allLines() }

    val currentIndex by remember(timeline) {
        derivedStateOf { timeline.indexOfLineAt(positionMs.value) }
    }
    // 3.0.7-r：等待球是列表里真正的一行（插在它等的那一句前面），时间窗只看播放位置。
    // derivedStateOf 只在进出空档时通知，不会每帧重组整列。
    val activeGap by remember(timeline) {
        derivedStateOf { timeline.gapAt(positionMs.value) }
    }
    // 3.0.9-r：换句卡顿的根因 —— 逐字行要现场量整行 + 每个字各量一次，
    // 3.0.7-r 删掉 leadIndex 后这段测量正好落在换句那一帧。
    // 这里只把「下一句提前 240ms 切成逐字行」留着（只为预热测量缓存，**不提前变亮**）。
    val prewarmIndex by remember(timeline) {
        derivedStateOf { timeline.indexOfLineAt(positionMs.value + PREWARM_MS) }
    }
    val rows = remember(timeline) { buildLyricRows(lines.size, timeline.gaps) }
    val lineRow = remember(rows) {
        IntArray(lines.size).also { arr ->
            rows.forEachIndexed { r, row -> if (row is LyricRow.Line) arr[row.index] = r }
        }
    }
    // 滚动 / 景深的锚点行：空档里是等待球那一行，否则是当前句
    val targetRow by remember(rows) {
        derivedStateOf {
            val g = activeGap
            when {
                g != null -> rows.indexOfFirst { it is LyricRow.Dots && it.gap == g }.coerceAtLeast(0)
                currentIndex < 0 -> lineRow.firstOrNull() ?: 0
                else -> lineRow.getOrElse(currentIndex) { 0 }
            }
        }
    }
    val dragged by listState.interactionSource.collectIsDraggedAsState()
    val motion = remember { LineMotionState() }
    // 等待球行 ↔ 歌词行不是换句，不能套“先补偏移再回弹”的换句弹簧，
    // 否则开唱第一句会出现向下拉一下、再向上闪一下。
    val previousTargetRow = remember { intArrayOf(-1) }

    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val anchorPx = with(density) {
            if (topInsetPx > 0f) {
                // ⚠️ 锚点必须用**和行渲染同一套行高**（wrappedLineHeight）。
                val lineH = with(density) { wrappedLineHeight(1f).toDp() }
                val lineBox = lineH + LyricLineSpacing * 2
                val peek = lineBox * peekFraction.coerceIn(0f, 1f)
                (topInsetPx.toDp() + peek + 4.dp).toPx()
            } else {
                (maxHeight * 0.42f).toPx()
            }
        }.toInt()
        val topPad = with(density) { anchorPx.toFloat().toDp() }
        val bottomPad = with(density) { maxHeight * 0.52f }

        // 3.0.7-r 弹簧换句（见 LineMotion）：换句那一帧列表直接跳到位，
        // 每一行先补回跳动距离（视觉上还在原地），再按弹簧回 0；越往下起步越晚、越拖。
        LaunchedEffect(targetRow, scrollPaused, topPad) {
            if (scrollPaused || rows.isEmpty()) {
                motion.clear()
                return@LaunchedEffect
            }
            if (dragged) return@LaunchedEffect
            val previousWasDots = rows.getOrNull(previousTargetRow[0]) is LyricRow.Dots
            val targetIsDots = rows.getOrNull(targetRow) is LyricRow.Dots
            previousTargetRow[0] = targetRow
            // 等待球行收完时，第一行会随着行高归零自然回到锚点；
            // 这里再 scrollToItem 会把它往上拽一下，形成开唱瞬间的闪烁。
            if (previousWasDots && !targetIsDots) {
                motion.clear()
                return@LaunchedEffect
            }
            val info = listState.layoutInfo
            val viewport = info.viewportSize.height
            val before = info.visibleItemsInfo.firstOrNull { it.index == targetRow }?.offset
            // 进入等待球（targetIsDots）同样走弹簧补偿：上一句被自然推上去，
            // 而不是瞬时闪一行。离开等待球仍由行高归零自然回落。
            val springy = !previousWasDots &&
                before != null && before != 0 && viewport > 0 && abs(before) <= viewport
            val kick = if (springy) LineMotionState.Kick(before!!.toFloat(), targetRow) else null
            // 先挂上位移再滚动：同一帧生效，不会闪一下新位置
            kick?.let { motion.add(it) }
            runCatching { listState.scrollToItem(targetRow, 0) }
            if (kick == null) return@LaunchedEffect
            var corrected = false
            while (motion.isActive()) {
                withFrameNanos { t -> motion.tick(t) }
                if (!corrected) {
                    corrected = true
                    // 用真实落点修正估计（等待球行高变化时 after 不一定是 0）
                    listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == targetRow }
                        ?.let { kick.delta = (before!! - it.offset).toFloat() }
                }
            }
        }

        val lift = easeOutCubic(((focusProgress - 0.26f) / 0.74f).coerceIn(0f, 1f))
        val shrink = 1f - 0.12f * lift
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = shrink
                    scaleY = shrink
                    transformOrigin = TransformOrigin(0.5f, 0f)
                },
            contentPadding = PaddingValues(top = topPad, bottom = bottomPad)
        ) {
            itemsIndexed(rows, key = { _, row -> row.key }) { rowIndex, row ->
                // 景深：离锚点行越远越暗越虚（第 2 行起），跟着换句一起过渡；手指拖动时全部清晰
                val distance = abs(rowIndex - targetRow)
                val depthAnim = animateFloatAsState(
                    targetValue = if (dragged) 0f else distance.coerceAtMost(DEPTH_ROWS).toFloat(),
                    animationSpec = tween(420, easing = FastOutSlowInEasing),
                    label = "depth"
                )
                // 3.0.9-r：模糊单独一层，且只在「档位」变化时才重挂。
                //   换句那 420ms 里位移每帧都在动，模糊若和位移挤在同一层，
                //   每帧都会重建一次高斯 → 正是「每换一行卡一下」。
                val blurTiers = remember(density) {
                    val canBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    val maxPx = with(density) { DEPTH_BLUR.toPx() }
                    List(DEPTH_ROWS + 1) { tier ->
                        val r = maxPx * ((tier - 1f) / (DEPTH_ROWS - 1)).coerceIn(0f, 1f)
                        if (canBlur && r > 0.5f) BlurEffect(r, r, TileMode.Decal) else null
                    }
                }
                val tier by remember {
                    derivedStateOf { (depthAnim.value + 0.5f).toInt().coerceIn(0, DEPTH_ROWS) }
                }
                val depthModifier = Modifier
                    .graphicsLayer {
                        translationY = motion.offsetFor(rowIndex)
                        val far = ((depthAnim.value - 1f) / (DEPTH_ROWS - 1)).coerceIn(0f, 1f)
                        alpha = 1f - DEPTH_DIM * far
                    }
                    .graphicsLayer { renderEffect = blurTiers[tier] }

                when (row) {
                    is LyricRow.Dots -> WaitingDotsRow(
                        gap = row.gap,
                        active = activeGap == row.gap,
                        positionMs = positionMs,
                        modifier = depthModifier.padding(horizontal = 24.dp)
                    )

                    is LyricRow.Line -> {
                        val index = row.index
                        val line = lines[index]
                        // 空档里上一句已成过去时（暗回去），锚点交给等待球
                        val isCurrent = index == currentIndex && activeGap == null
                        val wasLineCurrent = index <= currentIndex || index == prewarmIndex
                        // 先到位再亮：亮起晚 LIGHT_DELAY_MS（照 Apple 录屏的顺序），暗回去不延迟
                        val focus by animateFloatAsState(
                            targetValue = if (isCurrent) 1f else 0f,
                            animationSpec = tween(
                                durationMillis = 480,
                                delayMillis = if (isCurrent) LineMotion.LIGHT_DELAY_MS else 0,
                                easing = FastOutSlowInEasing
                            ),
                            label = "lineFocus"
                        )
                        // 「花开不谢」：本句还在播就保持浮起，成过去时随滚动落回
                        val lineZoom by animateFloatAsState(
                            targetValue = if (isCurrent) 1f else 0f,
                            animationSpec = tween(480, easing = FastOutSlowInEasing),
                            label = "lineZoom"
                        )
                        var rowRect by remember { mutableStateOf(Rect.Zero) }
                        val rowModifier = depthModifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = LyricLineSpacing)
                            .onGloballyPositioned { rowRect = it.boundsInRoot() }
                            .then(
                                if (onLineClick != null || onLineLongPress != null) {
                                    // 700ms 计时 + 2.5 倍滑动容差。3.0.7-r 去掉整行 clip：它会切掉浮起/放大的字。
                                    Modifier.pointerInput(line) {
                                        awaitEachGesture {
                                            val down = awaitFirstDown(requireUnconsumed = false)
                                            val id = down.id
                                            val longPressed = withTimeoutOrNull(LONG_PRESS_MS) {
                                                var held = true
                                                while (held) {
                                                    val ev = awaitPointerEvent()
                                                    val ch = ev.changes.firstOrNull { it.id == id }
                                                    if (ch == null || !ch.pressed) {
                                                        held = false
                                                    } else {
                                                        val moved = (ch.position - down.position).getDistance()
                                                        if (moved > viewConfiguration.touchSlop * 2.5f) {
                                                            held = false
                                                        }
                                                    }
                                                }
                                                false
                                            } == true

                                            if (longPressed) {
                                                onLineLongPress?.invoke(
                                                    line, rowRect.topLeft + down.position, rowRect
                                                )
                                            } else {
                                                onLineClick?.invoke(line)
                                            }
                                        }
                                    }
                                } else Modifier
                            )

                        when {
                            line.isBackground -> StaticLyricLine(
                                text = line.plainText, modifier = rowModifier,
                                alpha = BG_VOCAL_ALPHA, fontScale = BG_FONT_SCALE,
                                fontStyle = FontStyle.Italic, focus = focus
                            )

                            line.isLineLevel -> SyncedLine(
                                line = line, timeline = timeline, lineIndex = index,
                                wasLineCurrent = wasLineCurrent, focus = focus,
                                lineZoom = lineZoom,
                                positionMs = positionMs, modifier = rowModifier
                            )

                            else -> KaraokeLine(
                                line = line, timeline = timeline,
                                wasLineCurrent = wasLineCurrent, isLit = isCurrent, focus = focus,
                                lineZoom = lineZoom,
                                positionMs = positionMs, modifier = rowModifier
                            )
                        }
                    }
                }
            }
        }
    }
}

// ============================================================================
// 列表行模型：歌词行 + 等待球行
// ============================================================================

private sealed interface LyricRow {
    val key: String

    data class Line(val index: Int) : LyricRow {
        override val key: String get() = "l$index"
    }

    data class Dots(val gap: LyricGap) : LyricRow {
        override val key: String get() = "g${gap.nextLine}"
    }
}

/** 等待球插在它要等的那一句前面（前奏 → 第 0 句前，间奏 → 下一句前） */
private fun buildLyricRows(lineCount: Int, gaps: List<LyricGap>): List<LyricRow> {
    val byNext = gaps.associateBy { it.nextLine }
    val out = ArrayList<LyricRow>(lineCount + gaps.size)
    for (i in 0 until lineCount) {
        byNext[i]?.let { out += LyricRow.Dots(it) }
        out += LyricRow.Line(i)
    }
    return out
}

/**
 * 换句弹簧的运行时：一串「踢」（每次换句一个），每行的位移 = 所有未静止的踢之和。
 * 只有 [nowNs] 是快照状态 —— 每帧只让 graphicsLayer 重放，不重组。
 */
private class LineMotionState {
    class Kick(var delta: Float, val target: Int) {
        var startNs = -1L
    }

    private val kicks = ArrayList<Kick>()
    private var nowNs by mutableLongStateOf(0L)

    fun add(k: Kick) {
        kicks += k
        nowNs += 1   // 让各行立刻读到新位移
    }

    fun isActive(): Boolean = kicks.isNotEmpty()

    fun tick(t: Long) {
        for (k in kicks) if (k.startNs < 0) k.startNs = t
        val limitNs = (LineMotion.SETTLE_MS + LineMotion.MAX_STEPS * LineMotion.STAGGER_MS + 50L) * 1_000_000L
        kicks.removeAll { t - it.startNs > limitNs }
        nowNs = t
    }

    fun clear() {
        kicks.clear()
        nowNs += 1
    }

    fun offsetFor(row: Int): Float {
        val now = nowNs
        var sum = 0f
        for (k in kicks) {
            val elapsedMs = if (k.startNs < 0) 0L else (now - k.startNs) / 1_000_000L
            sum += k.delta * LineMotion.remaining(elapsedMs, row, k.target)
        }
        return sum
    }
}

// ============================================================================
// 等待球行 —— 和歌词同字号、同行高、左对齐的「· · ·」
// ============================================================================

/**
 * 只有当前空档那一行会读播放位置；其他空档行高度为 0。
 * 行高、透明度、亮度、呼吸全部是播放位置的函数（[WaitingDots]），暂停即停、拖动即跳。
 */
@Composable
private fun WaitingDotsRow(
    gap: LyricGap,
    active: Boolean,
    positionMs: State<Long>,
    modifier: Modifier = Modifier
) {
    if (!active) {
        Box(modifier.fillMaxWidth().height(0.dp))
        return
    }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val family = LyricFont.currentFamily()
    val dot = remember(family, density) {
        measurer.measure(AnnotatedString("·"), lyricTextStyle(family, DOT_FONT_SCALE))
    }
    // 整行高度 = 一行单行歌词的行盒（行高 + 上下句间距），开唱前随 presence 收起
    val rowHeightPx = with(density) { wrappedLineHeight(1f).toPx() + LyricLineSpacing.toPx() * 2f }
    val fontPx = with(density) { (LyricFontSize * DOT_FONT_SCALE).toPx() }

    Canvas(
        modifier
            .fillMaxWidth()
            .layout { measurable, constraints ->
                val p = WaitingDots.presence(positionMs.value, gap.startMs, gap.endMs)
                val h = (rowHeightPx * p).roundToInt().coerceAtLeast(0)
                val placeable = measurable.measure(constraints.copy(minHeight = h, maxHeight = h))
                layout(placeable.width, h) { placeable.place(0, 0) }
            }
    ) {
        val pos = positionMs.value
        val presence = WaitingDots.presence(pos, gap.startMs, gap.endMs)
        if (presence <= 0f) return@Canvas
        val s = WaitingDots.breath(pos, gap.startMs) * (0.6f + 0.4f * presence)
        // 「·」的墨迹大约在基线上方 0.30em：把墨迹中心对到行中线
        val inkY = dot.firstBaseline - fontPx * 0.30f
        val top = size.height / 2f - inkY
        val halfBox = dot.size.width / 2f
        val basePx = LyricFontSize.toPx()
        val step = basePx * DOT_STEP_EM
        val firstInkX = fontPx * 0.14f   // 第一颗墨迹贴左边，和歌词首字对齐
        for (i in 0..2) {
            val cx = firstInkX + i * step
            val a = WaitingDots.alpha(i, pos, gap.startMs, gap.endMs) * presence
            withTransform({ scale(s, s, pivot = Offset(cx, top + inkY)) }) {
                drawText(
                    textLayoutResult = dot,
                    color = Color.White.copy(alpha = a.coerceIn(0f, 1f)),
                    topLeft = Offset(cx - halfBox, top)
                )
            }
        }
    }
}

// ============================================================================
// KaraokeLine —— 字级逐字揭示（2.0.0 重写）
// ============================================================================

/**
 * 逐字卡拉 OK 行。
 *
 * **渲染契约**（与 Rust `yuno-lyrics-timeline::GlyphPaint` 一致）：
 *
 * | 字的状态 | reveal | scale | 画法 |
 * |---|---|---|---|
 * | 还没唱到 | 0 | 1.0 | 整字灰 |
 * | **正在唱** | 0→1 字内线性 | 1.0→1.08 | **从左到右切裁剪**，左半白右半灰 |
 * | 已唱完 | 1 | 1.08 | 整字白，锁定不回弹 |
 *
 * 关键差异（对 1.0.75）：
 *  * **一字一时间域**：`expandChars` 把词内均分成字级 → 不会「AB 一起亮」
 *  * **渐变不跳白**：正在唱的字按 reveal 切左到右的裁剪宽度
 *  * **裁剪不反转**：跨折行的字（`WordCell.wraps`）不裁剪整字画
 *  * **不重复绘制**：正在唱的字只画一次（1.0.75 画了两遍）
 */
@Composable
private fun KaraokeLine(
    line: LyricLine,
    timeline: LyricsTimeline,
    wasLineCurrent: Boolean,
    /** 本句是当前句（或即将开唱）：唱到的部分恒为全亮 */
    isLit: Boolean,
    focus: Float,
    lineZoom: Float,
    positionMs: State<Long>,
    modifier: Modifier = Modifier
) {
    // 3.3.3-r：不再在 !wasLineCurrent 时退回 StaticLyricLine。
    // prewarm 会把下一句提前切成逐字行；静态行 BasicText 与这里的 Canvas 行高有像素差，
    // 一切换第二行就会闪一下。现在两种状态共用同一个 textLayout 和行高。
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val text = line.plainText

    // 字级展开（缓存键带 timeline：同词同时间的行在不同曲目里身份不同）
    val chars = remember(line, timeline) { expandChars(line) }
    // 每个字在整行字符串里的首字符下标
    val prefix = remember(chars) {
        var acc = 0
        chars.map { c -> acc.also { acc += c.text.length } }.toIntArray()
    }

    BoxWithConstraints(modifier) {
        val maxWidthPx = with(density) { maxWidth.toPx() }.toInt()
        val layoutWidthPx = (maxWidthPx * LINE_WIDTH_FRACTION).roundToInt()
        val styleForChars = lyricTextStyle(LyricFont.currentFamily())

        // ⚠️ 攻击性检查（Beta14）：布局缓存必须把**字体**也算进 key，
        //    否则用户在设置里换歌词字体后 remember 命中旧缓存 → 不重排。
        val fontFamily = LyricFont.currentFamily()
        val textLayout = remember(text, layoutWidthPx, fontFamily) {
            textMeasurer.measure(
                text = AnnotatedString(text),
                style = styleForChars,
                constraints = Constraints(maxWidth = layoutWidthPx)
            )
        }
        val canvasHeight = with(density) { textLayout.size.height.toDp() }

        // 每字单独 TextLayout（只含该字）—— 画的时候只画那一个字，不叠整行
        val charLayouts = remember(text, layoutWidthPx, fontFamily, wasLineCurrent) {
            // 远处未唱行只量整行；prewarm 时才提前量字格，避免每行都多量几十次。
            if (!wasLineCurrent) emptyList() else chars.map { c ->
                textMeasurer.measure(
                    text = AnnotatedString(c.text),
                    style = styleForChars,
                    constraints = Constraints(maxWidth = 4096)
                )
            }
        }
        // 字格子（从整行布局读坐标，折行位置对齐）
        val cells = remember(textLayout, chars, prefix, wasLineCurrent) {
            if (!wasLineCurrent) emptyList() else buildCharCells(textLayout, chars, prefix)
        }

        Canvas(
            Modifier
                .fillMaxWidth()
                .height(canvasHeight)
            // 3.0.3-r：不再给整行套透明度（它把唱到的白字也乘暗了 →「求」字先灰、半秒后突然变白）。
            // 亮层与暗底分开算：唱到的部分 = litAlpha（当前句恒 1），未唱 = dimAlpha（三档过渡）。
        ) {
            if (text.isEmpty()) return@Canvas
            if (!wasLineCurrent) {
                // 与 StaticLyricLine 同一套排版和亮度（INACTIVE_ALPHA=0.18），
                // 但用同一个 textLayout 画，prewarm 切换时行高与亮度都连续。
                drawText(
                    textLayoutResult = textLayout,
                    color = Color.White.copy(
                        alpha = (INACTIVE_ALPHA + (1f - INACTIVE_ALPHA) * focus).coerceIn(0f, 1f)
                    ),
                    topLeft = Offset.Zero
                )
                return@Canvas
            }
            val pos = positionMs.value
            val lit = SpreadLight.litAlpha(isLit, focus)
            val risePx = CHAR_RISE_EM * LyricFontSize.toPx()
            val dimNow = Color.White.copy(alpha = SpreadLight.dimAlpha(focus))

            for (i in chars.indices) {
                val cell = cells[i]
                val c = chars[i]
                val layout = charLayouts[i]
                val p = c.progressAt(pos)

                // 3.0.7-r 逐字浮起：唱到的字随自己的进度上移 CHAR_RISE_EM 个字号（只位移不放大）；
                //   整句乘 lineZoom：本句还在播 = 1，成过去时 → 0 随滚动落回。
                val rise = risePx * SpreadLight.growAt(pos, c.startMs, c.endMs) * lineZoom
                // 底字和亮字都画在同一个 at 上。3.5.5 曾把底字改成整行一次性绘制，
                // 唱到的字上浮后底字留在原地 → 白字下面多出一层灰影（重影）。
                // 这里恢复逐字底字，但用 cell.baseline 把单字布局的基线钉回整行，
                // 折行句的第二行仍不会因为单字行高不同而上移。
                val at = Offset(
                    cell.left,
                    cell.baseline - layout.firstBaseline - rise
                )

                // 字放大（3.0.2-r）：与亮度解耦，按 SpreadLight.growAt 平滑长大。
                //   短字也至少用 GROW_MIN_MS，唱完继续长完再锁定（「花开不谢」）；
                //   整句乘 [lineZoom]：本句还在播 = 1，成过去时 → 0 随滚动缩回。
                // 放大改成上浮（逐字大小不一致的根源），这里固定 1
                val scale = 1f

                // 光晕层改走 WebView（方法 B）；底字已经整行画过，这里只叠揭示层。
                drawChar(
                    this, layout, at, cell,
                    dimNow,
                    scale, p, scalePivotY = cell.bottom,
                    litAlpha = lit,
                    drawBase = true
                )
            }
        }
    }
}

/**
 * 画一个字：**底子 + 揭示层** 两层。
 *
 * 真机规格（2.0.0 Beta2 修正）：
 *   「应该有一个底子，播放这一句的时候填充渐亮同时拉伸，
 *     而不是播放到这一句直接消失掉，表演一个现场绘画」
 *
 * 所以：
 *  * **底子永远整字画**，不裁剪 —— 唱到之前看得见（暗），唱到时不会"消失再出现"
 *  * **揭示层**是白色，按 reveal 从左到右切裁剪宽度，叠在底子上扫过去
 *  * 两层共用同一个缩放变换（同时拉伸），所以看起来是"底子被填亮"而不是"重画"
 *
 * Beta1 的 bug：只画揭示层、不画底子，且 reveal=0 时裁剪宽度为 0
 * → 唱到之前整句隐形、唱到时才现场绘画。这就是你说的那个症状。
 */
fun drawChar(
    scope: androidx.compose.ui.graphics.drawscope.DrawScope,
    layout: TextLayoutResult,
    at: Offset,
    cell: WordCell,
    baseColor: Color,
    scale: Float,
    reveal: Float,
    scalePivotY: Float,
    /** 唱到部分的不透明度（竖屏：当前句恒 1，成过去时随行暗回去） */
    litAlpha: Float = 1f,
    /** false 表示整行底字已经画过，这里只叠加揭示层。 */
    drawBase: Boolean = true
) = with(scope) {
    val lit = Color.White.copy(alpha = litAlpha.coerceIn(0f, 1f))
    // 跨折行的字裁剪矩形无法定义（right < left）→ 一律不裁剪整字画
    val canClip = cell.safeWidth > 0f

    val body: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit = {
        // ① 底子：整字、不裁剪；调用方已经整行画过时跳过
        if (drawBase) {
            drawText(textLayoutResult = layout, color = baseColor, topLeft = at)
        }

        // ② 揭示层：白色从左到右扫（只有正在唱的字才需要）
        //
        //    真机 Beta10：**跨折行的字**（一句分两行时第一行末尾那个）
        //    裁剪矩形无法定义（canClip=false），旧法两个分支都不进 →
        //    暗底一直挂着，直到 reveal≥1 突然整字变白 = "闪现一下整个字都亮起来"。
        //    这里改成：不能裁剪时**用 alpha 渐变代替裁剪**，同样是从暗到亮连续过渡。
        if (reveal > 0f && reveal < 1f) {
            if (canClip && cell.safeWidth > 0f) {
                // ── 蔓延的光（任务 3）──────────────────────────────────
                // 不再用多层矩形裁剪切出硬边。亮层是一段横向渐变：
                // 头部左侧全亮，过渡带宽度 = 字宽 × SpreadLight.FEATHER，
                // 越过头部渐暗到透明。所以「谅」会呈现左亮右暗，而不是半截截断。
                // 坐标是字自己的局部坐标（drawText 已按 at 平移），越界交给 Clamp。
                val (startX, endX) = SpreadLight.gradientSpan(reveal, cell.safeWidth)
                // 3.0.5-r 真机「和」字整块中灰的根因：brush 版 drawText 的 alpha 默认 NaN =「沿用画笔上一次的透明度」，
                // 而同一个 layout 的画笔刚被暗底设成 0.40 → 亮层也只有 0.40，叠出来 ≈0.64 的整块灰。必须显式给 1。
                drawText(
                    textLayoutResult = layout,
                    topLeft = at,
                    alpha = 1f,
                    brush = Brush.horizontalGradient(
                        0f to lit,
                        1f to Color.White.copy(alpha = 0f),
                        startX = startX,
                        endX = endX,
                        tileMode = androidx.compose.ui.graphics.TileMode.Clamp
                    )
                )
            } else {
                // 跨折行（裁剪矩形无法定义）：整字画，按 reveal 从透明渐到实白
                drawText(
                    textLayoutResult = layout,
                    color = Color.White.copy(alpha = reveal * litAlpha),
                    topLeft = at
                )
            }
        } else if (reveal >= 1f) {
            // 全亮：整字白（底子已是白，这里补一层保证盖满）
            drawText(textLayoutResult = layout, color = lit, topLeft = at)
        }
    }

    if (scale != 1f) {
        withTransform({
            translate(cell.left, scalePivotY)
            scale(scale, scale, pivot = Offset.Zero)
            translate(-cell.left, -scalePivotY)
        }) { body() }
    } else {
        body()
    }
}

/**
 * 每个字的格子（与整行 textLayout 同宽约束，折行坐标一致）。
 *
 * **两个真机 bug 的共同根因**：
 *  1. 「唱到以后字消失」——字跨折行时 `right < left`，裁剪矩形反转画出空的。
 *  2. 「最后一个字叠到第一个字上」——字正好在折行处结束时，
 *     `end` 落在**下一行开头**（x=0），旧代码 `min(l, r)` 把 left 拉成 0，
 *     于是这个字被画到 x=0，正好压在该行第一个字上。
 *
 * 修法：**left 永远是字自己的起始 x，绝不参与 min**；
 * 只有起止落在同一行时才计算 right（供裁剪用），否则标 `wraps` 整字不裁剪。
 */
fun buildCharCells(
    textLayout: TextLayoutResult,
    chars: List<LyricChar>,
    prefix: IntArray
): List<WordCell> {
    val text = textLayout.layoutInput.text
    return chars.indices.map { i ->
        val start = prefix[i].coerceIn(0, (text.length - 1).coerceAtLeast(0))
        val end = (start + chars[i].text.length).coerceIn(start + 1, text.length.coerceAtLeast(start + 1))
        val lineStart = textLayout.getLineForOffset(start)
        val lineEnd = textLayout.getLineForOffset((end - 1).coerceAtLeast(start))
        // 字的起始 x —— 这是唯一可信的横坐标，绝不动它
        val l = textLayout.getHorizontalPosition(start, usePrimaryDirection = true)
        val endX = textLayout.getHorizontalPosition(end, usePrimaryDirection = true)
        val lineRight = textLayout.getLineRight(lineStart)
        // 结束落在下一行起点（endX=0）不算跨行：该行最后一个字仍要推光，
        // 右边界用本行行尾，而不是 0。只有确有内容进入下一行才标 wraps。
        val wraps = lineStart != lineEnd && endX > 0f
        val right = if (wraps || endX <= l) lineRight else maxOf(l, endX)

        WordCell(
            top = textLayout.getLineTop(lineStart).toFloat(),
            bottom = textLayout.getLineBottom(lineEnd).toFloat(),
            left = l,
            right = right,
            wraps = wraps,
            baseline = textLayout.getLineBaseline(lineStart).toFloat()
        )
    }
}

// ============================================================================
// SyncedLine —— 行级歌词（普通 LRC / 无逐字降级）
// ============================================================================

@Composable
private fun SyncedLine(
    line: LyricLine,
    timeline: LyricsTimeline,
    lineIndex: Int,
    wasLineCurrent: Boolean,
    focus: Float,
    lineZoom: Float,
    positionMs: State<Long>,
    modifier: Modifier = Modifier
) {
    if (!wasLineCurrent) {
        StaticLyricLine(text = line.plainText, modifier = modifier, focus = focus)
        return
    }

    BasicText(
        text = line.plainText,
        modifier = modifier
            .fillMaxWidth(LINE_WIDTH_FRACTION)
            .graphicsLayer {
                val progress = timeline.lineProgress(lineIndex, positionMs.value)
                val baseAlpha = 0.38f + 0.62f * progress
                this.alpha = (0.6f + 0.4f * focus) * (0.6f + 0.4f * baseAlpha)
                // 3.0.7-r：不再整行缩放；跟逐字行一样整句随进度轻轻浮起，成过去时落回
                val t = progress.coerceIn(0f, 1f)
                translationY = -CHAR_RISE_EM * LyricFontSize.toPx() * (t * t * (3f - 2f * t)) * lineZoom
            },
        style = lyricTextStyle(LyricFont.currentFamily())
    )
}

// ============================================================================
// 静态歌词行（非当前行 —— 什么状态都不读）
// ============================================================================

@Composable
fun StaticLyricLine(
    text: String,
    modifier: Modifier = Modifier,
    alpha: Float = INACTIVE_ALPHA,
    fontScale: Float = 1f,
    fontStyle: FontStyle = FontStyle.Normal,
    focus: Float = 0f
) {
    // 3.0.7-r：和逐字行同一套排版（BasicText 不合并 LocalTextStyle，量出来和 TextMeasurer 一致）
    BasicText(
        text = text,
        modifier = modifier
            .fillMaxWidth(LINE_WIDTH_FRACTION)
            .graphicsLayer { this.alpha = alpha + (1f - alpha) * focus },
        style = lyricTextStyle(LyricFont.currentFamily(), fontScale, fontStyle)
    )
}

