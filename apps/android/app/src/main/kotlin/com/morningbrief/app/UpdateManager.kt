package com.morningbrief.app

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class UpdateInfo(
    val latestVersionCode: Long,
    val minSupportedVersionCode: Long,
    val downloadUrl: String,
    val expectedSignatureSha256: String,
    val sha256: String = "",
)

/**
 * T06375：远端清单驱动的版本检查与更新。
 *
 * 启动时先读取本地缓存/内置清单快速阻断，再异步刷新 [BuildConfig.UPDATE_MANIFEST_URL]
 * 的远端清单；下载 APK 后同时校验文件 SHA-256（清单提供时）和签名证书指纹，任一不一致
 * 都不会交给系统安装器。清单地址通过构建参数 `-Pmorningbrief.updateManifestUrl=...`
 * 覆盖，代码里不散落环境判断。
 */
class UpdateManager(private val context: Context) {
    private val prefs = context.getSharedPreferences("update_manager", Context.MODE_PRIVATE)

    fun currentVersionCode(): Long = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
    }.getOrDefault(0L)

    /** 同步读取当前生效清单：远端缓存优先，其次内置 assets；都不可用时退化为当前版本。 */
    fun manifest(): UpdateInfo {
        val cached = prefs.getString(KEY_REMOTE_MANIFEST, null)
        if (cached != null) {
            parseManifest(cached)?.let { return it }
        }
        return localManifest()
    }

    /** 拉取远端清单并缓存。网络/格式异常时保留原清单，不把失败伪装成“已是最新”。 */
    suspend fun refreshManifest(): UpdateInfo = withContext(Dispatchers.IO) {
        val remoteRaw = runCatching { fetchRemoteManifest() }.getOrNull()
        val remote = remoteRaw?.let(::parseManifest)
        if (remoteRaw != null && remote != null && remote.latestVersionCode >= localManifest().latestVersionCode) {
            prefs.edit().putString(KEY_REMOTE_MANIFEST, remoteRaw).apply()
            remote
        } else {
            manifest()
        }
    }

    fun setDemoForceUpdate(value: Boolean) = prefs.edit().putBoolean(KEY_FORCE, value).apply()

    fun isDemoForceUpdate(): Boolean = prefs.getBoolean(KEY_FORCE, false)

    fun shouldBlock(info: UpdateInfo = manifest()): Boolean =
        isDemoForceUpdate() || currentVersionCode() < info.minSupportedVersionCode

    fun hasUpdate(info: UpdateInfo = manifest()): Boolean = currentVersionCode() < info.latestVersionCode

    fun downloadUrl(): String = manifest().downloadUrl

    fun verifyCurrentApk(): Boolean {
        val expected = manifest().expectedSignatureSha256
        if (expected.isBlank()) return false
        return ApkVerifier.signatureSha256(context, context.applicationInfo.sourceDir) == expected.lowercase()
    }

    /**
     * 下载更新包并做完整性/来源校验。任何一步失败都会抛出异常并清理半成品。
     * 调用方必须在协程中执行；进度回调可能在 IO 线程触发。
     */
    suspend fun downloadAndVerify(
        info: UpdateInfo,
        onProgress: (downloaded: Long, total: Long) -> Unit = { _, _ -> },
    ): File = withContext(Dispatchers.IO) {
        require(info.downloadUrl.startsWith("https://") || isLocalDebugUrl(info.downloadUrl)) {
            "更新地址必须使用 HTTPS"
        }
        require(info.expectedSignatureSha256.isNotBlank()) { "更新清单缺少签名指纹，已拒绝下载" }

        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val target = File(dir, "MorningBrief-update.apk")
        val part = File(dir, "MorningBrief-update.apk.part")
        target.delete()
        part.delete()
        try {
            val connection = (URL(info.downloadUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 20_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "MorningBrief-Android/${BuildConfig.VERSION_NAME}")
            }
            val response = connection.responseCode
            if (response !in 200..299) error("更新服务器返回 HTTP $response")
            val total = connection.contentLengthLong
            connection.inputStream.use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(8192)
                    var downloaded = 0L
                    var lastNotified = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val step = if (total > 0) (total / 50).coerceAtLeast(1) else 256 * 1024
                        if (downloaded - lastNotified >= step || (total > 0 && downloaded >= total)) {
                            lastNotified = downloaded
                            onProgress(downloaded, total)
                        }
                    }
                    output.flush()
                }
            }
            val actualBytes = part.length()
            Log.i(TAG, "download finished bytes=$actualBytes total=$total")
            if (total > 0 && actualBytes != total) error("更新包下载不完整（$actualBytes/$total 字节）")

            if (info.sha256.isNotBlank()) {
                val actual = ApkVerifier.sha256(part).lowercase()
                if (actual != info.sha256.lowercase()) {
                    error("更新包 SHA-256 不一致，已拒绝安装")
                }
            }
            val actualSigner = ApkVerifier.signatureSha256(context, part.absolutePath)
                ?: error("无法读取更新包签名")
            if (actualSigner.lowercase() != info.expectedSignatureSha256.lowercase()) {
                error("更新包签名指纹不匹配，已拒绝安装")
            }
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            target
        } catch (t: Throwable) {
            part.delete()
            target.delete()
            throw t
        }
    }

    /** 打开系统安装器；未授予“安装未知应用”时先跳转授权页并返回 false。 */
    fun installApk(file: File): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return false
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        // 显式指定系统安装器，避免经过 ResolverActivity 后 URI 读权限未传递，安装器解析失败。
        installerPackages().firstOrNull { candidate ->
            runCatching { context.packageManager.getPackageInfo(candidate, 0) }.isSuccess
        }?.let(intent::setPackage)
        context.startActivity(intent)
        return true
    }

    private fun installerPackages(): List<String> = listOf(
        "com.samsung.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.android.packageinstaller",
    )

    private fun localManifest(): UpdateInfo = runCatching {
        val raw = context.assets.open("update-manifest.json").bufferedReader().use { it.readText() }
        parseManifest(raw) ?: fallbackManifest()
    }.getOrDefault(fallbackManifest())

    /** 仅 debug 允许经 adb reverse 的 localhost 下载，release 始终强制 HTTPS。 */
    private fun isLocalDebugUrl(url: String): Boolean =
        BuildConfig.DEBUG && (
            url.startsWith("http://127.0.0.1:") ||
                url.startsWith("http://localhost:")
            )

    private fun fallbackManifest() = UpdateInfo(currentVersionCode(), 1L, "", "", "")

    private fun parseManifest(raw: String): UpdateInfo? = runCatching {
        val json = JSONObject(raw)
        UpdateInfo(
            latestVersionCode = json.optLong("latestVersionCode", currentVersionCode()),
            minSupportedVersionCode = json.optLong("minSupportedVersionCode", 1L),
            downloadUrl = json.optString("downloadUrl"),
            expectedSignatureSha256 = json.optString("expectedSignatureSha256"),
            sha256 = json.optString("sha256"),
        )
    }.getOrNull()

    private fun fetchRemoteManifest(): String {
        val connection = (URL(BuildConfig.UPDATE_MANIFEST_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5_000
            readTimeout = 5_000
            instanceFollowRedirects = true
            setRequestProperty("Cache-Control", "no-cache")
        }
        return try {
            val response = connection.responseCode
            if (response !in 200..299) error("manifest HTTP $response")
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val TAG = "UpdateManager"
        const val KEY_FORCE = "demo_force_update"
        const val KEY_REMOTE_MANIFEST = "remote_manifest"
    }
}

object ApkVerifier {
    fun sha256(file: File): String = MessageDigest.getInstance("SHA-256").run {
        file.inputStream().use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                update(buffer, 0, read)
            }
        }
        digest().joinToString("") { "%02x".format(it) }
    }

    @Suppress("DEPRECATION")
    fun signatureSha256(context: Context, apkPath: String): String? = runCatching {
        val info = context.packageManager.getPackageArchiveInfo(
            apkPath,
            PackageManager.GET_SIGNING_CERTIFICATES,
        ) ?: return@runCatching null
        val signer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners?.firstOrNull()
        } else {
            info.signatures?.firstOrNull()
        } ?: return@runCatching null
        MessageDigest.getInstance("SHA-256").run {
            update(signer.toByteArray())
            digest().joinToString("") { "%02x".format(it) }
        }
    }.getOrNull()
}
