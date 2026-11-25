package com.xiaoliu.yuno.core.ui.transition

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage

/**
 * 详情页顶部那张「放大 + 重模糊」的底图（3.0.8-r）。
 *
 * 唯一的改动：**模糊按需挂**。旧版一进页面就画一张全屏 40dp 高斯模糊，
 * 正好是容器变换起飞的那一帧 → 真机"刚点下去卡一下"。
 * 现在等封面铺开到一半（[LocalDetailBackdrop]），模糊才挂上；
 * 起飞前半程下面压着主题渐变，看不太出来，但那两帧省下了一次全屏模糊。
 */
@Composable
fun HeroBackdropImage(url: String?, modifier: Modifier = Modifier) {
    val backdrop = LocalDetailBackdrop.current
    val heavy by remember(backdrop) { derivedStateOf { backdrop() >= 0.15f } }
    AsyncImage(
        model = url,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                scaleX = 1.3f
                scaleY = 1.3f
            }
            .then(if (heavy) Modifier.blur(40.dp) else Modifier)
    )
}