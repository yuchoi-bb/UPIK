package com.yuchoi.upik.data.strava

import android.content.Context
import android.net.Uri
import com.yuchoi.upik.core.card.Lap
import com.yuchoi.upik.core.strava.ActivityStreams
import com.yuchoi.upik.core.strava.StravaActivity
import com.yuchoi.upik.core.strava.TokenSet
import java.io.IOException
import java.util.UUID

/**
 * Strava connection for a personal ("Single Player Mode") API app:
 * the user registers their own Strava API app and enters its Client ID/Secret once.
 *
 * Activity data is never stored on the device; it is fetched when a sticker is made.
 */
class StravaRepository(context: Context) {

    private val store = SecureStore(context, "upik_strava_secure")
    private val prefs = context.getSharedPreferences("upik_strava", Context.MODE_PRIVATE)

    val hasCredentials: Boolean
        get() = !store.get(KEY_CLIENT_ID).isNullOrBlank() && !store.get(KEY_CLIENT_SECRET).isNullOrBlank()

    val isConnected: Boolean
        get() = hasCredentials && !store.get(KEY_REFRESH_TOKEN).isNullOrBlank()

    val clientId: String? get() = store.get(KEY_CLIENT_ID)

    /** Shown (masked or on request) so the user can check what was saved. */
    val clientSecret: String? get() = store.get(KEY_CLIENT_SECRET)

    fun saveCredentials(clientId: String, clientSecret: String) {
        store.put(KEY_CLIENT_ID, clientId.trim())
        store.put(KEY_CLIENT_SECRET, clientSecret.trim())
        disconnect()
    }

    /** Strava's mobile authorize URL (opens the Strava app when installed, else the browser). */
    fun authorizeUri(): Uri {
        val id = store.get(KEY_CLIENT_ID) ?: throw IOException("Client ID를 먼저 입력해 주세요")
        val state = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_STATE, state).apply()
        return Uri.parse("https://www.strava.com/oauth/mobile/authorize").buildUpon()
            .appendQueryParameter("client_id", id)
            .appendQueryParameter("redirect_uri", REDIRECT_URI)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("approval_prompt", "auto")
            .appendQueryParameter("scope", "read,activity:read_all")
            .appendQueryParameter("state", state)
            .build()
    }

    /** Handles the `upik://localhost?code=…&state=…&scope=…` redirect. Blocking. */
    fun completeAuthorization(redirect: Uri) {
        redirect.getQueryParameter("error")?.let { error ->
            throw IOException(if (error == "access_denied") "Strava 연결을 취소했어요" else "Strava 오류: $error")
        }
        val expected = prefs.getString(KEY_STATE, null)
        val received = redirect.getQueryParameter("state")
        if (expected == null || received != expected) {
            throw IOException(
                "로그인 확인값이 맞지 않아요. 로그인 버튼을 한 번만 눌러 다시 시도해 주세요\n" +
                    "[state 불일치 · 받은 값 ${received?.take(8) ?: "없음"} · 기다린 값 ${expected?.take(8) ?: "없음"}]",
            )
        }
        val code = redirect.getQueryParameter("code")
            ?: throw IOException("Strava 인증 코드가 없어요\n[redirect: ${redirect.toString().take(160)}]")
        val scope = redirect.getQueryParameter("scope")
        if (scope != null && !scope.contains("activity:read")) {
            throw IOException("'활동 보기' 권한을 허용해야 기록을 가져올 수 있어요\n[받은 권한: $scope]")
        }
        val tokens = StravaApi.exchangeCode(requireClientId(), requireClientSecret(), code)
        saveTokens(tokens)
        prefs.edit().remove(KEY_STATE).apply()
    }

    /** Activities of all sports, newest first, [PAGE_SIZE] per [page]. */
    fun recentActivities(page: Int = 1): List<StravaActivity> = withToken { StravaApi.activities(it, PAGE_SIZE, page) }

    fun streams(activityId: Long): ActivityStreams = withToken { StravaApi.streams(it, activityId) }

    fun laps(activityId: Long): List<Lap> = withToken { StravaApi.laps(it, activityId) }

    fun disconnect() {
        store.remove(KEY_ACCESS_TOKEN, KEY_REFRESH_TOKEN)
        prefs.edit().remove(KEY_EXPIRES_AT).remove(KEY_STATE).apply()
    }

    fun clearAll() {
        disconnect()
        store.remove(KEY_CLIENT_ID, KEY_CLIENT_SECRET)
    }

    /** Runs [block] with a valid access token, refreshing once if Strava rejects it. */
    private fun <T> withToken(block: (String) -> T): T {
        val token = validAccessToken()
        return try {
            block(token)
        } catch (e: StravaHttpException) {
            if (e.code != 401) throw e
            block(refreshTokens().accessToken)
        }
    }

    private fun validAccessToken(): String {
        val access = store.get(KEY_ACCESS_TOKEN)
        val expiresAt = prefs.getLong(KEY_EXPIRES_AT, 0L)
        val now = System.currentTimeMillis() / 1000
        if (!access.isNullOrBlank() && expiresAt - now > 120) return access
        return refreshTokens().accessToken
    }

    private fun refreshTokens(): TokenSet {
        val refresh = store.get(KEY_REFRESH_TOKEN) ?: throw NotConnectedException()
        val tokens = try {
            StravaApi.refresh(requireClientId(), requireClientSecret(), refresh)
        } catch (e: StravaHttpException) {
            if (e.code == 400 || e.code == 401) {
                disconnect()
                throw NotConnectedException(e.message)
            }
            throw e
        }
        saveTokens(tokens)
        return tokens
    }

    private fun saveTokens(tokens: TokenSet) {
        store.put(KEY_ACCESS_TOKEN, tokens.accessToken)
        store.put(KEY_REFRESH_TOKEN, tokens.refreshToken)
        prefs.edit().putLong(KEY_EXPIRES_AT, tokens.expiresAtEpochSec).apply()
    }

    private fun requireClientId() = store.get(KEY_CLIENT_ID) ?: throw IOException("Client ID가 없어요")
    private fun requireClientSecret() = store.get(KEY_CLIENT_SECRET) ?: throw IOException("Client Secret이 없어요")

    class NotConnectedException(detail: String? = null) :
        IOException("Strava에 다시 로그인해 주세요" + if (detail != null) "\n$detail" else "")

    companion object {
        const val PAGE_SIZE = 30

        /** Must match the intent filter in AndroidManifest.xml. Callback domain = "localhost". */
        const val REDIRECT_SCHEME = "upik"
        const val REDIRECT_HOST = "localhost"
        const val REDIRECT_URI = "$REDIRECT_SCHEME://$REDIRECT_HOST"
        const val SETTINGS_URL = "https://www.strava.com/settings/api"

        private const val KEY_CLIENT_ID = "client_id"
        private const val KEY_CLIENT_SECRET = "client_secret"
        private const val KEY_ACCESS_TOKEN = "access_token"
        private const val KEY_REFRESH_TOKEN = "refresh_token"
        private const val KEY_EXPIRES_AT = "expires_at"
        private const val KEY_STATE = "oauth_state"
    }
}
