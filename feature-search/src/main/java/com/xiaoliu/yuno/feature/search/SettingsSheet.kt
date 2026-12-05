package com.xiaoliu.yuno.feature.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xiaoliu.yuno.core.network.CachePref
import com.xiaoliu.yuno.core.network.DolbyCapability
import com.xiaoliu.yuno.core.network.FxPref
import com.xiaoliu.yuno.core.network.LyricsSourcePref
import com.xiaoliu.yuno.core.network.Quality
import com.xiaoliu.yuno.core.ui.component.BackgroundStyle
import com.xiaoliu.yuno.core.ui.component.LyricFont
import com.xiaoliu.yuno.data.cache.SongCache
import kotlinx.coroutines.launch

/**
 * 设置面板（2.0.0 Beta3 重排版 —— **模块化卡片 + 大圆角 + 清新简约**）。
 *
 * 视觉规格（真机反馈）：「模块排版，大圆角、圆润大矩形，清新简约」
 *   · 每个设置组 = 一张**独立卡片**，圆角 24dp，卡之间留 12dp 呼吸
 *   · 卡内：小图标 + 标题在上，选项在下，留白宽松
 *   · 选项用 **FilterChip**（自带选中态/涟漪/触达高度）
 *   · 危险操作单独一张卡，用 error 色，且走**二次确认**
 *   · 颜色全走 `MaterialTheme.colorScheme`，不硬编码
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    sheetState: SheetState,
    versionName: String,
    quality: Quality,
    onSelectQuality: (Quality) -> Unit,
    dolbyAtmos: Boolean,
    onToggleDolbyAtmos: (Boolean) -> Unit,
    dioramaIntensity: FxPref.DioramaIntensity,
    onSelectDioramaIntensity: (FxPref.DioramaIntensity) -> Unit,
    backgroundStyle: BackgroundStyle,
    onSelectBackgroundStyle: (BackgroundStyle) -> Unit,
    lyricsSourceMode: LyricsSourcePref.Mode,
    onSelectLyricsSource: (LyricsSourcePref.Mode) -> Unit,
    lyricFontPreset: LyricFont.Preset,
    onSelectLyricFont: (LyricFont.Preset) -> Unit,
    onExportLogs: () -> Unit,
    onLogout: () -> Unit,
    onDismiss: () -> Unit
) {
    var confirmLogout by remember { mutableStateOf(false) }

    // ── 缓存歌曲（3.7.4-r）──
    val cacheEntries by SongCache.entries.collectAsStateWithLifecycle()
    val cacheProgress by SongCache.progress.collectAsStateWithLifecycle()
    var cacheQuality by remember { mutableStateOf(CachePref.quality) }
    var reuseOfficial by remember { mutableStateOf(CachePref.reuseOfficialCache) }
    var showCacheManager by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val cacheBytes = cacheEntries.sumOf { it.bytes }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // ── 标题 ──
            Column(Modifier.padding(start = 8.dp, top = 4.dp, bottom = 8.dp)) {
                Text(
                    text = "设置",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Yuno v$versionName",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // ── 播放音质（2.0.0 Beta6：改用苹果官方口径）──
            SettingCard(icon = Icons.Outlined.MusicNote, title = "音频质量") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChipRow {
                        SettingChip(
                            "无损 · 48kHz · 24位",
                            selected = quality == Quality.LOSSLESS
                        ) { onSelectQuality(Quality.LOSSLESS) }
                    }
                    ChipRow {
                        SettingChip(
                            "高解析度无损 · 192kHz · 24位",
                            selected = quality == Quality.HI_RES_LOSSLESS
                        ) { onSelectQuality(Quality.HI_RES_LOSSLESS) }
                    }
                    // 如实说明能力边界：Apple 播放接口当前只发 AAC 系资产，
                    // 选了无损/高解析但接口无对应资源时会自动落回 AAC 256。
                    Text(
                        text = "Apple 播放接口当前最高提供 AAC 256kbps；接口无无损资产时自动回落，杜比需设备解码支持且开关开启。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // Dolby Atmos 独立开关（与音质档位互不干扰）
                    Spacer(Modifier.height(4.dp))
                    val deviceAtmos = remember { DolbyCapability.deviceDecodesAtmos() }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "杜比全景声",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                // 探测结果直接写进说明，开着开关的人一眼知道走没走 Atmos
                                text = if (deviceAtmos) "空间音频流；不支持时回退到上方音质档位"
                                else "此设备无 E-AC3/AC-4 解码器，开启后仍走上方音质档位",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = dolbyAtmos,
                            onCheckedChange = onToggleDolbyAtmos
                        )
                    }
                }
            }

            // ── 镜台音频反应 ──
            SettingCard(icon = Icons.Outlined.MusicNote, title = "镜台音频反应") {
                Text(
                    text = "只影响全屏特效中的镜台；标准档沿用 Folia 默认值，安静档会降低人声频段的影响。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                ChipRow {
                    FxPref.DioramaIntensity.entries.forEach { intensity ->
                        SettingChip(
                            intensity.label,
                            selected = dioramaIntensity == intensity,
                            onClick = { onSelectDioramaIntensity(intensity) }
                        )
                    }
                }
            }

            // ── 背景风格 ──
            SettingCard(icon = Icons.Outlined.Palette, title = "背景风格") {
                Text(
                    text = "歌词页背景：泼洒（封面取色水墨泼墨）/ 流动（三团色渐变路线）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                ChipRow {
                    BackgroundStyle.entries.forEach { style ->
                        SettingChip(
                            style.label,
                            selected = backgroundStyle == style,
                            onClick = { onSelectBackgroundStyle(style) }
                        )
                    }
                }
            }

            // ── 缓存歌曲（3.7.4-r）──
            SettingCard(icon = Icons.Outlined.Download, title = "缓存歌曲") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "已缓存的歌曲优先播放本地文件，不再重复从 Apple 拉取音频（解密授权仍需联网）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // 管理已缓存歌曲（二级菜单），后面标注占用空间
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .clickable { showCacheManager = true }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "管理已缓存歌曲",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${cacheEntries.size} 首 · ${formatBytes(cacheBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = "查看",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    cacheProgress?.let { p ->
                        Text(
                            text = when {
                                p.phase == 4 -> "正在解密转存 ${p.done}/${p.total}：${p.title}"
                                p.done < p.total -> "正在缓存 ${p.done}/${p.total}：${p.title}"
                                else -> "缓存完成" + if (p.failed > 0) "，失败 ${p.failed} 首" else ""
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    // 缓存音质
                    Text(
                        text = "缓存音质",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    ChipRow {
                        CachePref.CacheQuality.entries.forEach { q ->
                            SettingChip(
                                q.label,
                                selected = cacheQuality == q,
                                onClick = {
                                    cacheQuality = q
                                    CachePref.setQuality(q)
                                }
                            )
                        }
                    }
                    Text(
                        text = "接口无对应资产时自动落回 AAC 256；已缓存的歌曲不会因改档重新下载。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // 实验选项
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "实验：复用官方 Apple Music 缓存（暂未实现）",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "计划是识别官方应用已缓存的文件直接解密播放，避免同一首歌存两份。开关目前只保存偏好，没有任何实际效果：Android 11+ 跨应用目录受限，且官方缓存加密、密钥在官方应用私有库。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = reuseOfficial,
                            onCheckedChange = {
                                reuseOfficial = it
                                CachePref.setReuseOfficialCache(it)
                            }
                        )
                    }
                }
            }

            // ── 歌词源 ──
            SettingCard(icon = Icons.Outlined.Subtitles, title = "歌词源") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChipRow {
                        SettingChip("自动", selected = lyricsSourceMode == LyricsSourcePref.Mode.AUTO) {
                            onSelectLyricsSource(LyricsSourcePref.Mode.AUTO)
                        }
                        SettingChip("仅 Apple", selected = lyricsSourceMode == LyricsSourcePref.Mode.APPLE_ONLY) {
                            onSelectLyricsSource(LyricsSourcePref.Mode.APPLE_ONLY)
                        }
                    }
                    ChipRow {
                        SettingChip("仅 LRCLIB", selected = lyricsSourceMode == LyricsSourcePref.Mode.LRCLIB_ONLY) {
                            onSelectLyricsSource(LyricsSourcePref.Mode.LRCLIB_ONLY)
                        }
                        SettingChip("仅网易云", selected = lyricsSourceMode == LyricsSourcePref.Mode.NETEASE_ONLY) {
                            onSelectLyricsSource(LyricsSourcePref.Mode.NETEASE_ONLY)
                        }
                    }
                }
            }

            // ── 歌词字体 ──
            SettingCard(icon = Icons.Outlined.TextFields, title = "歌词字体") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChipRow {
                        SettingChip("系统默认", selected = lyricFontPreset == LyricFont.Preset.SYSTEM) {
                            onSelectLyricFont(LyricFont.Preset.SYSTEM)
                        }
                        SettingChip("内置字体", selected = lyricFontPreset != LyricFont.Preset.SYSTEM) {
                            onSelectLyricFont(LyricFont.Preset.SF_PRO)
                        }
                    }
                    if (lyricFontPreset != LyricFont.Preset.SYSTEM) {
                        ChipRow {
                            SettingChip("SF Pro", selected = lyricFontPreset == LyricFont.Preset.SF_PRO) {
                                onSelectLyricFont(LyricFont.Preset.SF_PRO)
                            }
                            SettingChip("PingFang SC", selected = lyricFontPreset == LyricFont.Preset.PING_FANG) {
                                onSelectLyricFont(LyricFont.Preset.PING_FANG)
                            }
                        }
                    }
                }
            }

            // ── 动作卡 ──
            ActionCard(
                icon = Icons.Outlined.BugReport,
                title = "导出日志",
                subtitle = "导出运行记录用于排查（不含账号令牌等敏感信息）",
                onClick = onExportLogs
            )

            ActionCard(
                icon = Icons.AutoMirrored.Outlined.Logout,
                title = "退出登录",
                subtitle = "清除本机保存的 Apple 账号凭据",
                danger = true,
                onClick = { confirmLogout = true }
            )
        }
    }

    if (showCacheManager) {
        AlertDialog(
            onDismissRequest = { showCacheManager = false },
            shape = RoundedCornerShape(28.dp),
            title = { Text("已缓存歌曲") },
            text = {
                if (cacheEntries.isEmpty()) {
                    Text("还没有缓存任何歌曲。在歌单详情页点播放按钮右侧的下载按钮即可缓存整张歌单。")
                } else {
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(cacheEntries, key = { it.id }) { entry ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp)
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = entry.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${entry.artist} · ${formatBytes(entry.bytes)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = { scope.launch { SongCache.delete(entry.id) } }
                                ) {
                                    Icon(
                                        Icons.Outlined.Delete,
                                        contentDescription = "删除缓存",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCacheManager = false }) { Text("完成") }
            }
        )
    }

    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            shape = RoundedCornerShape(28.dp),
            title = { Text("退出登录？") },
            text = { Text("会清除本机保存的媒体令牌与开发者令牌，下次需要重新登录。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmLogout = false
                    onLogout()
                }) { Text("退出登录", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmLogout = false }) { Text("取消") }
            }
        )
    }
}

// ============================================================================
// 卡片
// ============================================================================

/** 一个设置分组卡片：图标 + 标题 + 内容，24dp 大圆角 */
@Composable
private fun SettingCard(
    icon: ImageVector,
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(start = 10.dp)
                )
            }
            Spacer(Modifier.height(14.dp))
            content()
        }
    }
}

/** 可点击的动作卡片（导出日志 / 退出登录） */
@Composable
private fun ActionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val tint = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
            Column(Modifier.padding(start = 14.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** 横向排列的选项芯片 */
@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

/** M3 选项芯片 */
@Composable
private fun SettingChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) }
    )
}

/** 占用空间的人类可读格式 */
private fun formatBytes(bytes: Long): String = when {
    bytes <= 0L -> "0 MB"
    bytes < 1024L * 1024L -> "%.0f KB".format(bytes / 1024.0)
    bytes < 1024L * 1024L * 1024L -> "%.1f MB".format(bytes / 1024.0 / 1024.0)
    else -> "%.2f GB".format(bytes / 1024.0 / 1024.0 / 1024.0)
}
