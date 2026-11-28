package com.morningbrief.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.morningbrief.core.data.AppDataContainer
import com.morningbrief.core.designsystem.MBIcon
import com.morningbrief.core.designsystem.MBIconButton
import com.morningbrief.core.designsystem.MBOfflineBanner
import com.morningbrief.core.designsystem.MorningBriefDimensions
import com.morningbrief.core.designsystem.MorningBriefSpacing

@Composable
fun ProfileScreen(
    container: AppDataContainer,
    guestMode: Boolean,
    onAcceptPrivacy: () -> Unit,
    onSettings: () -> Unit,
    onLibrary: (String) -> Unit,
    onCourse: () -> Unit,
    onDriveMode: () -> Unit,
    offline: Boolean = false,
) {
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
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MorningBriefSpacing.lg, vertical = MorningBriefSpacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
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
                MBIconButton(
                    icon = MBIcon.Settings,
                    contentDescription = "设置",
                    onClick = onSettings,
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
                Column(
                    modifier = Modifier.padding(MorningBriefSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
                ) {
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

private fun formatShortDate(millis: Long): String =
    java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA).format(java.util.Date(millis))
