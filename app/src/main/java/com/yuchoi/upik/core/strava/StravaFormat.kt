package com.yuchoi.upik.core.strava

import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

enum class SportKind { FOOT, RIDE, SWIM, OTHER }

/** Text formatting for the stats sticker (km, min/km, h:mm:ss — Strava's metric style). */
object StravaFormat {

    private val LIST_DATE = DateTimeFormatter.ofPattern("M/d HH:mm", Locale.KOREA)

    fun kindOf(sportType: String): SportKind = when (sportType) {
        "Run", "TrailRun", "VirtualRun", "Walk", "Hike", "Snowshoe" -> SportKind.FOOT
        "Ride", "MountainBikeRide", "GravelRide", "EBikeRide", "EMountainBikeRide",
        "VirtualRide", "Velomobile", "Handcycle",
        -> SportKind.RIDE
        "Swim" -> SportKind.SWIM
        else -> SportKind.OTHER
    }

    fun distance(meters: Double): String = String.format(Locale.US, "%.2f km", meters / 1000.0)

    fun duration(seconds: Int): String {
        val s = seconds.coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, sec)
        } else {
            String.format(Locale.US, "%d:%02d", m, sec)
        }
    }

    /** Pace in minutes per [unitMeters] (1000 for runs, 100 for swims), e.g. "5:12 /km". */
    fun pace(meters: Double, seconds: Int, unitMeters: Int = 1000): String? {
        if (meters < 1.0 || seconds <= 0) return null
        val perUnit = (seconds / (meters / unitMeters)).roundToInt()
        val suffix = if (unitMeters == 1000) "/km" else "/${unitMeters}m"
        return String.format(Locale.US, "%d:%02d %s", perUnit / 60, perUnit % 60, suffix)
    }

    fun speed(meters: Double, seconds: Int): String? {
        if (seconds <= 0) return null
        return String.format(Locale.US, "%.1f km/h", meters / seconds * 3.6)
    }

    /** Label/value pairs for the stats sticker: distance, pace (speed for rides), moving time. */
    fun statsItems(a: StravaActivity): List<Pair<String, String>> {
        val items = mutableListOf<Pair<String, String>>()
        if (a.distanceMeters > 0) items += "거리" to distance(a.distanceMeters)
        when (kindOf(a.sportType)) {
            SportKind.RIDE -> speed(a.distanceMeters, a.movingTimeSec)?.let { items += "속도" to it }
            SportKind.SWIM -> pace(a.distanceMeters, a.movingTimeSec, 100)?.let { items += "페이스" to it }
            SportKind.FOOT, SportKind.OTHER ->
                pace(a.distanceMeters, a.movingTimeSec)?.let { items += "페이스" to it }
        }
        items += "시간" to duration(a.movingTimeSec)
        return items
    }

    /** One-line summary for the activity list, e.g. "12/4 07:10 · 10.02 km · 52:08". */
    fun listLine(a: StravaActivity): String = buildList {
        a.startLocal?.let { add(LIST_DATE.format(it)) }
        if (a.distanceMeters > 0) add(distance(a.distanceMeters))
        add(duration(a.movingTimeSec))
    }.joinToString(" · ")

    fun elevationCaption(a: StravaActivity): String = "고도 +${a.elevationGainMeters.roundToInt()} m"

    fun heartrateCaption(average: Double?, max: Double?): String? {
        if (average == null || average <= 0) return null
        val avg = "심박 평균 ${average.roundToInt()}"
        return if (max != null && max > 0) "$avg · 최고 ${max.roundToInt()}" else avg
    }
}
