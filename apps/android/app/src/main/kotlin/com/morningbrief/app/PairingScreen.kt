package com.morningbrief.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import com.morningbrief.core.data.ContentRepository
import com.morningbrief.core.data.SettingsRepository
import com.morningbrief.core.designsystem.MorningBriefSpacing
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.morningbrief.core.designsystem.MBIconAction
import com.morningbrief.core.designsystem.MBIconActionStyle
import com.morningbrief.core.designsystem.MBIcon

@Composable
fun PairingScreen(
    repository: ContentRepository,
    settingsRepository: SettingsRepository,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { PairingStore(context) }
    val engine = remember { PairingSyncEngine(repository, store) }
    var session by remember { mutableStateOf(store.currentSession()) }
    var remainingMs by remember { mutableLongStateOf(0L) }
    var waiting by remember { mutableStateOf(false) }
    var outcome by remember { mutableStateOf<SyncOutcome?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(session?.code) {
        val current = session ?: return@LaunchedEffect
        waiting = true
        remainingMs = current.expiresAt - System.currentTimeMillis()
        val snapshot = engine.awaitPeer(current.code) { left ->
            remainingMs = left
        }
        waiting = false
        if (snapshot == null) {
            error = "配对码已过期，请重新生成"
        } else {
            outcome = engine.merge(snapshot)
            settingsRepository.setLastSyncAt(System.currentTimeMillis())
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(MorningBriefSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.md),
    ) {
        MBIconAction(
            icon = MBIcon.Back,
            contentDescription = "返回",
            onClick = onBack,
        )
        Text("配对码登录", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(
            "在小程序「设备绑定」中输入下方 6 位码。配对码 120 秒内有效。",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(MorningBriefSpacing.lg),
                horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
            ) {
                Text(
                    text = session?.code?.chunked(3)?.joinToString(" ") ?: "— — —",
                    style = MaterialTheme.typography.displayMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("pairing-code"),
                )
                Text(
                    text = if (session == null) "尚未生成配对码" else "剩余 ${formatCountdown(remainingMs)}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("pairing-countdown"),
                )
                if (waiting) {
                    CircularProgressIndicator()
                    Text("等待小程序确认…", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        MBIconAction(
            icon = if (session == null) MBIcon.Plus else MBIcon.Refresh,
            contentDescription = if (session == null) "生成配对码" else "重新生成",
            onClick = {
                outcome = null
                error = null
                session = store.createSession()
                remainingMs = 120_000L
            },
            style = MBIconActionStyle.Pill,
            modifier = Modifier.fillMaxWidth(),
            testTagName = "pairing-generate",
        )
        if (BuildConfig.DEBUG) {
            MBIconAction(
                icon = MBIcon.Check,
                contentDescription = "调试：模拟小程序已确认",
                onClick = {
                    val current = session ?: return@MBIconAction
                    store.simulatePeerConfirm(current.code, engine.demoSnapshot())
                },
                style = MBIconActionStyle.Soft,
                modifier = Modifier.fillMaxWidth(),
                testTagName = "pairing-simulate",
            )
        }
        outcome?.let { result ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Column(modifier = Modifier.padding(MorningBriefSpacing.md)) {
                    Text("同步完成", fontWeight = FontWeight.SemiBold)
                    Text(
                        "收藏合并 ${result.favorites} 条，进度合并 ${result.progress} 条；冲突已按更新时间取最新。",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "本地待补传队列会保持 dirty，网络恢复后由同步任务补传。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        error?.let { message ->
            Text(message, color = MaterialTheme.colorScheme.error)
        }
        Text(
            "生产后端尚未确定（PRD Q-09/O-01）。当前通过本地回环快照验证码生成、120 秒倒计时、轮询确认与合并算法；真实小程序联调需后端提供配对接口。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun formatCountdown(ms: Long): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
