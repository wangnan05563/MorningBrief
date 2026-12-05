package com.morningbrief.core.designsystem

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/**
 * T07201：共享元素作用域。
 *
 * SharedTransitionLayout 包住 Scaffold 后，页面与底部迷你播放器处在同一作用域；
 * 各 NavHost 目的地再把自身的 AnimatedVisibilityScope 注入，封面/标题即可跨页面连续过渡。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
val LocalMBSharedTransitionScope = staticCompositionLocalOf<SharedTransitionScope?> { null }

@OptIn(ExperimentalSharedTransitionApi::class)
val LocalMBAnimatedVisibilityScope = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

/** 把 NavHost 目的地的 AnimatedVisibilityScope 提供给页面内部的共享元素。 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun MBProvideNavTransitionScope(
    scope: AnimatedVisibilityScope,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalMBAnimatedVisibilityScope provides scope, content = content)
}

/**
 * 给元素挂上共享边界。缺少作用域时原样返回，不影响预览/单测。
 *
 * 时长固定 360ms，落在 UI-02/UI-03 要求的 300–400ms 区间；系统“减少动画”会把
 * tween 的 durationScale 归零，等价于直接切换。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.mbSharedBounds(
    key: Any,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    renderInOverlay: Boolean = true,
): Modifier {
    val sharedScope = LocalMBSharedTransitionScope.current ?: return this
    val visibilityScope = animatedVisibilityScope ?: LocalMBAnimatedVisibilityScope.current ?: return this
    return with(sharedScope) {
        this@mbSharedBounds.sharedBounds(
            sharedContentState = rememberSharedContentState(key = key),
            animatedVisibilityScope = visibilityScope,
            boundsTransform = BoundsTransform { _, _ -> tween(360) },
            // 首页 Hero → 详情：封面留在各自父级内绘制，避免放大后的浮层盖住 Hero 标题。
            renderInOverlayDuringTransition = renderInOverlay,
        )
    }
}
