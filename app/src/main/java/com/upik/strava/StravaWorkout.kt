package com.upik.strava

import java.time.LocalDateTime

/** Strava 활동 요약 (GET /athlete/activities 응답에서 필요한 필드만). */
data class StravaWorkout(
    val id: Long,
    val name: String,
    val sportType: String,
    /** 활동한 곳의 현지 시각 */
    val startLocal: LocalDateTime,
    val distanceM: Double,
    val movingTimeS: Int,
    val elapsedTimeS: Int,
    val elevationGainM: Double,
    val averageSpeedMps: Double,
    val averageHeartrate: Double?,
    val summaryPolyline: String?,
) {
    val endLocal: LocalDateTime get() = startLocal.plusSeconds(elapsedTimeS.toLong())
}
