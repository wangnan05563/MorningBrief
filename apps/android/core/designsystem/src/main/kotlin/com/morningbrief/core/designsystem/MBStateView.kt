package com.morningbrief.core.designsystem

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** T07167：五类页面状态，首页/更新/详情/播放器/我的共用同一套文案与视觉。 */
enum class MBContentState(val label: String, val defaultTitle: String) {
    Loading("加载中", "正在整理今天的节目"),
    Empty("空内容", "这里还没有内容"),
    Error("加载失败", "内容加载失败"),
    Offline("离线", "当前处于离线状态"),
    LocalOnly("仅本机", "仅显示本机内容"),
}

/**
 * 统一状态视图：插画 + 标题 + 说明 + 主/次操作。
 *
 * - 加载态使用系统进度指示器，并声明 polite live region，TalkBack 会播报状态变化；
 * - 插画为纯 Canvas 绘制，不依赖网络图片，暗色模式跟随语义色；
 * - 所有状态都有 `state-view-<state>` 测试标签，便于 UI 自动化逐态断言。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MBStateView(
    state: MBContentState,
    title: String = state.defaultTitle,
    body: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val colors = LocalMorningBriefColors.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                horizontal = MorningBriefDimensions.pagePadding,
                vertical = if (compact) MorningBriefSpacing.md else MorningBriefSpacing.xl,
            )
            .testTag("state-view-${state.name.lowercase()}")
            .semantics {
                // 标题/正文各自带文本语义，父级不要再设置 contentDescription，
                // 否则 TalkBack 会把同一段话读两遍。
                liveRegion = LiveRegionMode.Polite
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
    ) {
        if (state == MBContentState.Loading) {
            LoadingIndicator(
                modifier = Modifier.size(36.dp),
                color = colors.brand,
            )
        } else {
            StateArt(state = state, modifier = Modifier.size(if (compact) 72.dp else 96.dp))
        }
        Text(
            text = title,
            style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
        )
        if (!body.isNullOrBlank()) {
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                textAlign = TextAlign.Center,
            )
        }
        if (actionLabel != null && onAction != null) {
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(MorningBriefDimensions.cornerPill))
                    .background(colors.brand)
                    .clickable(role = Role.Button, onClick = onAction)
                    .padding(horizontal = MorningBriefSpacing.lg)
                    .testTag("state-action"),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onBrand,
                )
            }
        }
        if (secondaryLabel != null && onSecondary != null) {
            Text(
                text = secondaryLabel,
                style = MaterialTheme.typography.labelMedium,
                color = colors.textSecondary,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(MorningBriefDimensions.cornerPill))
                    .clickable(role = Role.Button, onClick = onSecondary)
                    .padding(horizontal = MorningBriefSpacing.md, vertical = MorningBriefSpacing.xs)
                    .testTag("state-secondary"),
            )
        }
        Spacer(Modifier.height(1.dp))
    }
}

@Composable
private fun StateArt(state: MBContentState, modifier: Modifier = Modifier) {
    val colors = LocalMorningBriefColors.current
    val accent = when (state) {
        MBContentState.Error -> colors.danger
        MBContentState.Offline -> colors.textSecondary
        MBContentState.LocalOnly -> colors.green
        else -> colors.brand
    }
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(accent.copy(alpha = 0.10f)),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(48.dp)) {
            val stroke = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
            when (state) {
                MBContentState.Empty -> {
                    drawCircle(color = accent, radius = size.minDimension * 0.30f, style = stroke)
                    drawLine(
                        color = accent,
                        start = Offset(size.width * 0.38f, size.height * 0.36f),
                        end = Offset(size.width * 0.62f, size.height * 0.36f),
                        strokeWidth = 3.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = accent,
                        start = Offset(size.width * 0.38f, size.height * 0.52f),
                        end = Offset(size.width * 0.58f, size.height * 0.52f),
                        strokeWidth = 3.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
                MBContentState.Error -> {
                    drawCircle(color = accent, radius = size.minDimension * 0.34f, style = stroke)
                    drawLine(
                        color = accent,
                        start = Offset(size.width * 0.5f, size.height * 0.32f),
                        end = Offset(size.width * 0.5f, size.height * 0.55f),
                        strokeWidth = 3.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    drawCircle(color = accent, radius = 2.dp.toPx(), center = Offset(size.width * 0.5f, size.height * 0.67f))
                }
                MBContentState.Offline -> {
                    drawArc(
                        color = accent,
                        startAngle = 210f,
                        sweepAngle = 120f,
                        useCenter = false,
                        style = stroke,
                        topLeft = Offset(size.width * 0.18f, size.height * 0.28f),
                        size = androidx.compose.ui.geometry.Size(size.width * 0.64f, size.height * 0.64f),
                    )
                    drawLine(
                        color = accent,
                        start = Offset(size.width * 0.30f, size.height * 0.30f),
                        end = Offset(size.width * 0.70f, size.height * 0.70f),
                        strokeWidth = 3.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
                MBContentState.LocalOnly -> {
                    drawRoundRect(
                        color = accent,
                        topLeft = Offset(size.width * 0.30f, size.height * 0.20f),
                        size = androidx.compose.ui.geometry.Size(size.width * 0.40f, size.height * 0.58f),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(8.dp.toPx()),
                        style = stroke,
                    )
                    drawLine(
                        color = accent,
                        start = Offset(size.width * 0.42f, size.height * 0.70f),
                        end = Offset(size.width * 0.58f, size.height * 0.70f),
                        strokeWidth = 3.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
                else -> drawCircle(color = accent, radius = size.minDimension * 0.30f, style = stroke)
            }
        }
    }
}

