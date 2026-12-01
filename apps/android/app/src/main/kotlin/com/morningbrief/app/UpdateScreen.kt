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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import com.morningbrief.core.designsystem.MorningBriefSpacing

/**
 * T06375：低于版本门槛时的阻断页。BackHandler 拦截返回，保证无法绕过。
 * 下载按钮依赖真实 HTTPS 更新源；未配置时保持禁用并提示。
 */
@Composable
fun UpdateScreen(blocked: Boolean, onRetry: () -> Unit = {}) {
    val context = LocalContext.current
    val manager = remember { UpdateManager(context) }
    val info = remember { manager.manifest() }
    val current = remember { manager.currentVersionCode() }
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
                    blocked && manager.isDemoForceUpdate() && current >= info.minSupportedVersionCode ->
                        "演示模式：已开启强制更新阻断；接入真实更新源后可下载安装。"
                    blocked -> "当前版本 $current 低于最低支持版本 ${info.minSupportedVersionCode}，请更新后继续使用。"
                    else -> "当前已是最新版本 $current。"
                },
                modifier = Modifier.padding(vertical = MorningBriefSpacing.lg),
                textAlign = TextAlign.Center,
            )
            Button(
                onClick = {
                    if (info.downloadUrl.isNotBlank()) {
                        runCatching {
                            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(info.downloadUrl)))
                        }
                    }
                },
                enabled = blocked && info.downloadUrl.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (info.downloadUrl.isBlank()) "更新源未配置，暂不可下载" else "下载并安装") }
            if (!blocked) {
                OutlinedButton(onClick = onRetry, modifier = Modifier.fillMaxWidth().padding(top = MorningBriefSpacing.sm)) {
                    Text("重新检查")
                }
            }
            Text(
                "下载后会校验 SHA-256 与签名指纹，不一致将拒绝安装。",
                modifier = Modifier.padding(top = MorningBriefSpacing.lg),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
            )
        }
    }
}
