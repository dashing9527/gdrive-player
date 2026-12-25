package com.jackma.driveplayer.data.auth

import android.content.Context
import android.content.SharedPreferences
import com.jackma.driveplayer.BuildConfig
import com.jackma.driveplayer.data.model.OAuthConfig
import com.jackma.driveplayer.data.model.RedirectMode
import org.json.JSONObject

class AuthStorage(private val context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadConfig(): OAuthConfig {
        val savedClientId = prefs.getString(KEY_CLIENT_ID, null)?.trim().orEmpty()
        if (savedClientId.isNotEmpty()) {
            val savedSecret = prefs.getString(KEY_CLIENT_SECRET, "")?.trim().orEmpty()
            val savedMode = parseRedirectMode(prefs.getString(KEY_REDIRECT_MODE, null))
            return OAuthConfig(
                clientId = savedClientId,
                clientSecret = savedSecret,
                redirectMode = savedMode
            )
        }

        loadConfigFromAssets()?.let { return it }

        val defaultClientId = BuildConfig.DEFAULT_OAUTH_CLIENT_ID.trim()
        if (defaultClientId.isNotEmpty()) {
            return OAuthConfig(clientId = defaultClientId)
        }

        return OAuthConfig(clientId = "")
    }

    fun saveConfig(config: OAuthConfig) {
        prefs.edit()
            .putString(KEY_CLIENT_ID, config.clientId.trim())
            .putString(KEY_CLIENT_SECRET, config.clientSecret.trim())
            .putString(KEY_REDIRECT_MODE, config.redirectMode.name)
            .apply()
    }

    fun getAccessToken(): String? = prefs.getString(KEY_ACCESS_TOKEN, null)

    fun getRefreshToken(): String? = prefs.getString(KEY_REFRESH_TOKEN, null)

    fun getExpiresAtMillis(): Long = prefs.getLong(KEY_EXPIRES_AT_MILLIS, 0L)

    fun getUserEmail(): String? = prefs.getString(KEY_USER_EMAIL, null)

    fun saveTokens(
        accessToken: String,
        refreshToken: String?,
        expiresAtMillis: Long
    ) {
        val editor = prefs.edit()
            .putString(KEY_ACCESS_TOKEN, accessToken)
            .putLong(KEY_EXPIRES_AT_MILLIS, expiresAtMillis)
        if (!refreshToken.isNullOrBlank()) {
            editor.putString(KEY_REFRESH_TOKEN, refreshToken)
        }
        editor.apply()
    }

    fun saveUserEmail(email: String?) {
        prefs.edit()
            .putString(KEY_USER_EMAIL, email)
            .apply()
    }

    fun clearTokens() {
        prefs.edit()
            .remove(KEY_ACCESS_TOKEN)
            .remove(KEY_REFRESH_TOKEN)
            .remove(KEY_EXPIRES_AT_MILLIS)
            .remove(KEY_USER_EMAIL)
            .apply()
    }

    private fun loadConfigFromAssets(): OAuthConfig? {
        return try {
            val jsonText = context.assets.open(ASSET_CONFIG_FILE).bufferedReader().use { it.readText() }
            val json = JSONObject(jsonText)
            val clientId = json.optString("clientId")
                .ifBlank { json.optString("client_id") }
                .trim()
            if (clientId.isEmpty()) {
                return null
            }
            val clientSecret = json.optString("clientSecret")
                .ifBlank { json.optString("client_secret") }
                .trim()
            val redirectModeStr = json.optString("redirectMode")
                .ifBlank { json.optString("redirect_mode") }
            OAuthConfig(
                clientId = clientId,
                clientSecret = clientSecret,
                redirectMode = parseRedirectMode(redirectModeStr)
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun parseRedirectMode(raw: String?): RedirectMode {
        return when (raw?.trim()?.uppercase()) {
            RedirectMode.LOOPBACK.name -> RedirectMode.LOOPBACK
            else -> RedirectMode.CUSTOM_SCHEME
        }
    }

    companion object {
        private const val PREFS_NAME = "gdrive_player_auth"
        private const val ASSET_CONFIG_FILE = "oauth_config.json"

        private const val KEY_CLIENT_ID = "client_id"
        private const val KEY_CLIENT_SECRET = "client_secret"
        private const val KEY_REDIRECT_MODE = "redirect_mode"
        private const val KEY_ACCESS_TOKEN = "access_token"
        private const val KEY_REFRESH_TOKEN = "refresh_token"
        private const val KEY_EXPIRES_AT_MILLIS = "expires_at_millis"
        private const val KEY_USER_EMAIL = "user_email"
    }
}
