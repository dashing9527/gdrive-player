package com.jackma.driveplayer.data.auth

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import com.jackma.driveplayer.data.drive.DriveApiException
import com.jackma.driveplayer.data.model.AuthState
import com.jackma.driveplayer.data.model.OAuthConfig
import com.jackma.driveplayer.data.model.RedirectMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class AuthManager(context: Context) {
    private val storage = AuthStorage(context.applicationContext)
    private val tokenMutex = Mutex()
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var activeServer: LoopbackAuthServer? = null

    @Volatile
    private var pendingRedirectDeferred: CompletableDeferred<Uri?>? = null

    private val _authState = MutableStateFlow<AuthState>(
        if (isSignedIn()) {
            AuthState.SignedIn(storage.getUserEmail())
        } else {
            AuthState.SignedOut
        }
    )
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    fun getConfig(): OAuthConfig = storage.loadConfig()

    fun saveConfig(config: OAuthConfig) {
        storage.saveConfig(config)
    }

    fun isSignedIn(): Boolean {
        return !storage.getAccessToken().isNullOrBlank() || !storage.getRefreshToken().isNullOrBlank()
    }

    suspend fun startSignIn(activity: Activity) {
        val config = storage.loadConfig()
        if (config.clientId.isBlank()) {
            _authState.value = AuthState.Error("请先填写 Google OAuth Client ID")
            return
        }

        _authState.value = AuthState.SigningIn
        val codeVerifier = PkceUtil.generateCodeVerifier()
        val codeChallenge = PkceUtil.generateCodeChallenge(codeVerifier)
        val state = PkceUtil.generateState()

        try {
            val redirectUri: String
            val callbackUri: Uri?

            when (config.redirectMode) {
                RedirectMode.LOOPBACK -> {
                    activeServer?.stop()
                    val server = LoopbackAuthServer()
                    activeServer = server
                    val port = server.start()
                    redirectUri = "http://127.0.0.1:$port"
                    val authUri = buildAuthUri(config.clientId, redirectUri, codeChallenge, state)
                    launchBrowser(activity, authUri)
                    callbackUri = server.awaitAuthResult()
                    if (activeServer === server) {
                        activeServer = null
                    }
                }

                RedirectMode.CUSTOM_SCHEME -> {
                    val scheme = reversedClientId(config.clientId)
                    redirectUri = "$scheme:/oauth2redirect"
                    val probeIntent = Intent(Intent.ACTION_VIEW, Uri.parse(redirectUri))
                        .setPackage(activity.packageName)
                    val schemeRegistered = activity.packageManager
                        .queryIntentActivities(probeIntent, 0)
                        .isNotEmpty()
                    if (!schemeRegistered) {
                        _authState.value = AuthState.Error(
                            "当前安装包未注册回调 Scheme（$scheme）。请将该 Client ID 写入 local.properties（或通过 -POAUTH_CLIENT_ID）重新编译安装，或改选「本地回环 (LOOPBACK)」配合桌面应用 Client ID。"
                        )
                        return
                    }
                    pendingRedirectDeferred?.cancel()
                    val deferred = CompletableDeferred<Uri?>()
                    pendingRedirectDeferred = deferred
                    val authUri = buildAuthUri(config.clientId, redirectUri, codeChallenge, state)
                    launchBrowser(activity, authUri)
                    callbackUri = withTimeoutOrNull(AUTH_TIMEOUT_MS) { deferred.await() }
                    if (pendingRedirectDeferred === deferred) {
                        pendingRedirectDeferred = null
                    }
                }
            }

            if (callbackUri == null) {
                _authState.value = AuthState.Error("授权超时或已取消，请重试")
                return
            }

            val error = callbackUri.getQueryParameter("error")
            if (!error.isNullOrBlank()) {
                val detail = callbackUri.getQueryParameter("error_description")
                val msg = if (detail.isNullOrBlank()) {
                    "Google 授权失败：$error"
                } else {
                    "Google 授权失败：$error（$detail）"
                }
                _authState.value = AuthState.Error(msg)
                return
            }

            val returnedState = callbackUri.getQueryParameter("state")
            if (returnedState != state) {
                _authState.value = AuthState.Error("授权校验失败（state 不匹配），请重新登录")
                return
            }

            val code = callbackUri.getQueryParameter("code")
            if (code.isNullOrBlank()) {
                _authState.value = AuthState.Error("未获取到授权码，请重试")
                return
            }

            val tokenResult = exchangeCodeForTokens(
                config = config,
                code = code,
                codeVerifier = codeVerifier,
                redirectUri = redirectUri
            )
            storage.saveTokens(
                accessToken = tokenResult.accessToken,
                refreshToken = tokenResult.refreshToken,
                expiresAtMillis = tokenResult.expiresAtMillis
            )

            val email = fetchUserEmail(tokenResult.accessToken)
            storage.saveUserEmail(email)
            _authState.value = AuthState.SignedIn(email)
        } catch (e: CancellationException) {
            activeServer?.stop()
            activeServer = null
            pendingRedirectDeferred?.cancel()
            pendingRedirectDeferred = null
            throw e
        } catch (e: DriveApiException) {
            _authState.value = AuthState.Error(e.message ?: "登录失败，请重试")
        } catch (e: Exception) {
            _authState.value = AuthState.Error("登录失败：${e.message ?: "未知错误"}")
        }
    }

    fun handleRedirectIntent(intent: Intent?): Boolean {
        val uri = intent?.data ?: return false
        if (uri.scheme == "gdriveplayer") {
            return true
        }
        val deferred = pendingRedirectDeferred
        if (deferred != null && !deferred.isCompleted) {
            deferred.complete(uri)
            return true
        }
        return false
    }

    suspend fun getValidAccessToken(): String = tokenMutex.withLock {
        val currentToken = storage.getAccessToken()
        val expiresAt = storage.getExpiresAtMillis()
        if (!currentToken.isNullOrBlank() && System.currentTimeMillis() < expiresAt - TOKEN_EXPIRY_BUFFER_MS) {
            return@withLock currentToken
        }

        val refreshToken = storage.getRefreshToken()
        if (refreshToken.isNullOrBlank()) {
            storage.clearTokens()
            _authState.value = AuthState.SignedOut
            throw DriveApiException.Unauthorized()
        }

        val config = storage.loadConfig()
        if (config.clientId.isBlank()) {
            storage.clearTokens()
            _authState.value = AuthState.SignedOut
            throw DriveApiException.Unauthorized()
        }

        val refreshed = refreshAccessToken(config, refreshToken)
        storage.saveTokens(
            accessToken = refreshed.accessToken,
            refreshToken = refreshed.refreshToken ?: refreshToken,
            expiresAtMillis = refreshed.expiresAtMillis
        )
        refreshed.accessToken
    }

    fun signOut() {
        activeServer?.stop()
        activeServer = null
        pendingRedirectDeferred?.cancel()
        pendingRedirectDeferred = null
        storage.clearTokens()
        _authState.value = AuthState.SignedOut
    }

    private suspend fun launchBrowser(activity: Activity, authUri: Uri) = withContext(Dispatchers.Main) {
        try {
            CustomTabsIntent.Builder()
                .build()
                .launchUrl(activity, authUri)
        } catch (_: ActivityNotFoundException) {
            activity.startActivity(Intent(Intent.ACTION_VIEW, authUri))
        }
    }

    private fun buildAuthUri(
        clientId: String,
        redirectUri: String,
        codeChallenge: String,
        state: String
    ): Uri {
        return Uri.parse(AUTH_ENDPOINT).buildUpon()
            .appendQueryParameter("client_id", clientId.trim())
            .appendQueryParameter("redirect_uri", redirectUri)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("scope", DRIVE_READONLY_SCOPE)
            .appendQueryParameter("code_challenge", codeChallenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("state", state)
            .appendQueryParameter("access_type", "offline")
            .appendQueryParameter("prompt", "consent")
            .build()
    }

    private suspend fun exchangeCodeForTokens(
        config: OAuthConfig,
        code: String,
        codeVerifier: String,
        redirectUri: String
    ): TokenResponse = withContext(Dispatchers.IO) {
        val formBuilder = FormBody.Builder()
            .add("client_id", config.clientId.trim())
            .add("code", code)
            .add("code_verifier", codeVerifier)
            .add("grant_type", "authorization_code")
            .add("redirect_uri", redirectUri)
        if (config.clientSecret.isNotBlank()) {
            formBuilder.add("client_secret", config.clientSecret.trim())
        }

        val request = Request.Builder()
            .url(TOKEN_ENDPOINT)
            .post(formBuilder.build())
            .build()

        executeTokenRequest(request, isRefresh = false)
    }

    private suspend fun refreshAccessToken(
        config: OAuthConfig,
        refreshToken: String
    ): TokenResponse = withContext(Dispatchers.IO) {
        val formBuilder = FormBody.Builder()
            .add("client_id", config.clientId.trim())
            .add("refresh_token", refreshToken)
            .add("grant_type", "refresh_token")
        if (config.clientSecret.isNotBlank()) {
            formBuilder.add("client_secret", config.clientSecret.trim())
        }

        val request = Request.Builder()
            .url(TOKEN_ENDPOINT)
            .post(formBuilder.build())
            .build()

        executeTokenRequest(request, isRefresh = true)
    }

    private fun executeTokenRequest(request: Request, isRefresh: Boolean): TokenResponse {
        val response = try {
            httpClient.newCall(request).execute()
        } catch (e: IOException) {
            throw DriveApiException.NetworkError(cause = e)
        }

        response.use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) {
                if (isRefresh && (res.code == 400 || res.code == 401)) {
                    storage.clearTokens()
                    _authState.value = AuthState.SignedOut
                    throw DriveApiException.Unauthorized()
                }
                val errDetail = parseTokenError(body)
                throw DriveApiException.ApiError(
                    code = res.code,
                    message = if (errDetail.isNotBlank()) {
                        "换取令牌失败（HTTP ${res.code}）：$errDetail"
                    } else {
                        "换取令牌失败（HTTP ${res.code}）"
                    }
                )
            }

            val json = JSONObject(body)
            val accessToken = json.optString("access_token")
            if (accessToken.isBlank()) {
                throw DriveApiException.ApiError(res.code, "令牌响应缺少 access_token")
            }
            val refreshToken = json.optString("refresh_token").takeIf { it.isNotBlank() }
            val expiresInSec = json.optLong("expires_in", 3600L)
            val expiresAtMillis = System.currentTimeMillis() + expiresInSec * 1000L

            return TokenResponse(
                accessToken = accessToken,
                refreshToken = refreshToken,
                expiresAtMillis = expiresAtMillis
            )
        }
    }

    private suspend fun fetchUserEmail(accessToken: String): String? = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(ABOUT_USER_ENDPOINT)
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()
            httpClient.newCall(request).execute().use { res ->
                if (!res.isSuccessful) return@withContext null
                val body = res.body?.string().orEmpty()
                val user = JSONObject(body).optJSONObject("user")
                user?.optString("emailAddress")?.takeIf { it.isNotBlank() }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseTokenError(body: String): String {
        return try {
            val json = JSONObject(body)
            val desc = json.optString("error_description")
            val err = json.optString("error")
            when {
                desc.isNotBlank() -> desc
                err.isNotBlank() -> err
                else -> ""
            }
        } catch (_: Exception) {
            ""
        }
    }

    private fun reversedClientId(clientId: String): String {
        val trimmed = clientId.trim()
        return if (trimmed.endsWith(GOOGLE_CLIENT_SUFFIX)) {
            val prefix = trimmed.removeSuffix(GOOGLE_CLIENT_SUFFIX)
            "com.googleusercontent.apps.$prefix"
        } else {
            trimmed.split(".").reversed().joinToString(".")
        }
    }

    private data class TokenResponse(
        val accessToken: String,
        val refreshToken: String?,
        val expiresAtMillis: Long
    )

    companion object {
        private const val AUTH_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth"
        private const val TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token"
        private const val ABOUT_USER_ENDPOINT =
            "https://www.googleapis.com/drive/v3/about?fields=user(emailAddress)"
        private const val DRIVE_READONLY_SCOPE =
            "https://www.googleapis.com/auth/drive.readonly"
        private const val GOOGLE_CLIENT_SUFFIX = ".apps.googleusercontent.com"
        private const val TOKEN_EXPIRY_BUFFER_MS = 60_000L
        private const val AUTH_TIMEOUT_MS = 180_000L
    }
}
