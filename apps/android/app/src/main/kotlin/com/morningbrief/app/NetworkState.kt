package com.morningbrief.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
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

data class NetworkStatus(
    val available: Boolean = true,
    val isWifi: Boolean = false,
)

private fun readStatus(manager: ConnectivityManager?): NetworkStatus {
    val network = manager?.activeNetwork ?: return NetworkStatus(available = false)
    val caps = manager.getNetworkCapabilities(network) ?: return NetworkStatus(available = false)
    return NetworkStatus(
        available = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
        isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
    )
}

/** 观察默认网络可用性与 Wi-Fi 传输；离线时用于隐藏依赖网络的入口，非 Wi-Fi 时用于晨听策略。 */
@Composable
fun rememberNetworkStatus(): NetworkStatus {
    val context = LocalContext.current
    val manager = remember(context) {
        context.getSystemService(ConnectivityManager::class.java)
    }
    var status by remember(manager) {
        // 初值先假定在线，真实状态由后台协程/回调立即校正，避免主线程查 Connectivity 卡顿。
        mutableStateOf(NetworkStatus())
    }
    LaunchedEffect(manager) {
        while (isActive) {
            status = withContext(Dispatchers.IO) { readStatus(manager) }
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
                val value = readStatus(manager)
                main.post { status = value }
            }

            override fun onAvailable(network: Network) = refresh()

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities,
            ) = refresh()

            override fun onLost(network: Network) = refresh()

            override fun onUnavailable() = refresh()
        }
        runCatching { manager.registerDefaultNetworkCallback(callback) }
        onDispose { runCatching { manager.unregisterNetworkCallback(callback) } }
    }
    return status
}
