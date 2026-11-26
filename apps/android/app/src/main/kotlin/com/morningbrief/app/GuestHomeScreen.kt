package com.morningbrief.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.morningbrief.core.designsystem.MorningBriefColors
import com.morningbrief.core.designsystem.MorningBriefSpacing

/**
 * 首启完成后的临时首页。T06365 会替换为真实今日节目页；
 * 当前只验证隐私拒绝 → 游客态 → 不进网络的路径。
 */
@Composable
fun GuestHomeScreen(
    guestMode: Boolean,
    onAcceptPrivacy: () -> Unit,
) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(MorningBriefSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.lg),
        ) {
            Spacer(Modifier.height(MorningBriefSpacing.sm))
            Text(
                text = "MorningBrief",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "每天早上，听见世界",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (guestMode) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MorningBriefColors.GuestBanner),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Column(modifier = Modifier.padding(MorningBriefSpacing.lg)) {
                        Text("游客模式 · 仅本地内容", fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(MorningBriefSpacing.xs))
                        Text(
                            "你尚未同意隐私政策，因此我们不会发起网络请求。已下载内容仍可播放。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MorningBriefColors.Muted,
                        )
                        Spacer(Modifier.height(MorningBriefSpacing.md))
                        Button(
                            onClick = onAcceptPrivacy,
                            colors = ButtonDefaults.buttonColors(containerColor = MorningBriefColors.BrandBlue),
                        ) {
                            Text("同意隐私政策并启用网络")
                        }
                    }
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(MorningBriefSpacing.xl),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
                ) {
                    Text(
                        text = "今日节目尚未发布",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = "首页、详情与播放器的完整内容将在下一步接入。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("设备本地数据已隔离", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("v1.0.0", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
