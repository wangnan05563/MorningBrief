package com.morningbrief.app

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

data class UpdateInfo(
    val latestVersionCode: Long,
    val minSupportedVersionCode: Long,
    val downloadUrl: String,
    val expectedSignatureSha256: String,
)

/**
 * T06375：本地清单驱动的版本检查原型。生产应改为 HTTPS 远端清单；
 * 当前通过 assets/update-manifest.json 提供版本门槛，debug 可置演示强制更新。
 */
class UpdateManager(private val context: Context) {
    private val prefs = context.getSharedPreferences("update_manager", Context.MODE_PRIVATE)

    fun currentVersionCode(): Long = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        if (android.os.Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
    }.getOrDefault(0L)

    fun manifest(): UpdateInfo = runCatching {
        val json = JSONObject(context.assets.open("update-manifest.json").bufferedReader().use { it.readText() })
        UpdateInfo(
            latestVersionCode = json.optLong("latestVersionCode", currentVersionCode()),
            minSupportedVersionCode = json.optLong("minSupportedVersionCode", 1L),
            downloadUrl = json.optString("downloadUrl"),
            expectedSignatureSha256 = json.optString("expectedSignatureSha256"),
        )
    }.getOrDefault(UpdateInfo(currentVersionCode(), 1L, "", ""))

    fun setDemoForceUpdate(value: Boolean) = prefs.edit().putBoolean(KEY_FORCE, value).apply()

    fun isDemoForceUpdate(): Boolean = prefs.getBoolean(KEY_FORCE, false)

    fun shouldBlock(): Boolean {
        val info = manifest()
        return isDemoForceUpdate() || currentVersionCode() < info.minSupportedVersionCode
    }

    fun downloadUrl(): String = manifest().downloadUrl

    fun verifyCurrentApk(): Boolean {
        val expected = manifest().expectedSignatureSha256
        if (expected.isBlank()) return false
        return ApkVerifier.signatureSha256(context, context.applicationInfo.sourceDir) == expected.lowercase()
    }

    private companion object {
        const val KEY_FORCE = "demo_force_update"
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
