package com.morningbrief.core.data.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.morningbrief.core.network.TokenPair
import com.morningbrief.core.network.TokenStore

/**
 * Token 只允许落到 Android Keystore 保护的 EncryptedSharedPreferences。
 * 任何设置、用户信息、openid 都不得写入 DataStore 明文（见 NFR-SEC-02）。
 */
class EncryptedTokenStore(
    context: Context,
    fileName: String = FILE_NAME,
) : TokenStore {
    private val appContext = context.applicationContext
    private val prefs: SharedPreferences by lazy {
        val masterKey = MasterKey.Builder(appContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            appContext,
            fileName,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    @Synchronized
    override fun accessToken(): String? = prefs.getString(KEY_ACCESS, null)

    @Synchronized
    override fun refreshToken(): String? = prefs.getString(KEY_REFRESH, null)

    @Synchronized
    override fun save(tokens: TokenPair) {
        val expiresAt = tokens.expiresInSeconds?.let { System.currentTimeMillis() + it * 1000 }
        prefs.edit()
            .putString(KEY_ACCESS, tokens.accessToken)
            .putString(KEY_REFRESH, tokens.refreshToken)
            .putLong(KEY_EXPIRES_AT, expiresAt ?: 0L)
            .apply()
    }

    @Synchronized
    override fun clear() {
        prefs.edit().clear().apply()
    }

    @Synchronized
    fun saveOpenId(openId: String) {
        prefs.edit().putString(KEY_OPEN_ID, openId).apply()
    }

    @Synchronized
    fun openId(): String? = prefs.getString(KEY_OPEN_ID, null)

    @Synchronized
    fun expiresAt(): Long = prefs.getLong(KEY_EXPIRES_AT, 0L)

    companion object {
        const val FILE_NAME = "morningbrief_secure_tokens"
        const val KEY_ACCESS = "access_token"
        const val KEY_REFRESH = "refresh_token"
        const val KEY_EXPIRES_AT = "token_expires_at"
        const val KEY_OPEN_ID = "openid"
    }
}
