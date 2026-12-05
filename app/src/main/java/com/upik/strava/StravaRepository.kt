package com.upik.strava

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 날짜별 Strava 기록 조회와 캐시.
 * - cached(): 기기에 저장된 그날 기록 (없으면 null). 즉시 반환된다.
 * - fetch(): Strava API에서 그날 기록을 받아 캐시에 저장한다. 날짜 범위로 조회하므로
 *   오래된 날짜도 요청 한 번이면 된다.
 */
class StravaRepository(context: Context, val auth: StravaAuth = StravaAuth(context)) {

    private val cache = context.applicationContext.getSharedPreferences("strava_days", Context.MODE_PRIVATE)

    fun cached(date: LocalDate, photoTime: LocalDateTime?): List<StravaWorkout>? {
        val text = cache.getString(date.toString(), null) ?: return null
        return runCatching { DayQuery.forDay(StravaJson.parseList(text), date, photoTime) }.getOrNull()
    }

    suspend fun fetch(date: LocalDate, photoTime: LocalDateTime?): List<StravaWorkout> {
        val token = auth.accessToken()
        val range = DayQuery.apiRange(date, ZoneId.systemDefault())
        val text = withContext(Dispatchers.IO) {
            Http.get("$API/athlete/activities?after=${range.after}&before=${range.before}&per_page=100", token)
        }
        val day = DayQuery.forDay(StravaJson.parseList(text), date, photoTime)
        cache.edit().putString(date.toString(), StravaJson.toJson(day)).apply()
        return day
    }

    fun clearCache() = cache.edit().clear().apply()

    companion object {
        private const val API = "https://www.strava.com/api/v3"
    }
}
