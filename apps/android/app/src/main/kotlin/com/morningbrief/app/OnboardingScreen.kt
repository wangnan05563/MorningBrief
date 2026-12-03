package com.morningbrief.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.morningbrief.core.designsystem.MorningBriefColors
import com.morningbrief.core.designsystem.MorningBriefSpacing

private val ChannelChoices = listOf(
    "news" to "新闻早报",
    "books" to "每日听书",
    "english" to "英语晨读",
    "tech" to "科技前沿",
)

/**
 * 首启五步：隐私同意 → 产品价值 → 绑定账号（可跳过）→ 偏爱频道 → 通知/后台说明。
 * 本任务不接真实配对，绑定步骤只做说明与游客入口。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingScreen(
    privacyAccepted: Boolean,
    onPrivacyAccepted: () -> Unit,
    onGuestContinue: () -> Unit,
    onBindingOnboarded: () -> Unit,
    onFinish: (Set<String>) -> Unit,
) {
    var step by rememberSaveable { mutableIntStateOf(if (privacyAccepted) 1 else 0) }
    var selectedChannels by remember { mutableStateOf(emptySet<String>()) }

    BackHandler {
        when (step) {
            0 -> onGuestContinue()
            1, 2, 4 -> step = 4
            3 -> onFinish(selectedChannels)
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                // T06840：首启页不在 MainScaffold 的 content 内，必须自己让位。
                // safeDrawing = 状态栏 + 导航栏/手势条 + 刘海/挖孔 + ime：
                // 顶部标题不再压到状态栏下，底部「完成」按钮不被手势条盖住，
                // 键盘弹出时按钮被顶到键盘之上；折叠屏/分屏的窗口尺寸变化由同一套 inset 适配。
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = MorningBriefSpacing.lg, vertical = MorningBriefSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.lg),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BrandMark()
                if (step in 1..4) {
                    TextButton(onClick = {
                        if (step == 3) onFinish(selectedChannels) else step = 4
                    }) {
                        Text("跳过")
                    }
                }
            }

            StepDots(current = step, total = 5)

            when (step) {
                0 -> PrivacyStep(
                    onAccept = {
                        onPrivacyAccepted()
                        step = 1
                    },
                    onDecline = onGuestContinue,
                )
                1 -> ValueStep(onContinue = { step = 2 })
                2 -> BindingStep(
                    onContinue = {
                        onBindingOnboarded()
                        step = 3
                    },
                )
                3 -> PreferredStep(
                    selected = selectedChannels,
                    onToggle = { id ->
                        selectedChannels = if (id in selectedChannels) {
                            selectedChannels - id
                        } else {
                            selectedChannels + id
                        }
                    },
                    onContinue = { step = 4 },
                )
                4 -> PermissionStep(onFinish = { onFinish(selectedChannels) })
            }
        }
    }
}

@Composable
private fun BrandMark() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .background(MorningBriefColors.BrandBlue, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text("M", color = MorningBriefColors.Surface, style = MaterialTheme.typography.titleLarge)
        }
        Spacer(modifier = Modifier.width(MorningBriefSpacing.sm))
        Text(
            text = "MorningBrief",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun StepDots(current: Int, total: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xs)) {
        repeat(total) { index ->
            Box(
                modifier = Modifier
                    .size(if (index == current) 22.dp else 8.dp, 8.dp)
                    .background(
                        color = if (index <= current) MorningBriefColors.BrandBlue else MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(4.dp),
                    ),
            )
        }
    }
}

@Composable
private fun PrivacyStep(onAccept: () -> Unit, onDecline: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.md)) {
        Text(
            text = "每天早上，听见世界",
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "先花一分钟了解我们如何处理你的数据。",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(20.dp),
        ) {
            Column(
                modifier = Modifier.padding(MorningBriefSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
            ) {
                Text("隐私政策与数据说明", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(
                    "• 收听记录、收藏与下载索引默认只保存在本机。\n" +
                        "• 只有在你同意后，才会请求节目列表与账号同步。\n" +
                        "• 登录令牌只写入系统 Keystore 加密存储，不写明文。\n" +
                        "• 你可以随时在「我的 → 隐私」撤回同意或清除本地数据。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Button(
            onClick = onAccept,
            modifier = Modifier.fillMaxWidth().height(56.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MorningBriefColors.BrandBlue),
        ) {
            Text("同意并继续")
        }
        TextButton(onClick = onDecline, modifier = Modifier.fillMaxWidth()) {
            Text("暂不同意，仅使用本地功能")
        }
        Text(
            text = "拒绝后不会发起网络请求，仍可播放本地已下载内容。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ValueStep(onContinue: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.md)) {
        Text("你的晨间收听空间", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(
            "把每天的重要信息，压缩成一段可以边走边听的时间。",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        listOf(
            "后台播放" to "锁屏、通勤、做早餐时都能继续听。",
            "离线下载" to "地铁与弱网环境自动切到本地文件。",
            "多端同步" to "与小程序共享收藏与播放进度。",
        ).forEach { (title, body) ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(MorningBriefSpacing.md)) {
                    Text(title, fontWeight = FontWeight.SemiBold)
                    Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        PrimaryButton(text = "继续", onClick = onContinue)
    }
}

@Composable
private fun BindingStep(onContinue: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.md)) {
        Text("绑定微信小程序账号", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(
            "绑定后可同步收藏与进度，并在手机上继续收听。配对码功能将在后续版本开放。",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
            Column(modifier = Modifier.padding(MorningBriefSpacing.lg)) {
                Text("当前以游客身份使用", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(MorningBriefSpacing.xs))
                Text(
                    "游客也能完整收听、收藏与下载；收藏与进度会同步到服务端匿名账号。",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        PrimaryButton(text = "先随便逛逛", onClick = onContinue)
        TextButton(onClick = onContinue, modifier = Modifier.fillMaxWidth()) {
            Text("稍后在我的页面绑定")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PreferredStep(
    selected: Set<String>,
    onToggle: (String) -> Unit,
    onContinue: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.md)) {
        Text("选择你常听的频道", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(
            "首页会优先展示这些频道，之后可以随时修改。",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm)) {
            ChannelChoices.forEach { (id, label) ->
                FilterChip(
                    selected = id in selected,
                    onClick = { onToggle(id) },
                    label = { Text(label) },
                )
            }
        }
        PrimaryButton(text = if (selected.isEmpty()) "先不选，继续" else "保存并继续", onClick = onContinue)
    }
}

@Composable
private fun PermissionStep(onFinish: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.md)) {
        Text("通知与后台播放", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(
            "我们不会在首启连续弹系统权限框。通知权限只会在你开启「新节目提醒」时申请；后台播放会在首次播放时说明。",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(modifier = Modifier.padding(MorningBriefSpacing.lg), verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm)) {
                Text("你可以随时改变主意", fontWeight = FontWeight.SemiBold)
                Text(
                    "拒绝通知不影响播放与下载；可在系统设置或「我的」中重新开启。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        PrimaryButton(text = "完成，开始收听", onClick = onFinish)
        TextButton(onClick = onFinish, modifier = Modifier.fillMaxWidth()) {
            Text("以后再说")
        }
    }
}

@Composable
private fun PrimaryButton(text: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(56.dp),
        colors = ButtonDefaults.buttonColors(containerColor = MorningBriefColors.BrandBlue),
    ) {
        Text(text)
    }
}
