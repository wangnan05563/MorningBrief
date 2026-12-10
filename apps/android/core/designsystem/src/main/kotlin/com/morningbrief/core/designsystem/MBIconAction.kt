package com.morningbrief.core.designsystem

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * T08732：全应用统一「图标化动作按钮」。
 *
 * 设计约束：
 * - 视觉只保留开源线性图标（[MBVector]，24dp 网格、2dp 描边），不显示文本标签；
 * - 触控热区恒 ≥ 48dp（NFR-01），图标本体 20~24dp，符合 8dp 网格；
 * - 按下 90ms 收缩到 0.90，松手 260ms 弹簧回弹（轻微过冲），叠加系统 ripple；
 * - 语义节点挂 contentDescription（读屏可读），不因去文本而丢失可访问性。
 */
enum class MBIconActionStyle {
    /** 工具栏/列表行内：透明底、48dp 触控、24dp 图标。 */
    Plain,

    /** 次级动作：40dp 圆底、卡片色，48dp 热区。 */
    Soft,

    /** 主 CTA：品牌色药丸、56dp 高、24dp 图标。 */
    Pill,

    /** 破坏性动作：透明底 + danger 着色。 */
    Danger,
}

@Composable
fun MBIconAction(
    icon: MBVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: MBIconActionStyle = MBIconActionStyle.Plain,
    enabled: Boolean = true,
    tint: Color? = null,
    container: Color? = null,
    iconSize: Dp = MorningBriefDimensions.icon,
    buttonSize: Dp = 48.dp,
    pillHeight: Dp = 56.dp,
    pillMinWidth: Dp = 72.dp,
    testTagName: String? = null,
) {
    val colors = LocalMorningBriefColors.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = mbPressScale(pressed)
    val resolvedTint = when {
        !enabled -> colors.textSecondary.copy(alpha = 0.38f)
        tint != null -> tint
        style == MBIconActionStyle.Pill -> colors.onBrand
        style == MBIconActionStyle.Danger -> colors.danger
        else -> colors.textPrimary
    }
    val shape = when (style) {
        MBIconActionStyle.Pill -> RoundedCornerShape(MorningBriefDimensions.cornerPill)
        else -> CircleShape
    }
    Box(
        modifier = modifier
            .then(
                if (style == MBIconActionStyle.Pill) {
                    Modifier.height(pillHeight).widthIn(min = pillMinWidth)
                } else {
                    Modifier.size(buttonSize)
                },
            )
            .then(if (testTagName != null) Modifier.testTag(testTagName) else Modifier)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .then(
                when (style) {
                    MBIconActionStyle.Pill -> Modifier.background(
                        container ?: if (enabled) colors.brand else colors.divider,
                    )
                    MBIconActionStyle.Soft -> Modifier.background(container ?: colors.brandSoft)
                    else -> if (container != null) Modifier.background(container) else Modifier
                },
            )
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                enabled = enabled,
                role = Role.Button,
                onClickLabel = contentDescription,
                onClick = onClick,
            )
            .semantics {
                this.contentDescription = contentDescription
                if (!enabled) disabled()
            },
        contentAlignment = Alignment.Center,
    ) {
        MBIconVector(icon = icon, color = resolvedTint, size = iconSize)
    }
}

/**
 * 与 [MBIconAction] 共用的按压曲线：按下快收（90ms 线性），松手慢放（弹簧微过冲）。
 */
@Composable
internal fun mbPressScale(pressed: Boolean): Float = animateFloatAsState(
    targetValue = if (pressed) 0.90f else 1f,
    animationSpec = if (pressed) {
        tween(durationMillis = 90)
    } else {
        spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        )
    },
    label = "mb-press-scale",
).value

/**
 * 让任意自定义可点击容器复用同一套按压动效（药丸 CTA、图标圆环等）。
 * 使用方负责提供 [interactionSource] 给自身的 clickable，保证按压状态同源。
 */
@Composable
fun MBPressableScale(
    interactionSource: MutableInteractionSource,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale = mbPressScale(pressed)
    Box(
        modifier = modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        },
        content = content,
    )
}

/** 药丸 CTA 内容：仅图标，供 hero/详情页主按钮复用。 */
@Composable
fun MBPillIconAction(
    icon: MBVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    testTagName: String? = null,
) {
    MBIconAction(
        icon = icon,
        contentDescription = contentDescription,
        onClick = onClick,
        modifier = modifier,
        style = MBIconActionStyle.Pill,
        enabled = enabled,
        testTagName = testTagName,
    )
}

/** 纯图标工具条动作的紧凑包装：仅 padding 差异，动效一致。 */
@Composable
fun MBToolbarIconAction(
    icon: MBVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color? = null,
    testTagName: String? = null,
) {
    MBIconAction(
        icon = icon,
        contentDescription = contentDescription,
        onClick = onClick,
        modifier = modifier.padding(horizontal = 0.dp),
        enabled = enabled,
        tint = tint,
        testTagName = testTagName,
    )
}
