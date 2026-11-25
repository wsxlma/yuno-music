package com.xiaoliu.yuno.feature.home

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
    val palette = rememberArtworkPalette(mix.artworkUrl)
    val theme = com.xiaoliu.yuno.core.ui.theme.ArtworkTheme.from(palette.dominant)

    com.xiaoliu.yuno.core.ui.theme.ProvideArtworkTheme(palette.dominant) {
    Box(
        modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(0f to theme.backgroundTop, 0.4f to theme.background, 1f to theme.background))
    ) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 160.dp)
        ) {
            item(key = "hero") {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(430.dp)
                ) {
                    AsyncImage(
                        model = mix.artworkUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(MIX_HERO_HEIGHT)
                            .onGloballyPositioned {
                                onHeroBounds(
                                    androidx.compose.ui.geometry.Rect(
                                        it.positionInRoot(),
                                        androidx.compose.ui.geometry.Size(it.size.width.toFloat(), it.size.height.toFloat())
                                    )
                                )
                            }
                            .graphicsLayer { alpha = heroAlpha() }
                    )
                    AsyncImage(
                        model = mix.artworkUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp)
                            .align(Alignment.BottomCenter)
                            .blur(28.dp)
                    )
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.Transparent,
                                    0.62f to theme.background.copy(alpha = 0.1f),
                                    0.84f to theme.background.copy(alpha = 0.82f),
                                    1f to theme.background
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
                        CircleButton(onBack) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = Color.White)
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

private fun Color.lighten(amount: Float) = Color(
    (red + (1f - red) * amount).coerceIn(0f, 1f),
    (green + (1f - green) * amount).coerceIn(0f, 1f),
    (blue + (1f - blue) * amount).coerceIn(0f, 1f),
    alpha
)