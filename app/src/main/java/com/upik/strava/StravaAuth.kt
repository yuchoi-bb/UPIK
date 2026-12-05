package com.upik.strava

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.upik.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Strava OAuth 2.0 (모바일 흐름).
 *
 * 준비: https://www.strava.com/settings/api 에서 앱을 만들고
 *   - Authorization Callback Domain = localhost
 *   - local.properties에 strava.clientId=..., strava.clientSecret=... 를 넣는다 (git에 올라가지 않음).
 *
 * 토큰은 앱 전용 SharedPreferences에 저장한다 (다른 앱은 읽을 수 없음).
 */
class StravaAuth(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("strava_auth", Context.MODE_PRIVATE)
    private val refreshLock = Mutex()

    val isConfigured: Boolean get() = BuildConfig.STRAVA_CLIENT_ID.isNotBlank() && BuildConfig.STRAVA_CLIENT_SECRET.isNotBlank()
    val isConnected: Boolean get() = prefs.contains(KEY_REFRESH)

    /** Strava 앱이 있으면 앱에서, 없으면 브라우저에서 승인 화면이 열린다. */
    fun authorizeIntent(): Intent {
        val uri = Uri.parse("https://www.strava.com/oauth/mobile/authorize").buildUpon()
            .appendQueryParameter("client_id", BuildConfig.STRAVA_CLIENT_ID)
            .appendQueryParameter("redirect_uri", REDIRECT_URI)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("approval_prompt", "auto")
            .appendQueryParameter("scope", "activity:read_all")
            .build()
        return Intent(Intent.ACTION_VIEW, uri)
    }

    fun isRedirect(uri: Uri?): Boolean =
        uri != null && uri.scheme == "upik" && uri.host == "localhost" && uri.path == "/strava"

    /**
     * 승인 후 돌아온 redirect를 처리한다.
     * @return 연결 성공 여부. 사용자가 거부했거나 활동 읽기 권한을 빼면 false.
     */
    suspend fun handleRedirect(uri: Uri): Boolean {
        val code = uri.getQueryParameter("code") ?: return false
        val scope = uri.getQueryParameter("scope").orEmpty()
        if ("activity:read" !in scope) return false
        val json = withContext(Dispatchers.IO) {
            Http.postForm(TOKEN_URL, mapOf(
                "client_id" to BuildConfig.STRAVA_CLIENT_ID,
                "client_secret" to BuildConfig.STRAVA_CLIENT_SECRET,
                "code" to code,
                "grant_type" to "authorization_code",
            ))
        }
        save(JSONObject(json))
        return true
    }

    /** 만료가 가까우면 refresh_token으로 새로 받는다. */
    suspend fun accessToken(): String {
        return refreshLock.withLock { validToken() }
    }

    private suspend fun validToken(): String {
        val token = prefs.getString(KEY_ACCESS, null)
        val expiresAt = prefs.getLong(KEY_EXPIRES, 0)
        if (token != null && expiresAt - 120 > System.currentTimeMillis() / 1000) return token

        val refresh = prefs.getString(KEY_REFRESH, null) ?: throw IllegalStateException("Strava에 연결되어 있지 않습니다")
        val json = withContext(Dispatchers.IO) {
            Http.postForm(TOKEN_URL, mapOf(
                "client_id" to BuildConfig.STRAVA_CLIENT_ID,
                "client_secret" to BuildConfig.STRAVA_CLIENT_SECRET,
                "refresh_token" to refresh,
                "grant_type" to "refresh_token",
            ))
        }
        save(JSONObject(json))
        return prefs.getString(KEY_ACCESS, null)!!
    }

    fun disconnect() = prefs.edit().clear().apply()

    private fun save(json: JSONObject) {
        prefs.edit()
            .putString(KEY_ACCESS, json.getString("access_token"))
            .putString(KEY_REFRESH, json.getString("refresh_token"))
            .putLong(KEY_EXPIRES, json.getLong("expires_at"))
            .apply()
    }

    companion object {
        const val REDIRECT_URI = "upik://localhost/strava"
        private const val TOKEN_URL = "https://www.strava.com/oauth/token"
        private const val KEY_ACCESS = "access_token"
        private const val KEY_REFRESH = "refresh_token"
        private const val KEY_EXPIRES = "expires_at"
    }
}
