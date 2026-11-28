package com.morningbrief.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.morningbrief.core.data.AppDataContainer
import com.morningbrief.core.designsystem.MBOfflineBanner
import com.morningbrief.core.designsystem.MorningBriefColors
import com.morningbrief.core.designsystem.MorningBriefDimensions
import com.morningbrief.core.designsystem.MorningBriefSpacing
import com.morningbrief.core.model.ChannelType
import com.morningbrief.core.model.Episode
import com.morningbrief.core.model.PlayProgress
import kotlinx.coroutines.launch

@Composable
fun ProfileScreen(
    container: AppDataContainer,
    guestMode: Boolean,
    onAcceptPrivacy: () -> Unit,
    onPairing: () -> Unit,
    onLibrary: (String) -> Unit,
    onCourse: () -> Unit,
    onFeedback: () -> Unit,
    onLegal: (String) -> Unit,
    onUpdate: () -> Unit,
    onCrashLogs: () -> Unit,
    onDriveMode: () -> Unit,
    offline: Boolean = false,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val updateManager = remember { UpdateManager(context) }
    val scope = rememberCoroutineScope()
    val settings by container.settingsRepository.settings.collectAsStateWithLifecycle(initialValue = null)
    val favorites by container.contentRepository.favoriteIds().collectAsStateWithLifecycle(initialValue = emptySet())
    val progress by container.contentRepository.progress().collectAsStateWithLifecycle(initialValue = emptyList())
    val downloads by container.contentRepository.downloads().collectAsStateWithLifecycle(initialValue = emptyList())
    val completedBytes = remember(downloads) {
        downloads.filter { it.state == "COMPLETED" }.sumOf { it.bytes }
    }
    val completedProgress = progress.count { it.completed }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("profile-screen"),
        contentPadding = PaddingValues(bottom = MorningBriefSpacing.xl),
        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.md),
    ) {
        item {
            Column(modifier = Modifier.padding(horizontal = MorningBriefSpacing.lg, vertical = MorningBriefSpacing.md)) {
                Text("我的", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text(
                    if (guestMode) "游客模式 · 仅本地内容" else "早安听众 · 本地优先",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    "设备 ${settings?.deviceId?.take(8).orEmpty()} · 最近同步 ${
                        settings?.lastSyncAt?.takeIf { it > 0 }?.let { formatShortDate(it) } ?: "未同步"
                    }",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (guestMode) {
            item {
                Row(modifier = Modifier.padding(horizontal = MorningBriefSpacing.lg)) {
                    OutlinedButton(onClick = onAcceptPrivacy) { Text("同意隐私政策并启用网络") }
                }
            }
        }
        if (offline) {
            item { MBOfflineBanner() }
        }
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MorningBriefSpacing.lg),
                horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
            ) {
                StatCard("收藏", favorites.size.toString(), Modifier.weight(1f))
                StatCard("已听完", completedProgress.toString(), Modifier.weight(1f))
                StatCard("已下载", formatBytes(completedBytes), Modifier.weight(1f))
            }
        }
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MorningBriefSpacing.lg),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(modifier = Modifier.padding(MorningBriefSpacing.md), verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm)) {
                    Text("快捷入口", fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm)) {
                        OutlinedButton(onClick = { onLibrary("recent") }, modifier = Modifier.weight(1f)) { Text("最近") }
                        OutlinedButton(onClick = { onLibrary("favorites") }, modifier = Modifier.weight(1f)) { Text("收藏") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm)) {
                        OutlinedButton(onClick = { onLibrary("downloads") }, modifier = Modifier.weight(1f)) { Text("下载") }
                        OutlinedButton(onClick = onCourse, modifier = Modifier.weight(1f)) { Text("课程") }
                    }
                    OutlinedButton(
                        onClick = onDriveMode,
                        modifier = Modifier.fillMaxWidth().height(MorningBriefDimensions.driveEntry),
                    ) { Text("驾驶模式（大按钮）", style = MaterialTheme.typography.titleMedium) }
                }
            }
        }
        item { SettingsSectionTitle("播放") }
        item {
            SettingsCard {
                ToggleRow("自动连播", settings?.autoPlayNext == true) { value ->
                    scope.launch { container.settingsRepository.setAutoPlayNext(value) }
                }
                ToggleRow("仅 Wi-Fi 自动播放", settings?.wifiOnlyAutoplay == true) { value ->
                    scope.launch { container.settingsRepository.setWifiOnlyAutoplay(value) }
                }
                ToggleRow("跳过静音", settings?.skipSilence == true, "testTag" to "setting-skip-silence") { value ->
                    scope.launch { container.settingsRepository.setSkipSilence(value) }
                }
                ToggleRow("音量增强", settings?.volumeBoost == true) { value ->
                    scope.launch { container.settingsRepository.setVolumeBoost(value) }
                }
                Text(
                    "倍速 ${formatSpeed(settings?.defaultSpeed ?: 1f)} · 暂停回退 ${(settings?.pauseRewindMs ?: 5000L) / 1000} 秒 · 播放器支持 0.75–3.0×",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm)) {
                    listOf(0L to "不回退", 5000L to "5秒", 10000L to "10秒").forEach { (ms, label) ->
                        FilterChip(
                            selected = (settings?.pauseRewindMs ?: 5000L) == ms,
                            onClick = { scope.launch { container.settingsRepository.setPauseRewindMs(ms) } },
                            label = { Text(label) },
                        )
                    }
                }
            }
        }
        item { SettingsSectionTitle("下载与存储") }
        item {
            SettingsCard {
                ToggleRow("仅 Wi-Fi 下载", settings?.wifiOnlyDownload == true) { value ->
                    scope.launch { container.settingsRepository.setWifiOnlyDownload(value) }
                }
                ToggleRow("自动下载新节目", settings?.autoDownloadNew == true, "testTag" to "setting-auto-download") { value ->
                    scope.launch { container.settingsRepository.setAutoDownloadNew(value) }
                }
                Text("已占用 ${formatBytes(completedBytes)} / 配额 ${formatBytes(settings?.downloadLimitBytes ?: 0L)} · 保留最新 ${settings?.autoDownloadKeepCount ?: 2} 期")
                Row(horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm)) {
                    listOf(1, 2, 3).forEach { count ->
                        FilterChip(
                            selected = (settings?.autoDownloadKeepCount ?: 2) == count,
                            onClick = { scope.launch { container.settingsRepository.setAutoDownloadKeepCount(count) } },
                            label = { Text("保留 $count 期") },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm)) {
                    listOf(512L to "512M", 1024L to "1G", 2048L to "2G").forEach { (mb, label) ->
                        OutlinedButton(
                            onClick = { scope.launch { container.settingsRepository.setDownloadLimitBytes(mb * 1024 * 1024) } },
                            modifier = Modifier.weight(1f),
                        ) { Text(label, style = MaterialTheme.typography.bodySmall, maxLines = 1) }
                    }
                }
            }
        }
        item { SettingsSectionTitle("通知") }
        item {
            SettingsCard {
                ToggleRow("允许播放通知", settings?.notificationsAsked == true) { value ->
                    scope.launch { container.settingsRepository.setNotificationsAsked(value) }
                }
                Text(
                    "Android 13+ 首次开启时需系统通知权限；媒体通知由 MediaSessionService 提供。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item { SettingsSectionTitle("外观") }
        item {
            SettingsCard {
                Row(horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm)) {
                    listOf("system" to "跟随系统", "light" to "浅色", "dark" to "深色").forEach { (value, label) ->
                        FilterChip(
                            selected = (settings?.themeMode ?: "system") == value,
                            onClick = { scope.launch { container.settingsRepository.setThemeMode(value) } },
                            label = { Text(label) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                ToggleRow("动态取色（Android 12+）", settings?.dynamicColor == true) { value ->
                    scope.launch { container.settingsRepository.setDynamicColor(value) }
                }
                LinearProgressIndicator(
                    progress = { 0.5f },
                    modifier = Modifier.fillMaxWidth(),
                    color = MorningBriefColors.BrandBlue,
                )
                Text("对比度按设计令牌执行；动态取色在 Android 12+ 生效。", style = MaterialTheme.typography.bodySmall)
            }
        }
        item { SettingsSectionTitle("账号与合规") }
        item {
            SettingsCard {
                if (!offline) {
                    TextButton(onClick = onPairing, modifier = Modifier.fillMaxWidth()) { Text("配对码登录 / 多端同步") }
                    TextButton(onClick = onFeedback, modifier = Modifier.fillMaxWidth()) { Text("意见反馈") }
                    TextButton(onClick = onUpdate, modifier = Modifier.fillMaxWidth()) { Text("检查更新") }
                } else {
                    Text(
                        "离线模式：配对登录、意见反馈和检查更新暂不可用。",
                        modifier = Modifier.padding(horizontal = MorningBriefSpacing.md, vertical = MorningBriefSpacing.sm),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onCrashLogs, modifier = Modifier.fillMaxWidth()) {
                    Text("崩溃记录（${CrashStore(context).recent().size}/3）")
                }
                TextButton(onClick = { onLegal("privacy") }, modifier = Modifier.fillMaxWidth()) { Text("隐私政策") }
                TextButton(onClick = { onLegal("terms") }, modifier = Modifier.fillMaxWidth()) { Text("用户协议") }
                TextButton(onClick = { onLegal("delete") }, modifier = Modifier.fillMaxWidth()) { Text("删除我的数据") }
                TextButton(onClick = { onLibrary("downloads") }, modifier = Modifier.fillMaxWidth()) { Text("下载管理") }
                Text("版本 ${BuildConfig.VERSION_NAME} · 调试包 ${BuildConfig.DEBUG}", style = MaterialTheme.typography.bodySmall)
            }
        }
        if (BuildConfig.DEBUG) {
            item { SettingsSectionTitle("开发者调试") }
            item {
                var demoForced by remember { mutableStateOf(updateManager.isDemoForceUpdate()) }
                SettingsCard {
                    ToggleRow("模拟强制更新（重启后阻断）", demoForced) { value ->
                        demoForced = value
                        updateManager.setDemoForceUpdate(value)
                    }
                    TextButton(
                        onClick = {
                            val ok = updateManager.verifyCurrentApk()
                            android.widget.Toast.makeText(
                                context,
                                if (ok) "签名指纹一致" else "签名指纹未配置或不一致",
                                android.widget.Toast.LENGTH_SHORT,
                            ).show()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("验证当前 APK 签名") }
                    TextButton(
                        onClick = {
                            CrashStore(context).recordText(
                                "java.lang.IllegalStateException: demo crash at /data/user/0/com.morningbrief.app.debug/files/a.txt token=abcdef1234567890 user@example.com",
                            )
                            android.widget.Toast.makeText(context, "已写入 1 份脱敏样本", android.widget.Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("生成脱敏崩溃样本") }
                    TextButton(
                        onClick = {
                            Thread {
                                throw RuntimeException("T06375 debug crash token=abcdef1234567890 /data/user/0/demo user@example.com")
                            }.start()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("模拟真实崩溃（调试）") }
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionTitle(text: String) {
    Text(
        text,
        modifier = Modifier.padding(horizontal = MorningBriefSpacing.lg),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MorningBriefSpacing.lg),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(MorningBriefSpacing.md),
            verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xs),
        ) {
            content()
        }
    }
}

@Composable
private fun ToggleRow(
    label: String,
    checked: Boolean,
    tag: Pair<String, String>? = null,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (tag != null) Modifier.testTag(tag.second) else Modifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier) {
    Card(modifier = modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(modifier = Modifier.padding(MorningBriefSpacing.md)) {
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.bodySmall)
        }
    }
}

internal fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L -> "%.1fGB".format(bytes / (1024.0 * 1024.0 * 1024.0))
    bytes >= 1024L * 1024L -> "%.0fMB".format(bytes / (1024.0 * 1024.0))
    else -> "${bytes / 1024L}KB"
}

private fun formatSpeed(value: Float): String =
    if (value == value.toInt().toFloat()) "${value.toInt()}.0×" else "%.2f×".format(value)

private fun formatShortDate(millis: Long): String =
    java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA).format(java.util.Date(millis))
