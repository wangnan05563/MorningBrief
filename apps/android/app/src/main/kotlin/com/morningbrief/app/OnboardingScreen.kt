package com.morningbrief.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.morningbrief.core.designsystem.MorningBriefColors
import com.morningbrief.core.designsystem.MorningBriefSpacing
import com.morningbrief.core.designsystem.MBIconAction
import com.morningbrief.core.designsystem.MBIcon
import com.morningbrief.core.designsystem.R as DesignSystemR

/**
 * T07172：首启只保留「隐私同意 → 产品价值走马灯」两步，完成或跳过都直达首页。
 *
 * 绑定账号与通知权限不再拦截首启：绑定在「我的」里按需完成，通知权限在用户
 * 真正开启「新节目提醒」时申请；偏爱频道改为首页卡片（先体验，后设置）。
 */
@Composable
fun OnboardingScreen(
    privacyAccepted: Boolean,
    onPrivacyAccepted: () -> Unit,
    onGuestContinue: () -> Unit,
    onFinish: () -> Unit,
    autoAdvanceCarousel: Boolean = true,
    onEvent: (String, Map<String, String>) -> Unit = { _, _ -> },
) {
    var step by rememberSaveable { mutableIntStateOf(if (privacyAccepted) 1 else 0) }

    fun finish() {
        onEvent("onboarding_complete", mapOf("step" to step.toString()))
        onFinish()
    }

    BackHandler {
        when (step) {
            0 -> {
                onEvent("privacy_decline", emptyMap())
                onGuestContinue()
            }
            else -> finish()
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .testTag("onboarding-screen")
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
                if (step == 1) {
                    MBIconAction(
                        icon = MBIcon.Next,
                        contentDescription = "跳过",
                        onClick = {
                            onEvent("onboarding_step", mapOf("step" to "1", "action" to "skip"))
                            finish()
                        },
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        testTagName = "onboardingSkip",
                    )
                }
            }

            StepDots(current = step, total = 2)

            when (step) {
                0 -> PrivacyStep(
                    onAccept = {
                        onEvent("onboarding_step", mapOf("step" to "0", "action" to "accept"))
                        onPrivacyAccepted()
                        step = 1
                    },
                    onDecline = {
                        onEvent("privacy_decline", emptyMap())
                        onGuestContinue()
                    },
                )
                1 -> OnboardingFeatureCarousel(
                    autoAdvance = autoAdvanceCarousel,
                    onContinueSetup = {
                        onEvent("onboarding_step", mapOf("step" to "1", "action" to "experience_first"))
                        finish()
                    },
                    onFinish = {
                        onEvent("onboarding_step", mapOf("step" to "1", "action" to "finish"))
                        finish()
                    },
                )
            }
        }
    }
}

@Composable
private fun BrandMark() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Image(
            painter = painterResource(DesignSystemR.drawable.brand_mark_fur),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape),
        )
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
            modifier = Modifier.fillMaxWidth().height(56.dp).testTag("privacyAccept"),
            colors = ButtonDefaults.buttonColors(containerColor = MorningBriefColors.BrandBlue),
        ) {
            Text("同意并继续")
        }
        TextButton(
            onClick = onDecline,
            modifier = Modifier.fillMaxWidth().testTag("privacyDecline"),
        ) {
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
