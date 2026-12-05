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
    private val now: () -> Long = System::currentTimeMillis,
) {
    private var lastKey: String? = null
    private var lastAt: Long = 0L

    /** 同一提示键 10 秒内只展示一次；错误提示以错误码作为 key。 */
    internal fun shouldShow(key: String, at: Long = now()): Boolean {
        if (key == lastKey && at - lastAt < DEDUPE_WINDOW_MS) return false
        lastKey = key
        lastAt = at
        return true
    }

    fun show(
        message: String,
        actionLabel: String? = null,
        onAction: (() -> Unit)? = null,
        long: Boolean = false,
    ) {
        if (message.isBlank() || !shouldShow(message)) return
        showInternal(message, actionLabel, onAction, long)
    }

    /** 错误统一带错误码与重试动作；同错误码 10 秒内去重。 */
    fun showError(
        code: String,
        message: String,
        onRetry: (() -> Unit)? = null,
    ) {
        if (message.isBlank() || !shouldShow("error:$code")) return
        showInternal(
            message = "$message（$code）",
            actionLabel = if (onRetry != null) "重试" else null,
            onAction = onRetry,
            long = true,
        )
    }

    private fun showInternal(
        message: String,
        actionLabel: String?,
        onAction: (() -> Unit)?,
        long: Boolean,
    ) {
        scope.launch {
            // 全局上限 1 条：新消息直接替换当前消息，避免连续操作形成排队。
            hostState.currentSnackbarData?.dismiss()
            val result = hostState.showSnackbar(
                message = message,
                actionLabel = actionLabel,
                withDismissAction = actionLabel == null,
                duration = if (long || actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) onAction?.invoke()
        }
    }

    companion object {
        internal const val DEDUPE_WINDOW_MS = 10_000L
    }
}

val LocalMBMessenger = staticCompositionLocalOf<MBMessenger?> { null }
