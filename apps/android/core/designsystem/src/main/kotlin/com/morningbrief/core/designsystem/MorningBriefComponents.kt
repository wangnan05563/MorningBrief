package com.morningbrief.core.designsystem

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlin.math.abs

/**
 * V2 核心组件库：只消费语义令牌，不依赖具体数据模型。
 * 页面通过 slot 注入内容，保证首页/频道更新/详情/设置/我的可以共用同一套密度与状态。
 */

/**
 * T08888：品牌标。首页/更新/我的三个菜单页统一放头部左侧，替代原来的文字标题。
 * 单独抽到设计系统，避免各页面各画一份导致尺寸/圆角漂移。
 */
@Composable
fun MBBrandMark(modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(R.drawable.brand_mark_fur),
        contentDescription = "MorningBrief",
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(MorningBriefDimensions.brandMarkSm)
            .clip(RoundedCornerShape(MorningBriefDimensions.cornerSmall))
            .testTag("brand-mark"),
    )
}

@Composable
fun MBCapsuleNav(
    title: String? = null,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    // T08888：允许页面关掉右侧胶囊底板（如「我的」页只要裸齿轮图标）。
    trailingCapsule: Boolean = true,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val colors = LocalMorningBriefColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .background(colors.page)
            .padding(horizontal = MorningBriefDimensions.pagePadding, vertical = MorningBriefSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.width(72.dp), contentAlignment = Alignment.CenterStart) {
            leading?.invoke()
        }
        if (title.isNullOrBlank()) {
            // T08888：菜单页去掉文字标题后由品牌标承担标识，这里留出弹性空间把右侧胶囊推到行尾。
            Spacer(modifier = Modifier.weight(1f))
        } else {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        Box(
            modifier = Modifier
                .height(MorningBriefDimensions.capsuleTouch)
                .testTag("capsule-nav"),
            contentAlignment = Alignment.Center,
        ) {
            // 背景层只决定 32dp 视觉高度，不参与父容器测量，避免把标题挤成 0 宽。
            if (trailingCapsule) {
                Box(modifier = Modifier.matchParentSize()) {
                    val pillShape = RoundedCornerShape(MorningBriefDimensions.capsuleHeight / 2)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(MorningBriefDimensions.capsuleHeight)
                            .align(Alignment.Center)
                            .clip(pillShape)
                            .background(colors.card)
                            .border(MorningBriefDimensions.divider, colors.dividerStrong, pillShape)
                            .testTag("capsule-nav-pill"),
                    )
                }
            }
            Row(
                modifier = Modifier.height(MorningBriefDimensions.capsuleTouch),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
                content = trailing,
            )
        }
    }
}

@Composable
fun MBBottomTabBar(
    items: List<MBBottomTabItem>,
    modifier: Modifier = Modifier,
) {
    val colors = LocalMorningBriefColors.current
    // 语义约定：Tab 的「标签页」角色由 Role.Tab 提供（TalkBack 读作「标签页」）。
    // 不要给标签 Text 加 clearAndSetSemantics/contentDescription——那会清空可读文本，
    // 导致 bottomTabsExposeSelectedState 回归；如需强化选中态，用 stateDescription。
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(MorningBriefDimensions.navHeight)
            .selectableGroup()
            .background(colors.card)
            .padding(horizontal = MorningBriefSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { item ->
            Column(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("bottom-tab-${item.label}")
                    .selectable(
                        selected = item.selected,
                        role = Role.Tab,
                        onClick = item.onClick,
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                item.icon(item.selected)
                Spacer(Modifier.height(MorningBriefSpacing.xxs))
                Text(
                    text = item.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (item.selected) colors.brand else colors.textSecondary,
                )
            }
        }
    }
}

data class MBBottomTabItem(
    val label: String,
    val selected: Boolean,
    val onClick: () -> Unit,
    val icon: @Composable (Boolean) -> Unit,
)

/**
 * 离线状态提示条：所有页面共用同一语义，避免各页重复写黄色提示与文案。
 * 只提示「哪些内容仍可听」，不在这里承诺重试或下载能力。
 */
@Composable
fun MBOfflineBanner(
    modifier: Modifier = Modifier,
    title: String = "离线模式 · 本地内容优先",
    message: String = "已下载节目仍可播放；在线搜索、评论和下载暂不可用。",
) {
    val colors = LocalMorningBriefColors.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = MorningBriefDimensions.pagePadding)
            .testTag("offline-banner"),
        shape = RoundedCornerShape(MorningBriefDimensions.corner),
        color = colors.sunriseSoft,
    ) {
        Row(
            modifier = Modifier.padding(MorningBriefSpacing.compact),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
        ) {
            MBIconVector(
                icon = MBVector.Download,
                color = colors.brandDeep,
                size = 20.dp,
                contentDescription = "内容同步状态",
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xxs),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary,
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            }
        }
    }
}

@Composable
fun MBChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
) {
    val colors = LocalMorningBriefColors.current
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .selectable(
                selected = selected,
                enabled = enabled,
                role = Role.Tab,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.heightIn(min = 32.dp),
            color = if (selected) colors.brandSoft else Color.Transparent,
            shape = RoundedCornerShape(MorningBriefDimensions.cornerPill),
        ) {
            Row(
                modifier = Modifier.padding(
                    horizontal = MorningBriefSpacing.compact,
                    vertical = MorningBriefSpacing.xs,
                ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xs),
            ) {
                leading?.invoke()
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = when {
                        !enabled -> colors.textSecondary.copy(alpha = 0.45f)
                        selected -> colors.brand
                        else -> colors.textSecondary
                    },
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
fun MBSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    subtitle: String? = null,
) {
    val colors = LocalMorningBriefColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = MorningBriefDimensions.pagePadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
            }
        }
        if (action != null && onAction != null) {
            Text(
                text = action,
                style = MaterialTheme.typography.labelLarge,
                color = colors.textSecondary,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clickable(onClick = onAction)
                    .padding(horizontal = MorningBriefSpacing.sm, vertical = MorningBriefSpacing.compact),
            )
        }
    }
}

@Composable
fun MBHeroCard(
    modifier: Modifier = Modifier,
    cover: (@Composable BoxScope.() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val colors = LocalMorningBriefColors.current
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(MorningBriefDimensions.corner),
        colors = CardDefaults.cardColors(containerColor = colors.card),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        listOf(colors.heroStart, colors.heroEnd, colors.brand),
                    ),
                )
                .heightIn(min = 200.dp),
        ) {
            cover?.invoke(this)
            Box(modifier = Modifier.fillMaxWidth().padding(MorningBriefSpacing.md)) {
                content()
            }
        }
    }
}

@Composable
fun MBContinueCard(
    title: String,
    subtitle: String,
    progress: Float,
    remaining: String?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onContinue: () -> Unit,
    leading: (@Composable () -> Unit)? = null,
) {
    val colors = LocalMorningBriefColors.current
    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(MorningBriefDimensions.corner),
        colors = CardDefaults.cardColors(containerColor = colors.card),
    ) {
        Row(
            modifier = Modifier.padding(MorningBriefSpacing.compact),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            leading?.invoke()
            Spacer(Modifier.width(MorningBriefSpacing.compact))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xs)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (remaining != null) {
                        Text("剩 $remaining", style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
                    }
                }
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary, maxLines = 1)
                MBProgressBar(progress = progress)
            }
            Spacer(Modifier.width(MorningBriefSpacing.sm))
            Surface(
                shape = RoundedCornerShape(MorningBriefDimensions.cornerPill),
                color = colors.brand,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clickable(onClick = onContinue),
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = MorningBriefSpacing.compact, vertical = MorningBriefSpacing.xs),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("继续", style = MaterialTheme.typography.labelLarge, color = colors.onBrand)
                }
            }
        }
    }
}

@Composable
fun MBStoryRow(
    title: String,
    meta: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    leading: @Composable () -> Unit,
    trailing: @Composable () -> Unit = { MBShortArrow() },
) {
    val colors = LocalMorningBriefColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .background(colors.card)
            .padding(horizontal = MorningBriefDimensions.pagePadding, vertical = MorningBriefSpacing.compact),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Spacer(Modifier.width(MorningBriefSpacing.compact))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xxs)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(meta, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary, maxLines = 1)
        }
        trailing()
    }
}

@Composable
fun MBUpdateCard(
    title: String,
    meta: String,
    progress: Float,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    leading: @Composable () -> Unit,
    statusText: String? = null,
) {
    val colors = LocalMorningBriefColors.current
    val shape = remember { RoundedCornerShape(MorningBriefDimensions.corner) }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.card)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(MorningBriefSpacing.compact),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            leading()
            Spacer(Modifier.width(MorningBriefSpacing.compact))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xs)) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!statusText.isNullOrBlank()) {
                    Text(statusText, style = MaterialTheme.typography.labelMedium, color = colors.brand)
                }
            }
            MBProgressRing(progress = progress)
        }
    }
}

@Composable
fun MBProgressRing(
    progress: Float,
    modifier: Modifier = Modifier,
    size: Dp = MorningBriefDimensions.progressRing,
) {
    val colors = LocalMorningBriefColors.current
    val value = progress.coerceIn(0f, 1f)
    Spacer(
        modifier = modifier
            .size(size)
            .drawWithCache {
                val strokeWidth = MorningBriefDimensions.progressRingStroke.toPx()
                val trackStroke = Stroke(strokeWidth)
                val progressStroke = Stroke(strokeWidth, cap = StrokeCap.Round)
                val arcSize = Size(this.size.width - strokeWidth, this.size.height - strokeWidth)
                val topLeft = Offset(strokeWidth / 2f, strokeWidth / 2f)
                val dotRadius = 3.5.dp.toPx()
                val activeColor = colors.brand
                val inactiveDotColor = colors.dividerStrong
                onDrawBehind {
                    drawArc(
                        color = colors.divider,
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = trackStroke,
                    )
                    if (value > 0f) {
                        drawArc(
                            color = activeColor,
                            startAngle = -90f,
                            sweepAngle = 360f * value,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = progressStroke,
                        )
                    }
                    // 中心圆点直接在同一张 Canvas 绘制，避免每行多一个 Box 布局/背景节点。
                    drawCircle(
                        color = if (value > 0f) activeColor else inactiveDotColor,
                        radius = dotRadius,
                        center = center,
                    )
                }
            },
    )
}

@Composable
fun MBProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    color: Color? = null,
) {
    val resolvedColor = color ?: LocalMorningBriefColors.current.sunrise
    LinearProgressIndicator(
        progress = { progress.coerceIn(0f, 1f) },
        modifier = modifier
            .fillMaxWidth()
            .height(MorningBriefDimensions.progressHeight),
        color = resolvedColor,
        trackColor = LocalMorningBriefColors.current.divider,
        strokeCap = StrokeCap.Round,
    )
}

@Composable
fun MBMiniPlayer(
    title: String,
    status: String,
    progress: Float,
    modifier: Modifier = Modifier,
    cover: @Composable () -> Unit,
    onClick: () -> Unit,
    onToggle: () -> Unit,
    isPlaying: Boolean,
    onNext: (() -> Unit)? = null,
    onPrevious: (() -> Unit)? = null,
    sharedElementKey: String? = null,
    sharedAnimatedVisibilityScope: AnimatedVisibilityScope? = null,
) {
    val colors = LocalMorningBriefColors.current
    val coverSharedModifier = if (sharedElementKey != null) {
        Modifier.mbSharedBounds("$sharedElementKey-cover", sharedAnimatedVisibilityScope)
    } else {
        Modifier
    }
    val titleSharedModifier = if (sharedElementKey != null) {
        Modifier.mbSharedBounds("$sharedElementKey-title", sharedAnimatedVisibilityScope)
    } else {
        Modifier
    }
    // 播放进度高频更新会触发父级重组；手势协程不能因为回调实例变化而重启。
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnNext by rememberUpdatedState(onNext)
    val currentOnPrevious by rememberUpdatedState(onPrevious)
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = colors.card,
    ) {
        Column(modifier = Modifier.testTag("mini-player")) {
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(MorningBriefDimensions.progressHeight),
                color = colors.sunrise,
                trackColor = colors.divider,
                strokeCap = StrokeCap.Round,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = MorningBriefDimensions.miniPlayerHeight)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            // 在 Initial 阶段接管纵向/横向拖动，避免子级 clickable 先消费
                            // 手势导致上滑被列表滚动或点击吞掉。轻点仍交给子级处理。
                            val down = awaitFirstDown(
                                requireUnconsumed = false,
                                pass = PointerEventPass.Initial,
                            )
                            var dx = 0f
                            var dy = 0f
                            var dragging = false
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (change.changedToUpIgnoreConsumed()) break
                                val delta = change.positionChange()
                                dx += delta.x
                                dy += delta.y
                                if (!dragging) {
                                    dragging = abs(dx) > viewConfiguration.touchSlop ||
                                        abs(dy) > viewConfiguration.touchSlop
                                }
                                if (dragging) change.consume()
                            }
                            if (dragging) {
                                val upThreshold = 48.dp.toPx()
                                val horizontalThreshold = 72.dp.toPx()
                                when {
                                    dy <= -upThreshold && abs(dy) > abs(dx) -> currentOnClick()
                                    abs(dx) >= horizontalThreshold && abs(dx) > abs(dy) -> {
                                        if (dx < 0f) currentOnNext?.invoke() else currentOnPrevious?.invoke()
                                    }
                                }
                            }
                        }
                    }
                    .testTag("mini-player")
                    .semantics {
                        contentDescription =
                            "迷你播放器，$status，$title；上滑打开播放器，左滑下一集，右滑上一集"
                    }
                    .padding(horizontal = MorningBriefSpacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("mini-player-open")
                        .clickable(onClick = onClick),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(modifier = coverSharedModifier) { cover() }
                        Spacer(Modifier.width(MorningBriefSpacing.compact))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                title,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = titleSharedModifier.testTag("mini-player-title"),
                            )
                            Text(
                                status,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("mini-player-status"),
                            )
                        }
                    }
                }
                MBControlButton(
                    isPlaying = isPlaying,
                    onClick = onToggle,
                    contentDescription = if (isPlaying) "暂停播放" else "继续播放",
                )
                if (onNext != null) {
                    Spacer(Modifier.width(MorningBriefSpacing.xs))
                    MBControlButton(
                        icon = MBIcon.Next,
                        isPlaying = false,
                        onClick = onNext,
                        contentDescription = "下一集",
                    )
                }
            }
        }
    }
}

@Composable
fun MBControlButton(
    isPlaying: Boolean,
    onClick: () -> Unit,
    contentDescription: String,
    icon: MBVector = if (isPlaying) MBIcon.Pause else MBIcon.Play,
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .semantics { this.contentDescription = contentDescription }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        MBIconVector(icon = icon, color = LocalMorningBriefColors.current.textPrimary, size = 22.dp)
    }
}

@Composable
fun MBShortArrow(modifier: Modifier = Modifier) {
    val arrowColor = LocalMorningBriefColors.current.dividerStrong
    Canvas(modifier.size(16.dp)) {
        val stroke = 1.6.dp.toPx()
        drawLine(
            color = arrowColor,
            start = Offset(size.width * 0.2f, size.height * 0.1f),
            end = Offset(size.width * 0.8f, size.height * 0.5f),
            strokeWidth = stroke,
        )
        drawLine(
            color = arrowColor,
            start = Offset(size.width * 0.8f, size.height * 0.5f),
            end = Offset(size.width * 0.2f, size.height * 0.9f),
            strokeWidth = stroke,
        )
    }
}

@Composable
fun MBSettingRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    danger: Boolean = false,
    trailing: @Composable (() -> Unit)? = null,
) {
    val colors = LocalMorningBriefColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = MorningBriefSpacing.md, vertical = MorningBriefSpacing.compact),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xxs)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (danger) colors.danger else colors.textPrimary,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
            }
        }
        trailing?.invoke()
    }
}

@Composable
fun MBStatCard(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val colors = LocalMorningBriefColors.current
    Column(
        modifier = modifier
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = MorningBriefSpacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, style = MaterialTheme.typography.titleLarge, color = colors.textPrimary)
        Text(label, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
    }
}

@Composable
fun MBToast(message: String, modifier: Modifier = Modifier) {
    val colors = LocalMorningBriefColors.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(MorningBriefDimensions.cornerPill),
        color = colors.textPrimary.copy(alpha = 0.92f),
    ) {
        Text(
            message,
            modifier = Modifier.padding(horizontal = MorningBriefSpacing.md, vertical = MorningBriefSpacing.sm),
            style = MaterialTheme.typography.labelLarge,
            color = colors.card,
        )
    }
}

@Composable
fun MBEmptyState(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    contentPadding: Dp = MorningBriefSpacing.xl,
) {
    val colors = LocalMorningBriefColors.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(contentPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
        if (action != null && onAction != null) {
            Surface(
                shape = RoundedCornerShape(MorningBriefDimensions.cornerPill),
                color = colors.brandSoft,
                modifier = Modifier.clickable(onClick = onAction),
            ) {
                Text(
                    action,
                    modifier = Modifier.padding(horizontal = MorningBriefSpacing.md, vertical = MorningBriefSpacing.sm),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.brand,
                )
            }
        }
    }
}

/** 无封面时的品牌占位：频道渐变 + 首字 + 同心圆纹理，首页/详情/更新共用。 */
@Composable
fun MBCoverArtwork(
    coverUrl: String?,
    iconUrl: String?,
    label: String,
    seed: String,
    modifier: Modifier = Modifier,
    corner: Dp = MorningBriefDimensions.corner,
    textSize: Int = 20,
) {
    val cover = coverUrl?.takeIf { it.isNotBlank() }
    val icon = iconUrl?.takeIf { it.isNotBlank() }
    val shape = remember(corner) { RoundedCornerShape(corner) }
    when {
        cover != null -> {
            var coverFailed by remember(cover) { mutableStateOf(false) }
            when {
                !coverFailed -> Box(modifier = modifier.clip(shape)) {
                    // 网络封面加载期间先显示品牌占位，避免首屏出现空白闪烁。
                    MBCoverPlaceholder(
                        label = label,
                        seed = seed,
                        modifier = Modifier.matchParentSize(),
                        corner = corner,
                        textSize = textSize,
                    )
                    AsyncImage(
                        model = cover,
                        contentDescription = null,
                        modifier = Modifier.matchParentSize(),
                        contentScale = ContentScale.Crop,
                        onError = { coverFailed = true },
                    )
                }
                icon != null -> {
                    var iconFailed by remember(icon) { mutableStateOf(false) }
                    if (!iconFailed) {
                        Box(modifier = modifier.clip(shape)) {
                            MBCoverPlaceholder(
                                label = label,
                                seed = seed,
                                modifier = Modifier.matchParentSize(),
                                corner = corner,
                                textSize = textSize,
                            )
                            AsyncImage(
                                model = icon,
                                contentDescription = "${label.ifBlank { seed }}频道图标",
                                modifier = Modifier.matchParentSize(),
                                contentScale = ContentScale.Crop,
                                onError = { iconFailed = true },
                            )
                        }
                    } else {
                        MBCoverPlaceholder(
                            label = label,
                            seed = seed,
                            modifier = modifier,
                            corner = corner,
                            textSize = textSize,
                        )
                    }
                }
                else -> MBCoverPlaceholder(
                    label = label,
                    seed = seed,
                    modifier = modifier,
                    corner = corner,
                    textSize = textSize,
                )
            }
        }
        // T07188：封面缺省/加载失败时先用频道图标兜底，最后才落到品牌渐变占位。
        icon != null -> {
            var iconFailed by remember(icon) { mutableStateOf(false) }
            if (!iconFailed) {
                Box(modifier = modifier.clip(shape)) {
                    MBCoverPlaceholder(
                        label = label,
                        seed = seed,
                        modifier = Modifier.matchParentSize(),
                        corner = corner,
                        textSize = textSize,
                    )
                    AsyncImage(
                        model = icon,
                        contentDescription = "${label.ifBlank { seed }}频道图标",
                        modifier = Modifier.matchParentSize(),
                        contentScale = ContentScale.Crop,
                        onError = { iconFailed = true },
                    )
                }
            } else {
                MBCoverPlaceholder(
                    label = label,
                    seed = seed,
                    modifier = modifier,
                    corner = corner,
                    textSize = textSize,
                )
            }
        }
        else -> MBCoverPlaceholder(
            label = label,
            seed = seed,
            modifier = modifier,
            corner = corner,
            textSize = textSize,
        )
    }
}

@Composable
fun MBCoverPlaceholder(
    label: String,
    seed: String,
    modifier: Modifier = Modifier,
    corner: Dp = MorningBriefDimensions.corner,
    textSize: Int = 20,
) {
    val colors = LocalMorningBriefColors.current
    val brush = remember(seed, colors) {
        Brush.linearGradient(morningBriefCoverPalette(seed, colors))
    }
    val textStyle = MaterialTheme.typography.headlineMedium
    val placeholderTextStyle = remember(textStyle, textSize) {
        textStyle.copy(fontSize = textSize.sp)
    }
    val displayLabel = remember(label) { coverLabel(label) }
    Box(
        modifier = modifier
            .drawWithCache {
                val radius = size.minDimension * 0.32f
                val center = Offset(size.width * 0.78f, size.height * 0.2f)
                val stroke = Stroke(1.dp.toPx())
                val ringStrong = colors.heroInk.copy(alpha = 0.16f)
                val ringSoft = colors.heroInk.copy(alpha = 0.10f)
                val cornerPx = corner.toPx()
                val cornerRadius = CornerRadius(cornerPx, cornerPx)
                onDrawBehind {
                    // 直接绘制圆角矩形，避免每行一个 clip graphicsLayer。
                    drawRoundRect(brush = brush, cornerRadius = cornerRadius)
                    drawCircle(color = ringStrong, radius = radius, center = center, style = stroke)
                    drawCircle(color = ringSoft, radius = radius * 1.55f, center = center, style = stroke)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = displayLabel,
            style = placeholderTextStyle,
            color = colors.heroInk,
        )
    }
}

private fun coverLabel(label: String): String {
    val trimmed = label.trim()
    if (trimmed.isEmpty()) return "M"
    return if (trimmed.all { it.code < 128 }) trimmed.take(2) else trimmed.take(1)
}

private fun morningBriefCoverPalette(seed: String, colors: MorningBriefSemanticColors): List<Color> =
    when (seed.lowercase()) {
        "tech", "科技", "ai", "科技前沿" -> listOf(colors.brandDeep, colors.brand, colors.brand.copy(alpha = 0.72f))
        "city", "城市", "城市观察" -> listOf(
            MorningBriefCoverColors.CityStart,
            MorningBriefCoverColors.CityMid,
            MorningBriefCoverColors.CityEnd,
        )
        "business", "商业", "商业慢慢说" -> listOf(
            MorningBriefCoverColors.BusinessStart,
            MorningBriefCoverColors.BusinessMid,
            MorningBriefCoverColors.BusinessEnd,
        )
        "science", "科学", "科学现场" -> listOf(
            MorningBriefCoverColors.ScienceStart,
            MorningBriefCoverColors.ScienceMid,
            MorningBriefCoverColors.ScienceEnd,
        )
        else -> listOf(colors.brandDeep, colors.brand, colors.brand.copy(alpha = 0.7f))
    }

