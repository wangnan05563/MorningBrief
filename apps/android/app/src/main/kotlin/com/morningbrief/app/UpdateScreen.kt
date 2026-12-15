package com.morningbrief.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import com.morningbrief.core.designsystem.MorningBriefSpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.morningbrief.core.designsystem.MBIconAction
import com.morningbrief.core.designsystem.MBIconActionStyle
import com.morningbrief.core.designsystem.MBIcon

/**
 * T06375：低于版本门槛时的阻断页。BackHandler 拦截返回，保证无法绕过。
 * 手动入口会在后台刷新远端清单，有新版本时可下载、校验并交给系统安装器。
 */
@Composable
fun UpdateScreen(blocked: Boolean, onRetry: () -> Unit = {}) {
    val context = LocalContext.current
    val manager = remember { UpdateManager(context) }
    var info by remember { mutableStateOf(manager.manifest()) }
    LaunchedEffect(Unit) {
        info = manager.refreshManifest()
    }
    UpdateScreenContent(blocked = blocked, manager = manager, info = info, onRetry = onRetry)
}

@Composable
fun UpdateScreen(
    blocked: Boolean,
    manager: UpdateManager,
    info: UpdateInfo,
    onRetry: () -> Unit = {},
) {
    UpdateScreenContent(blocked = blocked, manager = manager, info = info, onRetry = onRetry)
}

@Composable
private fun UpdateScreenContent(
    blocked: Boolean,
    manager: UpdateManager,
    info: UpdateInfo,
    onRetry: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val current = remember { manager.currentVersionCode() }
    // T08889：同时展示 versionName 与 versionCode，避免只看到一个裸数字。
    val currentLabel = "${BuildConfig.VERSION_NAME}（$current）"
    val hasUpdate = manager.hasUpdate(info)
    val downloadable = info.downloadUrl.isNotBlank() && (blocked || hasUpdate)
    var busy by remember { mutableStateOf(false) }
    var progressText by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    if (blocked) BackHandler(enabled = true) { /* 阻断页不可返回 */ }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            // T06840：阻断页独立全屏渲染（不在 MainScaffold 内），按 safeDrawing 让位，
            // 标题不被状态栏/刘海遮挡，底部说明文字不被导航条/手势条压住。
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(MorningBriefSpacing.xl),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(if (blocked) "需要更新 MorningBrief" else "检查更新", style = MaterialTheme.typography.headlineMedium)
            Text(
                when {
                    blocked && manager.isDemoForceUpdate() && !hasUpdate ->
                        "演示模式：已开启强制更新阻断。"
                    blocked -> "当前版本 $currentLabel 低于最低支持版本 ${info.minSupportedVersionCode}，请更新后继续使用。"
                    hasUpdate -> "发现新版本 ${info.latestVersionCode}，当前版本 $currentLabel。"
                    // T08889：开发包不参与线上更新，直接说明，避免「已是最新」造成误解。
                    BuildConfig.DEBUG -> "当前为开发版 $currentLabel，不参与在线更新。"
                    else -> "当前已是最新版本 $currentLabel。"
                },
                modifier = Modifier.padding(vertical = MorningBriefSpacing.lg),
                textAlign = TextAlign.Center,
            )
            MBIconAction(
                icon = if (busy) MBIcon.Clock else MBIcon.Download,
                contentDescription = when {
                    busy -> progressText.ifBlank { "正在下载…" }
                    info.downloadUrl.isBlank() -> "更新源未配置，暂不可下载"
                    hasUpdate || blocked -> "下载并安装"
                    else -> "当前已是最新版本"
                },
                onClick = {
                    if (busy || !downloadable) return@MBIconAction
                    busy = true
                    status = ""
                    progressText = "准备下载…"
                    scope.launch {
                        val result = runCatching {
                            manager.downloadAndVerify(info) { downloaded, total ->
                                scope.launch(Dispatchers.Main) {
                                    progressText = if (total > 0) {
                                        "已下载 ${(downloaded * 100 / total)}%"
                                    } else {
                                        "已下载 ${downloaded / 1024} KB"
                                    }
                                }
                            }
                        }
                        result.onSuccess { file ->
                            progressText = "校验通过"
                            status = if (manager.installApk(file)) {
                                "已打开系统安装器，请按提示完成覆盖安装。"
                            } else {
                                "请先允许 MorningBrief 安装未知应用，然后返回重试。"
                            }
                        }.onFailure { error ->
                            progressText = ""
                            status = "更新失败：${error.message ?: error.javaClass.simpleName}"
                        }
                        busy = false
                    }
                },
                enabled = blocked && downloadable && !busy || !blocked && downloadable && !busy,
                style = MBIconActionStyle.Pill,
                modifier = Modifier.fillMaxWidth(),
            )
            if (status.isNotBlank()) {
                Text(
                    status,
                    modifier = Modifier.padding(top = MorningBriefSpacing.sm),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (status.startsWith("更新失败")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
            }
            if (!blocked) {
                MBIconAction(
                    icon = MBIcon.Back,
                    contentDescription = "返回",
                    onClick = onRetry,
                    style = MBIconActionStyle.Soft,
                    modifier = Modifier.fillMaxWidth().padding(top = MorningBriefSpacing.sm),
                )
            }
            Text(
                "下载后校验 SHA-256 与签名指纹，不一致将拒绝安装。",
                modifier = Modifier.padding(top = MorningBriefSpacing.lg),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
            )
        }
    }
}
