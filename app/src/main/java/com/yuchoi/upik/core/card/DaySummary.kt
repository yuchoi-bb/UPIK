package com.yuchoi.upik.core.card

import com.yuchoi.upik.core.strava.SportKind
import com.yuchoi.upik.core.strava.StravaActivity
import com.yuchoi.upik.core.strava.StravaFormat
import java.time.LocalDate
import java.util.Locale

/** One activity of the day as shown on the "오늘 하루 운동" card. */
data class DayRow(
    val sport: String,
    val name: String,
    /** "10.02 km", "1,500 m", or "-" without distance. */
    val distance: String,
    val time: String,
    /** Header of the last column for this sport: 페이스, 속도 or 페이스/100m. */
    val rateLabel: String,
    /** "5:12 /km", "28.4 km/h", "2:05 /100m", or "-". */
    val rate: String,
)

/**
 * The day's activities, oldest first, each with the measure that fits its sport (pure Kotlin,
 * unit-tested): pace per km on foot, speed on a bike, pace per 100 m in the pool, and time
 * only for sessions without distance (weights, yoga, …).
 */
object DaySummary {

    /** Activities that started on [day], in the order they were done. */
    fun of(activities: List<StravaActivity>, day: LocalDate): List<StravaActivity> =
        activities.filter { it.startLocal?.toLocalDate() == day }.sortedBy { it.startLocal }

    fun row(a: StravaActivity): DayRow {
        val kind = StravaFormat.kindOf(a.sportType)
        val sec = if (a.movingTimeSec > 0) a.movingTimeSec else a.elapsedTimeSec
        val hasDistance = a.distanceMeters >= 10.0
        val distance = when {
            !hasDistance -> "-"
            kind == SportKind.SWIM -> String.format(Locale.US, "%,d m", a.distanceMeters.toInt())
            else -> String.format(Locale.US, "%.2f km", a.distanceMeters / 1000.0)
        }
        val (label, rate) = when {
            !hasDistance -> "페이스" to "-"
            kind == SportKind.FOOT -> "페이스" to (StravaFormat.pace(a.distanceMeters, sec) ?: "-")
            kind == SportKind.SWIM -> "페이스" to (StravaFormat.pace(a.distanceMeters, sec, 100) ?: "-")
            else -> "속도" to (StravaFormat.speed(a.distanceMeters, sec) ?: "-")
        }
        return DayRow(
            sport = StravaFormat.sportLabel(a.sportType),
            name = a.name,
            distance = distance,
            time = StravaFormat.duration(sec),
            rateLabel = label,
            rate = rate,
        )
    }

    /** "운동 3개 · 1:42:10 · 21.4 km" (distance left out when nothing had one). */
    fun totals(activities: List<StravaActivity>): String {
        val sec = activities.sumOf { if (it.movingTimeSec > 0) it.movingTimeSec else it.elapsedTimeSec }
        val meters = activities.filter { it.distanceMeters >= 10.0 }.sumOf { it.distanceMeters }
        return buildList {
            add("운동 ${activities.size}개")
            add(StravaFormat.duration(sec))
            if (meters > 0) add(String.format(Locale.US, "%.1f km", meters / 1000.0))
        }.joinToString(" · ")
    }

    /** Per-sport line, e.g. "러닝 2회 15.0 km · 웨이트 트레이닝 1회 45:00". */
    fun bySport(activities: List<StravaActivity>): String =
        activities.groupBy { StravaFormat.sportLabel(it.sportType) }.entries.joinToString(" · ") { (sport, list) ->
            val meters = list.filter { it.distanceMeters >= 10.0 }.sumOf { it.distanceMeters }
            val amount = if (meters > 0) {
                String.format(Locale.US, "%.1f km", meters / 1000.0)
            } else {
                StravaFormat.duration(list.sumOf { if (it.movingTimeSec > 0) it.movingTimeSec else it.elapsedTimeSec })
            }
            "$sport ${list.size}회 $amount"
        }
}
