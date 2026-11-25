package com.xiaoliu.yuno.core.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs

/**
 * 整页跟封面变色（Cirro / Apple Music 的做法）。
 *
 * 原则：**只借封面的色相和饱和度，不借它的明度**。明度一律拉到设计好的档位，
 * 所以深色封面不会变脏、浅色封面不会发白，品牌红 [YunoAccent] 也不参与这套，
 * 强调色的整体性不受影响。
 *
 * 所有页面通过 [LocalArtworkTheme] 取色，不再各自 `darken()` 硬算。
 */
@Immutable
data class ArtworkTheme(
    /** 页面底：最深的一档 */
    val background: Color,
    /** 页面底向上过渡用的浅一档（顶部氛围） */
    val backgroundTop: Color,
    /** 列表行 / 卡片底 */
    val surface: Color,
    /** 行上再亮一档（按下态、当前播放行） */
    val surfaceHigh: Color,
    /** 主题浅色文字（艺人、副标题） */
    val onSurfaceVariant: Color,
    /** 主题色相的低饱和描边 */
    val outline: Color,
) {
    companion object {
        /** 没有封面时 = 现在的冷调深色底 */
        val Neutral = ArtworkTheme(
            background = YunoInk,
            backgroundTop = Color(0xFF12121A),
            surface = Color(0xFF181820),
            surfaceHigh = Color(0xFF23232D),
            onSurfaceVariant = YunoTextSecondary,
            outline = Color(0x1FFFFFFF)
        )

        /** 目标明度档（感知亮度，0..1）。深色底不纯黑，卡片略亮，字足够亮。 */
        private const val L_BACKGROUND = 0.085f
        private const val L_BACKGROUND_TOP = 0.145f
        private const val L_SURFACE = 0.175f
        private const val L_SURFACE_HIGH = 0.245f
        private const val L_TEXT = 0.78f
        private const val L_OUTLINE = 0.32f

        /** 饱和度上限：封面本身很灰时别硬拉颜色，否则会出脏紫/脏青。 */
        private const val MAX_SATURATION = 0.72f

        fun from(seed: Color): ArtworkTheme {
            val hsv = FloatArray(3)
            android.graphics.Color.colorToHSV(seed.toArgb(), hsv)
            val hue = hsv[0]
            // 3.0.3-r：下限 0.18 → 0.10，本来很灰的封面不再被硬拉出颜色
            val saturation = (hsv[1] * 0.85f).coerceIn(0.10f, MAX_SATURATION)
            fun tone(luminance: Float, satScale: Float = 1f) =
                Color(android.graphics.Color.HSVToColor(
                    floatArrayOf(hue, (saturation * satScale).coerceIn(0f, 1f), 1f)
                )).withLuminance(luminance)
            return ArtworkTheme(
                // 深色档饱和度打折：高饱和暖色压到 0.085 明度就是泥红棕（真机魔杰座 #704440）
                background = tone(L_BACKGROUND, 0.50f),
                backgroundTop = tone(L_BACKGROUND_TOP, 0.55f),
                surface = tone(L_SURFACE, 0.55f),
                surfaceHigh = tone(L_SURFACE_HIGH, 0.55f),
                onSurfaceVariant = tone(L_TEXT, 0.35f),
                outline = tone(L_OUTLINE, 1f).copy(alpha = 0.22f)
            )
        }

        /** 在两套主题之间插值（一镜到底转场用）。 */
        fun lerp(from: ArtworkTheme, to: ArtworkTheme, fraction: Float): ArtworkTheme {
            val t = fraction.coerceIn(0f, 1f)
            return ArtworkTheme(
                background = lerp(from.background, to.background, t),
                backgroundTop = lerp(from.backgroundTop, to.backgroundTop, t),
                surface = lerp(from.surface, to.surface, t),
                surfaceHigh = lerp(from.surfaceHigh, to.surfaceHigh, t),
                onSurfaceVariant = lerp(from.onSurfaceVariant, to.onSurfaceVariant, t),
                outline = lerp(from.outline, to.outline, t)
            )
        }
    }
}

/**
 * 把 HSV 里的 V 调到指定明度，同时保住色相和饱和度。
 *
 * 直接用 luminance 反推会受色相影响（蓝比黄天然暗），
 * 这里做两次迭代逼近，误差控制在 0.01 以内。
 */
private fun Color.withLuminance(target: Float): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(toArgb(), hsv)
    var low = 0f
    var high = 1f
    var value = target.coerceIn(0.02f, 1f)
    repeat(12) {
        hsv[2] = value
        val l = Color(android.graphics.Color.HSVToColor(hsv)).luminance()
        if (abs(l - target) < 0.004f) return Color(android.graphics.Color.HSVToColor(hsv))
        if (l < target) low = value else high = value
        value = (low + high) / 2f
    }
    hsv[2] = value
    return Color(android.graphics.Color.HSVToColor(hsv))
}

val LocalArtworkTheme = staticCompositionLocalOf { ArtworkTheme.Neutral }

/** 页面级：给定封面色放出一整套主题。 */
@Composable
fun ProvideArtworkTheme(seed: Color, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalArtworkTheme provides ArtworkTheme.from(seed), content = content)
}