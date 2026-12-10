package com.morningbrief.app

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.morningbrief.core.designsystem.MorningBriefColors
import com.morningbrief.core.designsystem.MorningBriefFontWeights
import com.morningbrief.core.designsystem.MorningBriefSpacing
import kotlin.math.absoluteValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.morningbrief.core.designsystem.MBIconAction
import com.morningbrief.core.designsystem.MBIconActionStyle
import com.morningbrief.core.designsystem.MBIcon
import com.morningbrief.core.designsystem.MorningBriefDimensions

internal data class OnboardingFeature(
    val eyebrow: String,
    val title: String,
    val body: String,
    val tags: List<String>,
    val accent: Color,
    val glyph: FeatureGlyph,
)

internal enum class FeatureGlyph { Headphones, Download, Sync }

internal val OnboardingFeatures = listOf(
    OnboardingFeature(
        eyebrow = "每天 06:30",
        title = "把世界，听成十分钟",
        body = "AI 汇总新闻、学习与书单，出门前刚好听完。",
        tags = listOf("今日速览", "智能编排"),
        accent = MorningBriefColors.Sunrise,
        glyph = FeatureGlyph.Headphones,
    ),
    OnboardingFeature(
        eyebrow = "弱网也不断",
        title = "离线也从容",
        body = "地铁、跑步、弱网，已下载的节目随时续听。",
        tags = listOf("后台播放", "离线下载"),
        accent = MorningBriefColors.Success,
        glyph = FeatureGlyph.Download,
    ),
    OnboardingFeature(
        eyebrow = "换设备不重找",
        title = "收藏与进度都在",
        body = "登录后同步收听记录，手机和小程序接着听。",
        tags = listOf("多端同步", "继续收听"),
        accent = MorningBriefColors.BrandBlue,
        glyph = FeatureGlyph.Sync,
    ),
)

/**
 * T07037：首启功能介绍走马灯。仅随 OnboardingScreen 首次展示；
 * 完成后由 SettingsDataStore.introSeen 阻断后续启动。
 */
@Composable
internal fun OnboardingFeatureCarousel(
    autoAdvance: Boolean,
    onContinueSetup: () -> Unit,
    onFinish: () -> Unit,
) {
    val pagerState = rememberPagerState(pageCount = { OnboardingFeatures.size })
    val scope = rememberCoroutineScope()
    val current = pagerState.currentPage
    val isLast = current == OnboardingFeatures.lastIndex

    LaunchedEffect(autoAdvance, pagerState.settledPage) {
        if (!autoAdvance) return@LaunchedEffect
        delay(3_000)
        if (pagerState.isScrollInProgress) return@LaunchedEffect
        pagerState.animateScrollToPage((pagerState.settledPage + 1) % OnboardingFeatures.size)
    }

    Column(verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.md)) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxWidth()
                .height(430.dp)
                .testTag("onboarding_carousel"),
            pageSpacing = MorningBriefSpacing.sm,
        ) { page ->
            val offset = (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
            val distance = offset.absoluteValue.coerceIn(0f, 1f)
            FeaturePage(
                feature = OnboardingFeatures[page],
                index = page,
                modifier = Modifier.graphicsLayer {
                    alpha = 1f - distance * 0.22f
                    scaleX = 1f - distance * 0.05f
                    scaleY = 1f - distance * 0.05f
                },
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OnboardingFeatures.indices.forEach { index ->
                val selected = index == current
                val dotWidth by animateDpAsState(
                    targetValue = if (selected) 28.dp else 8.dp,
                    label = "onboarding-dot",
                )
                Box(
                    modifier = Modifier
                        .padding(horizontal = MorningBriefSpacing.xs)
                        .width(dotWidth)
                        .height(8.dp)
                        .background(
                            color = if (selected) MorningBriefColors.BrandBlue else MaterialTheme.colorScheme.surfaceVariant,
                            shape = CircleShape,
                        )
                        .semantics {
                            contentDescription = "第 ${index + 1} 页，共 ${OnboardingFeatures.size} 页"
                        },
                )
            }
        }

        MBIconAction(
            icon = if (isLast) MBIcon.Check else MBIcon.Next,
            contentDescription = if (isLast) "开始使用" else "下一页",
            onClick = {
                if (isLast) {
                    onFinish()
                } else {
                    scope.launch { pagerState.animateScrollToPage(current + 1) }
                }
            },
            style = MBIconActionStyle.Pill,
            modifier = Modifier.fillMaxWidth(),
            pillHeight = 56.dp,
            iconSize = MorningBriefDimensions.iconLg,
            container = MorningBriefColors.BrandBlue,
        )

        if (isLast) {
            MBIconAction(
                icon = MBIcon.Headphones,
                contentDescription = "继续设置常听频道",
                onClick = onContinueSetup,
                modifier = Modifier.fillMaxWidth(),
                tint = MorningBriefColors.BrandBlue,
            )
        }
    }
}

@Composable
private fun FeaturePage(
    feature: OnboardingFeature,
    index: Int,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(28.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(feature.accent.copy(alpha = 0.92f), MorningBriefColors.HeroStart),
                    start = Offset.Zero,
                    end = Offset(1_000f, 1_200f),
                )
            ),
    ) {
        FeatureBackdrop(accent = feature.accent)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(MorningBriefSpacing.lg),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = feature.eyebrow,
                    color = Color.White.copy(alpha = 0.82f),
                    style = MaterialTheme.typography.labelLarge,
                )
                Text(
                    text = "0${index + 1} / 0${OnboardingFeatures.size}",
                    color = Color.White.copy(alpha = 0.72f),
                    style = MaterialTheme.typography.labelMedium,
                )
            }

            FeatureGlyph(feature.glyph, accent = feature.accent)

            Column(verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm)) {
                Text(
                    text = feature.title,
                    color = Color.White,
                    fontSize = 30.sp,
                    lineHeight = 38.sp,
                    fontWeight = MorningBriefFontWeights.bold,
                )
                Text(
                    text = feature.body,
                    color = Color.White.copy(alpha = 0.86f),
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm)) {
                    feature.tags.forEach { tag ->
                        Text(
                            text = tag,
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier
                                .background(Color.White.copy(alpha = 0.16f), CircleShape)
                                .padding(horizontal = MorningBriefSpacing.compact, vertical = MorningBriefSpacing.sm),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FeatureBackdrop(accent: Color) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        drawCircle(
            color = Color.White.copy(alpha = 0.08f),
            radius = size.width * 0.46f,
            center = Offset(size.width * 0.92f, size.height * 0.16f),
        )
        drawCircle(
            color = accent.copy(alpha = 0.45f),
            radius = size.width * 0.26f,
            center = Offset(size.width * 0.9f, size.height * 0.12f),
            style = Stroke(width = 2.dp.toPx()),
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.05f),
            radius = size.width * 0.62f,
            center = Offset(size.width * 0.08f, size.height * 0.96f),
        )
        val sweep = Path().apply {
            moveTo(0f, size.height * 0.74f)
            cubicTo(
                size.width * 0.28f,
                size.height * 0.62f,
                size.width * 0.66f,
                size.height * 0.84f,
                size.width,
                size.height * 0.70f,
            )
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(sweep, Color.Black.copy(alpha = 0.12f))
    }
}

@Composable
private fun FeatureGlyph(glyph: FeatureGlyph, accent: Color) {
    Box(
        modifier = Modifier
            .size(76.dp)
            .background(Color.White.copy(alpha = 0.14f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(42.dp)) {
            val stroke = Stroke(width = 3.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
            val lineColor = Color.White
            when (glyph) {
                FeatureGlyph.Headphones -> {
                    drawArc(
                        color = lineColor,
                        startAngle = 200f,
                        sweepAngle = 140f,
                        useCenter = false,
                        topLeft = Offset(size.width * 0.12f, size.height * 0.12f),
                        size = Size(size.width * 0.76f, size.height * 0.7f),
                        style = stroke,
                    )
                    drawLine(lineColor, Offset(size.width * 0.14f, size.height * 0.52f), Offset(size.width * 0.14f, size.height * 0.8f), 3.dp.toPx())
                    drawLine(lineColor, Offset(size.width * 0.86f, size.height * 0.52f), Offset(size.width * 0.86f, size.height * 0.8f), 3.dp.toPx())
                    drawCircle(accent, radius = size.width * 0.1f, center = Offset(size.width * 0.14f, size.height * 0.84f))
                    drawCircle(accent, radius = size.width * 0.1f, center = Offset(size.width * 0.86f, size.height * 0.84f))
                }
                FeatureGlyph.Download -> {
                    drawLine(lineColor, Offset(size.width * 0.5f, size.height * 0.12f), Offset(size.width * 0.5f, size.height * 0.62f), 3.dp.toPx())
                    drawLine(lineColor, Offset(size.width * 0.5f, size.height * 0.62f), Offset(size.width * 0.3f, size.height * 0.42f), 3.dp.toPx())
                    drawLine(lineColor, Offset(size.width * 0.5f, size.height * 0.62f), Offset(size.width * 0.7f, size.height * 0.42f), 3.dp.toPx())
                    drawArc(
                        color = lineColor,
                        startAngle = 160f,
                        sweepAngle = 220f,
                        useCenter = false,
                        topLeft = Offset(size.width * 0.12f, size.height * 0.3f),
                        size = Size(size.width * 0.76f, size.height * 0.58f),
                        style = stroke,
                    )
                }
                FeatureGlyph.Sync -> {
                    drawArc(
                        color = lineColor,
                        startAngle = 210f,
                        sweepAngle = 120f,
                        useCenter = false,
                        topLeft = Offset(size.width * 0.1f, size.height * 0.14f),
                        size = Size(size.width * 0.8f, size.height * 0.72f),
                        style = stroke,
                    )
                    drawArc(
                        color = lineColor,
                        startAngle = 30f,
                        sweepAngle = 120f,
                        useCenter = false,
                        topLeft = Offset(size.width * 0.1f, size.height * 0.14f),
                        size = Size(size.width * 0.8f, size.height * 0.72f),
                        style = stroke,
                    )
                    drawLine(lineColor, Offset(size.width * 0.82f, size.height * 0.56f), Offset(size.width * 0.82f, size.height * 0.34f), 3.dp.toPx())
                    drawLine(lineColor, Offset(size.width * 0.82f, size.height * 0.34f), Offset(size.width * 0.62f, size.height * 0.34f), 3.dp.toPx())
                    drawLine(lineColor, Offset(size.width * 0.18f, size.height * 0.58f), Offset(size.width * 0.18f, size.height * 0.8f), 3.dp.toPx())
                    drawLine(lineColor, Offset(size.width * 0.18f, size.height * 0.8f), Offset(size.width * 0.38f, size.height * 0.8f), 3.dp.toPx())
                }
            }
        }
    }
}
