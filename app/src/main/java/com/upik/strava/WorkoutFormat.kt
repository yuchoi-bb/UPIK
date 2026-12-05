package com.upik.strava

import java.util.Locale
import kotlin.math.roundToInt

object WorkoutFormat {
    private val PACE_SPORTS = setOf("Run", "TrailRun", "VirtualRun", "Walk", "Hike")

    fun sportLabel(sportType: String): String = when (sportType) {
        "Run" -> "달리기"
        "TrailRun" -> "트레일 러닝"
        "VirtualRun" -> "실내 달리기"
        "Ride" -> "자전거"
        "VirtualRide" -> "실내 자전거"
        "MountainBikeRide" -> "산악자전거"
        "GravelRide" -> "그래블"
        "EBikeRide" -> "전기자전거"
        "Walk" -> "걷기"
        "Hike" -> "하이킹"
        "Swim" -> "수영"
        "WeightTraining" -> "웨이트"
        "Yoga" -> "요가"
        "Workout" -> "운동"
        else -> sportType
    }

    /** 3725 → "1:02:05", 605 → "10:05" */
    fun duration(seconds: Int): String {
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%d:%02d", m, s)
    }

    fun distance(meters: Double): String = String.format(Locale.US, "%.2f km", meters / 1000.0)

    /** 달리기·걷기는 페이스(/km), 수영은 /100m, 나머지는 속도(km/h). 속도가 0이면 null. */
    fun speed(sportType: String, mps: Double): String? {
        if (mps <= 0.0) return null
        return when {
            sportType in PACE_SPORTS -> pace(1000.0 / mps) + "/km"
            sportType == "Swim" -> pace(100.0 / mps) + "/100m"
            else -> String.format(Locale.US, "%.1f km/h", mps * 3.6)
        }
    }

    private fun pace(secondsPerUnit: Double): String {
        val total = secondsPerUnit.roundToInt()
        return String.format(Locale.US, "%d'%02d\"", total / 60, total % 60)
    }
}
