package com.yuchoi.upik.data.strava

import com.yuchoi.upik.core.card.Lap
import com.yuchoi.upik.core.strava.ActivityStreams
import com.yuchoi.upik.core.strava.LatLng
import com.yuchoi.upik.core.strava.StravaActivity
import com.yuchoi.upik.core.strava.TokenSet
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDateTime

/** A failed Strava request. [message] holds a hint plus the exact details for the user. */
class StravaHttpException(val code: Int, message: String) : IOException(message)

/** Request steps, shown in error messages so the user can tell what failed. */
object StravaStep {
    const val TOKEN = "토큰 발급"
    const val REFRESH = "토큰 갱신"
    const val ACTIVITIES = "활동 목록"
    const val STREAMS = "기록 데이터"
    const val LAPS = "랩 정보"
}

/**
 * Minimal Strava API v3 client (blocking; call from Dispatchers.IO).
 * Tokens are always sent in the Authorization header.
 */
object StravaApi {

    /** Strava plans a new host (api-v3.strava.com) from 2027; keep it in one place. */
    private const val API_BASE = "https://www.strava.com/api/v3"
    private const val TOKEN_URL = "https://www.strava.com/oauth/token"

    fun exchangeCode(clientId: String, clientSecret: String, code: String): TokenSet =
        parseToken(
            postForm(
                StravaStep.TOKEN,
                TOKEN_URL,
                mapOf(
                    "client_id" to clientId,
                    "client_secret" to clientSecret,
                    "code" to code,
                    "grant_type" to "authorization_code",
                ),
            ),
        )

    fun refresh(clientId: String, clientSecret: String, refreshToken: String): TokenSet =
        parseToken(
            postForm(
                StravaStep.REFRESH,
                TOKEN_URL,
                mapOf(
                    "client_id" to clientId,
                    "client_secret" to clientSecret,
                    "refresh_token" to refreshToken,
                    "grant_type" to "refresh_token",
                ),
            ),
        )

    /** Newest first; [page] 1 = most recent [perPage] activities, 2 = the ones before, ... */
    fun activities(accessToken: String, perPage: Int = 30, page: Int = 1): List<StravaActivity> =
        parseActivities(
            get(StravaStep.ACTIVITIES, "$API_BASE/athlete/activities?per_page=$perPage&page=$page", accessToken),
        )

    fun streams(accessToken: String, activityId: Long): ActivityStreams {
        val url = "$API_BASE/activities/$activityId/streams" +
            "?keys=time,distance,altitude,heartrate,latlng,velocity_smooth&key_by_type=true"
        return try {
            parseStreams(get(StravaStep.STREAMS, url, accessToken))
        } catch (e: StravaHttpException) {
            // Manual activities have no streams.
            if (e.code == HttpURLConnection.HTTP_NOT_FOUND) ActivityStreams() else throw e
        }
    }

    /** Laps of an activity (watch laps or auto-splits); empty for manual activities. */
    fun laps(accessToken: String, activityId: Long): List<Lap> = try {
        parseLaps(get(StravaStep.LAPS, "$API_BASE/activities/$activityId/laps", accessToken))
    } catch (e: StravaHttpException) {
        if (e.code == HttpURLConnection.HTTP_NOT_FOUND) emptyList() else throw e
    }

    private fun get(step: String, url: String, accessToken: String): String {
        val conn = open(url).apply {
            setRequestProperty("Authorization", "Bearer $accessToken")
        }
        return execute(step, conn)
    }

    private fun postForm(step: String, url: String, form: Map<String, String>): String {
        val body = form.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }.toByteArray(Charsets.UTF_8)
        val conn = open(url).apply {
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            setFixedLengthStreamingMode(body.size)
        }
        try {
            conn.outputStream.use { it.write(body) }
        } catch (e: IOException) {
            conn.disconnect()
            throw IOException("$step 실패 · 네트워크 오류 (${e.javaClass.simpleName}: ${e.message})", e)
        }
        return execute(step, conn)
    }

    private fun execute(step: String, conn: HttpURLConnection): String {
        try {
            val code = try {
                conn.responseCode
            } catch (e: IOException) {
                throw IOException("$step 실패 · 네트워크 오류 (${e.javaClass.simpleName}: ${e.message})", e)
            }
            if (code in 200..299) return conn.inputStream.bufferedReader().use { it.readText() }
            val body = runCatching { conn.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty()
            throw stravaError(step, code, body)
        } finally {
            conn.disconnect()
        }
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 20_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "UPIK-Android")
        }
}

// ---------------------------------------------------------------- errors

/**
 * Builds an error from Strava's response, e.g.
 * `{"message":"Bad Request","errors":[{"resource":"Application","field":"client_secret","code":"invalid"}]}`.
 * The message starts with a hint (when the cause is known) followed by the exact details:
 * step, HTTP status, Strava's message and field errors.
 */
internal fun stravaError(step: String, code: Int, body: String): StravaHttpException {
    var apiMessage: String? = null
    val fields = mutableListOf<String>()
    try {
        val o = JSONObject(body)
        apiMessage = o.optString("message").takeIf { it.isNotBlank() }
        val errors = o.optJSONArray("errors")
        if (errors != null) {
            for (i in 0 until errors.length()) {
                val e = errors.optJSONObject(i) ?: continue
                val where = listOf(e.optString("resource"), e.optString("field")).filter { it.isNotBlank() }
                val what = e.optString("code")
                fields += (where.joinToString(".") + if (what.isNotBlank()) " $what" else "").trim()
            }
        }
    } catch (e: Exception) {
        // Not JSON (e.g. an HTML error page): keep the start of it as the message.
        apiMessage = body.trim().take(120).takeIf { it.isNotEmpty() }
    }
    val hint = when {
        fields.any { it.contains("client_secret") } ->
            "Client Secret이 맞지 않아요. Strava API 설정 화면의 값과 비교해 주세요"
        fields.any { it.contains("client_id") } -> "Client ID가 맞지 않아요"
        fields.any { it.contains("redirect_uri") } ->
            "Authorization Callback Domain이 localhost인지 확인해 주세요"
        fields.any { it.contains("code") } && step == StravaStep.TOKEN ->
            "인증 코드가 만료됐거나 이미 사용됐어요. 다시 로그인해 주세요"
        code == 429 -> "Strava 요청 한도를 넘었어요. 15분 뒤에 다시 시도해 주세요"
        code == 403 -> "Strava가 접근을 거부했어요 (구독, API 앱 상태, 권한을 확인해 주세요)"
        code == 401 && (step == StravaStep.TOKEN || step == StravaStep.REFRESH) ->
            "Strava가 앱 인증 정보를 거부했어요 (Client ID / Secret 확인)"
        code == 401 -> "Strava 로그인이 만료됐어요. 다시 로그인해 주세요"
        else -> null
    }
    val detail = buildString {
        append(step).append(" 실패 · HTTP ").append(code)
        apiMessage?.let { append(" · ").append(it) }
        if (fields.isNotEmpty()) append(" · ").append(fields.joinToString(", "))
    }
    return StravaHttpException(code, if (hint != null) "$hint\n[$detail]" else "[$detail]")
}

// ---------------------------------------------------------------- JSON parsing

internal fun parseToken(json: String): TokenSet {
    val o = JSONObject(json)
    val access = o.optString("access_token")
    val refresh = o.optString("refresh_token")
    if (access.isBlank() || refresh.isBlank()) throw IOException("Strava 토큰 응답이 올바르지 않아요")
    return TokenSet(access, refresh, o.optLong("expires_at"))
}

internal fun parseActivities(json: String): List<StravaActivity> {
    val array = JSONArray(json)
    return List(array.length()) { i -> parseActivity(array.getJSONObject(i)) }
}

private fun parseActivity(o: JSONObject): StravaActivity {
    val map = o.optJSONObject("map")
    val polyline = if (map == null || map.isNull("summary_polyline")) null else map.optString("summary_polyline")
    return StravaActivity(
        id = o.getLong("id"),
        name = o.optString("name"),
        sportType = o.optString("sport_type").ifBlank { o.optString("type") },
        startLocal = parseLocalTime(o.optString("start_date_local")),
        distanceMeters = o.optDouble("distance", 0.0),
        movingTimeSec = o.optInt("moving_time"),
        elapsedTimeSec = o.optInt("elapsed_time"),
        elevationGainMeters = o.optDouble("total_elevation_gain", 0.0),
        averageHeartrate = o.optDouble("average_heartrate").takeUnless { it.isNaN() },
        maxHeartrate = o.optDouble("max_heartrate").takeUnless { it.isNaN() },
        hasHeartrate = o.optBoolean("has_heartrate"),
        summaryPolyline = polyline?.takeIf { it.isNotBlank() },
    )
}

/** `start_date_local` is local time even though it ends with "Z". */
private fun parseLocalTime(value: String): LocalDateTime? =
    if (value.length < 19) null else runCatching { LocalDateTime.parse(value.substring(0, 19)) }.getOrNull()

internal fun parseLaps(json: String): List<Lap> {
    val array = JSONArray(json)
    return List(array.length()) { i ->
        val o = array.getJSONObject(i)
        Lap(
            index = i,
            distanceMeters = o.optDouble("distance", 0.0),
            movingSec = o.optInt("moving_time"),
            elapsedSec = o.optInt("elapsed_time"),
            averageSpeed = o.optDouble("average_speed", 0.0),
            averageHeartrate = o.optDouble("average_heartrate").takeUnless { it.isNaN() || it <= 0.0 },
            maxHeartrate = o.optDouble("max_heartrate").takeUnless { it.isNaN() || it <= 0.0 },
            startIndex = o.optInt("start_index"),
            endIndex = o.optInt("end_index"),
        )
    }
}

internal fun parseStreams(json: String): ActivityStreams {
    val o = JSONObject(json)
    fun data(key: String): JSONArray? = o.optJSONObject(key)?.optJSONArray("data")
    fun doubles(key: String): DoubleArray? = data(key)?.let { a -> DoubleArray(a.length()) { a.optDouble(it, 0.0) } }
    val time = data("time")?.let { a -> IntArray(a.length()) { a.optInt(it) } }
    val heartrate = data("heartrate")?.let { a -> IntArray(a.length()) { a.optInt(it) } }
    val latlng = data("latlng")?.let { a ->
        List(a.length()) { i ->
            val pair = a.optJSONArray(i)
            LatLng(pair?.optDouble(0, 0.0) ?: 0.0, pair?.optDouble(1, 0.0) ?: 0.0)
        }.filter { it.lat != 0.0 || it.lng != 0.0 }
    }
    return ActivityStreams(
        distance = doubles("distance"),
        time = time,
        altitude = doubles("altitude"),
        heartrate = heartrate,
        latlng = latlng,
        velocity = doubles("velocity_smooth"),
    )
}
