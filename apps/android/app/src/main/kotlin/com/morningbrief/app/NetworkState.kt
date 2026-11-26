package com.morningbrief.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

private fun hasInternet(manager: ConnectivityManager?): Boolean {
    val network = manager?.activeNetwork ?: return false
    val caps = manager.getNetworkCapabilities(network) ?: return false
    return caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
}

/** 观察默认网络是否可用；离线时用于隐藏下载/评论等依赖网络的入口。 */
@Composable
fun rememberNetworkAvailable(): Boolean {
    val context = LocalContext.current
    val manager = remember(context) {
        context.getSystemService(ConnectivityManager::class.java)
    }
    var available by remember(manager) {
        // 初值先假定在线，真实状态由后台协程/回调立即校正，避免主线程查 Connectivity 卡顿。
        mutableStateOf(true)
    }
    LaunchedEffect(manager) {
        while (isActive) {
            val value = withContext(Dispatchers.IO) { hasInternet(manager) }
            available = value
            delay(2_000)
        }
    }
    DisposableEffect(manager) {
        if (manager == null) {
            return@DisposableEffect onDispose { }
        }
        val main = Handler(Looper.getMainLooper())
        val callback = object : ConnectivityManager.NetworkCallback() {
            private fun refresh() {
                val value = hasInternet(manager)
                main.post { available = value }
            }

            override fun onAvailable(network: Network) = refresh()

            override fun onLost(network: Network) = refresh()

            override fun onUnavailable() = refresh()
        }
        runCatching { manager.registerDefaultNetworkCallback(callback) }
        onDispose { runCatching { manager.unregisterNetworkCallback(callback) } }
    }
    return available
}
