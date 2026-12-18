package com.morningbrief.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.morningbrief.core.data.AppDataContainer
import com.morningbrief.core.data.ContentRepository
import com.morningbrief.core.data.SettingsRepository
import com.morningbrief.core.designsystem.MBIcon
import com.morningbrief.core.designsystem.MBIconAction
import com.morningbrief.core.designsystem.MorningBriefSpacing
import kotlinx.coroutines.launch

@Composable
fun PairingScreen(
    container: AppDataContainer,
    repository: ContentRepository,
    settingsRepository: SettingsRepository,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { PairingStore(context) }
    val engine = remember { PairingSyncEngine(container, repository, store) }
    var session by remember { mutableStateOf(store.currentSession()) }
    var remainingMs by remember {
        mutableLongStateOf(session?.let { (it.expiresAt - System.currentTimeMillis()).coerceAtLeast(0L) } ?: 0L)
    }
    var generating by remember { mutableStateOf(false) }
    var waiting by remember { mutableStateOf(false) }
    var synced by remember { mutableStateOf<PairingWaitResult.Synced?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(session?.pairId) {
        val current = session ?: return@LaunchedEffect
        waiting = true
        remainingMs = (current.expiresAt - System.currentTimeMillis()).coerceAtLeast(0L)
        when (val result = engine.awaitConfirmation(current) { left ->
            remainingMs = left
        }) {
            is PairingWaitResult.Synced -> {
                synced = result
                settingsRepository.setLastSyncAt(System.currentTimeMillis())
            }
            PairingWaitResult.Expired -> error = "配对码已过期，请重新生成"
            is PairingWaitResult.Failed -> error = result.message
        }
        waiting = false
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
            "在小程序「我的 → 绑定安卓 App」中输入下方 6 位码。配对码 120 秒内有效。",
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
                    text = engine.formatCode(session),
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
                    Text("等待小程序确认…", style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("pairing-waiting"))
                }
            }
        }
        Button(
            onClick = {
                if (generating) return@Button
                generating = true
                error = null
                synced = null
                scope.launch {
                    engine.createSession()
                        .onSuccess { created ->
                            session = created
                            remainingMs = (created.expiresAt - System.currentTimeMillis()).coerceAtLeast(0L)
                        }
                        .onFailure { err ->
                            error = err.message ?: "生成配对码失败，请检查网络后重试"
                        }
                    generating = false
                }
            },
            enabled = !generating,
            modifier = Modifier.fillMaxWidth().testTag("pairing-generate"),
        ) {
            Text(if (session == null) "生成配对码" else "重新生成配对码")
        }
        if (generating) {
            Text("正在生成配对码…", style = MaterialTheme.typography.bodySmall)
        }
        synced?.let { result ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier.testTag("pairing-synced"),
            ) {
                Column(
                    modifier = Modifier.padding(MorningBriefSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xs),
                ) {
                    Text(
                        result.nickname?.let { "同步完成 · $it" } ?: "同步完成",
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "收藏合并 ${result.outcome.favorites} 条（本地上传 ${result.outcome.favoritesPushed} 条），" +
                            "进度合并 ${result.outcome.progress} 条（本地上传 ${result.outcome.progressPushed} 条）；冲突已按更新时间取最新。",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "已绑定微信账号，离线待补传队列已重放。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        error?.let { message ->
            Text(message, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("pairing-error"))
        }
        Text(
            "配对码由 MorningBrief 服务端生成并校验，确认后 App 会取得当前微信账号的登录令牌并同步收藏与播放进度。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun formatCountdown(ms: Long): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}