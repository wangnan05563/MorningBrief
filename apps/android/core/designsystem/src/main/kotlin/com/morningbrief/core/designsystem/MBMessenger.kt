package com.morningbrief.core.designsystem

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * T07182：全局轻提示出口。
 *
 * 所有页面反馈统一走 Scaffold 级 Snackbar：可撤销操作带一个动作按钮，
 * 普通通知只展示短文案；禁止页面各自弹 Toast，避免真机/模拟器上提示重叠或丢失。
 */
class MBMessenger(
    private val hostState: SnackbarHostState,
    private val scope: CoroutineScope,
) {
    fun show(
        message: String,
        actionLabel: String? = null,
        onAction: (() -> Unit)? = null,
        long: Boolean = false,
    ) {
        if (message.isBlank()) return
        scope.launch {
            val result = hostState.showSnackbar(
                message = message,
                actionLabel = actionLabel,
                withDismissAction = actionLabel == null,
                duration = if (long || actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) onAction?.invoke()
        }
    }
}

val LocalMBMessenger = staticCompositionLocalOf<MBMessenger?> { null }
