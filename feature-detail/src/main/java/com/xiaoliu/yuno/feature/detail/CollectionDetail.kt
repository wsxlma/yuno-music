package com.xiaoliu.yuno.feature.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import coil3.compose.AsyncImage
import coil3.compose.rememberAsyncImagePainter
import com.xiaoliu.yuno.core.model.Track
import com.xiaoliu.yuno.core.ui.transition.LocalDetailReveal
import com.xiaoliu.yuno.core.ui.transition.detailReveal
import com.xiaoliu.yuno.core.ui.transition.reportCoverHeight

// ============================================================================
// 集合详情共享件（专辑/歌单同一设计语言）
// 3.7.4-r：从 AlbumDetailScreen 抽出，歌单详情整体换用同一套视觉：
//   满宽封面头图（DstIn 渐隐）+ 居中标题块 + 三键操作行 + 主题色歌曲行。
// ============================================================================

@Composable
internal fun CollectionHero(
    artworkUrl: String,
    theme: Color,
    onBack: () -> Unit,
    onCoverBounds: ((Rect) -> Unit)? = null,
    coverAlpha: () -> Float = { 1f }
) {
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val detailMask = LocalDetailReveal.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val coverSize = maxWidth
        // 封面按图片真实长宽比铺开（最宽 1:1、最高 0.74:1，避免长图吃掉整屏）
        val probe = rememberAsyncImagePainter(artworkUrl)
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
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(coverHeight)
                    .reportCoverHeight()
                    .onGloballyPositioned {
                        onCoverBounds?.invoke(Rect(it.positionInRoot(), it.size.toSize()))
                    }
                    .graphicsLayer {
                        compositingStrategy = CompositingStrategy.Offscreen
                        alpha = coverAlpha()
                    }
                    .drawWithContent {
                        drawContent()
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to Color.Black,
                                0.70f to Color.Black,
                                1f to Color.Black.copy(alpha = 1f - detailMask().coerceIn(0f, 1f))
                            ),
                            blendMode = BlendMode.DstIn
                        )
                    }
            ) {
                AsyncImage(
                    model = artworkUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            // 沉浸式：状态栏图标浮在封面上；顶部压一层淡黑渐变，浅色封面也看得清图标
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
                GlassCircle(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = Color.White)
                }
                Spacer(Modifier.size(48.dp))
            }
        }
    }
}

@Composable
internal fun CollectionHead(title: String, artist: String, meta: String) {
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

/**
 * 三键操作行：随机 / 白色播放胶囊 / 尾部按钮（专辑=收藏，歌单=下载）。
 */
@Composable
internal fun CollectionActions(
    onShuffle: () -> Unit,
    onPlay: () -> Unit,
    trailingIcon: ImageVector,
    trailingDescription: String,
    onTrailing: () -> Unit,
    trailingActive: Boolean = false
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
                .background(if (trailingActive) Color.White.copy(alpha = 0.26f) else Color.White.copy(alpha = 0.10f))
                .clickable(onClick = onTrailing),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                trailingIcon,
                trailingDescription,
                tint = if (trailingActive) Color(0xFFFFD76A) else Color.White,
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

@Composable
internal fun CollectionTrackRow(
    track: Track,
    index: Int,
    theme: Color,
    onClick: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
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
        Box {
            Text(
                text = "⋮",
                color = Color.White.copy(alpha = 0.6f),
                fontSize = 20.sp,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable { menuOpen = true }
                    .padding(horizontal = 10.dp, vertical = 2.dp)
            )
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("插播") },
                    onClick = {
                        menuOpen = false
                        onPlayNext()
                    }
                )
                DropdownMenuItem(
                    text = { Text("加入队列") },
                    onClick = {
                        menuOpen = false
                        onAddToQueue()
                    }
                )
            }
        }
    }
}

@Composable
internal fun GlassCircle(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.24f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { content() }
}

internal fun Color.lighten(amount: Float): Color =
    Color(
        (red + (1f - red) * amount).coerceIn(0f, 1f),
        (green + (1f - green) * amount).coerceIn(0f, 1f),
        (blue + (1f - blue) * amount).coerceIn(0f, 1f),
        alpha
    )