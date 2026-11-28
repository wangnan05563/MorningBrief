package com.morningbrief.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.morningbrief.core.data.AppDataContainer
import com.morningbrief.core.designsystem.LocalMorningBriefColors
import com.morningbrief.core.designsystem.MBCapsuleNav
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
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(LocalMorningBriefColors.current.page)
            .testTag("profile-screen"),
        contentPadding = PaddingValues(bottom = MorningBriefSpacing.xl),
        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
    ) {
        item {
            MBCapsuleNav(
                title = "我的",
                trailing = {
                    MBIconButton(
                        icon = MBIcon.Settings,
                        contentDescription = "设置",
                        onClick = onSettings,
                    )
                },
            )
        }
        item {
            ProfileHero(guestMode = guestMode)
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(MorningBriefDimensions.driveEntry),
                    ) { Text("驾驶模式（大按钮）", style = MaterialTheme.typography.titleMedium) }
                }
            }
        }
    }
}

/**
 * 夜空 Hero：星点、同心圆、居中头像、四项统计与城市天际线。
 * 统计为本地示例数据，明确以“示例数据”标注，不接真实用户数据。
 */
@Composable
private fun ProfileHero(guestMode: Boolean) {
    val colors = LocalMorningBriefColors.current
    val skylineHeights = intArrayOf(
        14, 27, 18, 34, 14, 22, 39, 14, 27, 18, 34,
        22, 14, 39, 18, 27, 14, 34, 22, 14, 27,
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(252.dp)
            .testTag("profile-hero")
            .clip(RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp))
            .background(Brush.verticalGradient(listOf(colors.heroStart, colors.heroEnd))),
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val stars = listOf(
                0.12f to 0.22f,
                0.27f to 0.40f,
                0.38f to 0.14f,
                0.52f to 0.31f,
                0.64f to 0.18f,
                0.76f to 0.43f,
                0.86f to 0.26f,
                0.93f to 0.08f,
                0.08f to 0.58f,
                0.70f to 0.57f,
            )
            stars.forEachIndexed { index, (x, y) ->
                drawCircle(
                    color = colors.heroInk.copy(alpha = if (index % 3 == 0) 0.72f else 0.46f),
                    radius = if (index % 3 == 0) 1.6.dp.toPx() else 1.1.dp.toPx(),
                    center = Offset(size.width * x, size.height * y),
                )
            }
            drawCircle(
                color = colors.heroInk.copy(alpha = 0.10f),
                radius = 150.dp.toPx(),
                center = Offset(54.dp.toPx(), 58.dp.toPx()),
                style = Stroke(width = 1.dp.toPx()),
            )
            drawCircle(
                color = colors.heroInk.copy(alpha = 0.06f),
                radius = 215.dp.toPx(),
                center = Offset(size.width - 200.dp.toPx() + 215.dp.toPx(), 51.dp.toPx()),
                style = Stroke(width = 1.dp.toPx()),
            )
            drawCircle(
                color = colors.heroInk.copy(alpha = 0.08f),
                radius = 105.dp.toPx(),
                center = Offset(size.width - 76.dp.toPx() + 105.dp.toPx(), 159.dp.toPx()),
                style = Stroke(width = 1.dp.toPx()),
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(top = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .width(82.dp)
                    .height(82.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            listOf(Color.White.copy(alpha = 0.98f), Color.White.copy(alpha = 0.48f)),
                        ),
                    )
                    .testTag("profile-avatar"),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .width(76.dp)
                        .height(76.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                listOf(Color(0xFF8AA9BD), Color(0xFF4F7897), colors.brandDeep),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "M",
                        color = colors.heroInk,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Text(
                text = if (guestMode) "游客听众" else "早安听众",
                color = colors.heroInk,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .padding(top = 9.dp)
                    .testTag("profile-name"),
            )
            Text(
                text = "本地优先 · 示例数据 · 已同步 11月27日 08:01",
                color = colors.heroInk.copy(alpha = 0.58f),
                fontSize = 9.sp,
                letterSpacing = 0.3.sp,
                modifier = Modifier
                    .padding(top = 4.dp)
                    .testTag("profile-sample-badge"),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth(0.86f)
                    .padding(top = 10.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.heroStart.copy(alpha = 0.34f))
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ProfileStat("1450", "收听分钟", "profile-stat-minutes", Modifier.weight(1f))
                HeroStatDivider()
                ProfileStat("42", "收听频道", "profile-stat-channels", Modifier.weight(1f))
                HeroStatDivider()
                ProfileStat("18", "收藏", "profile-stat-favorites", Modifier.weight(1f))
                HeroStatDivider()
                ProfileStat("7", "连续晨听", "profile-stat-streak", Modifier.weight(1f))
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(42.dp)
                .padding(horizontal = 10.dp)
                .testTag("profile-skyline"),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            skylineHeights.forEach { heightDp ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(heightDp.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    colors.heroInk.copy(alpha = 0.28f),
                                    colors.heroInk.copy(alpha = 0.03f),
                                ),
                            ),
                        ),
                )
            }
        }
    }
}

@Composable
private fun ProfileStat(
    value: String,
    label: String,
    tag: String,
    modifier: Modifier = Modifier,
) {
    val colors = LocalMorningBriefColors.current
    Column(
        modifier = modifier.testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = value,
            color = colors.heroInk,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Text(
            text = label,
            color = colors.heroInk.copy(alpha = 0.58f),
            fontSize = 8.sp,
            letterSpacing = 0.2.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun HeroStatDivider() {
    Box(
        modifier = Modifier
            .width(1.dp)
            .height(28.dp)
            .background(LocalMorningBriefColors.current.heroInk.copy(alpha = 0.13f)),
    )
}

internal fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L -> "%.1fGB".format(bytes / (1024.0 * 1024.0 * 1024.0))
    bytes >= 1024L * 1024L -> "%.0fMB".format(bytes / (1024.0 * 1024.0))
    else -> "${bytes / 1024L}KB"
}
