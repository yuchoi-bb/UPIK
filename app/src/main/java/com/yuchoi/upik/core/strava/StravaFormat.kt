package com.yuchoi.upik.core.strava

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

enum class SportKind { FOOT, RIDE, SWIM, OTHER }

/** One stat of the card row: big [value], small [unit] after it, [label] below. */
data class StatValue(val label: String, val value: String, val unit: String = "")

/** Text formatting for the stats sticker (km, min/km, h:mm:ss — Strava's metric style). */
object StravaFormat {

    private val LIST_DATE = DateTimeFormatter.ofPattern("M/d HH:mm", Locale.KOREA)
    private val CARD_DATE = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm", Locale.KOREA)
    private val CAMEL = Regex("(?<=[a-z])(?=[A-Z])")

    private val SPORT_LABELS = mapOf(
        "Run" to "러닝", "TrailRun" to "트레일 러닝", "VirtualRun" to "실내 러닝",
        "Walk" to "걷기", "Hike" to "하이킹",
        "Ride" to "라이딩", "MountainBikeRide" to "산악자전거", "GravelRide" to "그래블 라이딩",
        "EBikeRide" to "전기자전거", "EMountainBikeRide" to "전기 산악자전거", "VirtualRide" to "실내 라이딩",
        "Swim" to "수영",
        "WeightTraining" to "웨이트 트레이닝", "Workout" to "운동", "Crossfit" to "크로스핏",
        "HighIntensityIntervalTraining" to "고강도 인터벌", "Yoga" to "요가", "Pilates" to "필라테스",
        "Rowing" to "로잉", "VirtualRow" to "실내 로잉", "Elliptical" to "일립티컬", "StairStepper" to "스텝퍼",
        "RockClimbing" to "클라이밍", "AlpineSki" to "스키", "BackcountrySki" to "백컨트리 스키",
        "NordicSki" to "크로스컨트리 스키", "Snowboard" to "스노보드", "Snowshoe" to "스노슈잉",
        "IceSkate" to "스케이트", "InlineSkate" to "인라인", "Skateboard" to "스케이트보드",
        "Soccer" to "축구", "Tennis" to "테니스", "Badminton" to "배드민턴", "TableTennis" to "탁구",
        "Squash" to "스쿼시", "Pickleball" to "피클볼", "Golf" to "골프",
        "Kayaking" to "카약", "Canoeing" to "카누", "StandUpPaddling" to "패들보드", "Surfing" to "서핑",
        "Wheelchair" to "휠체어",
    )

    /** Korean name of a Strava sport type; unknown ones are spaced out ("IceHockey" → "Ice Hockey"). */
    fun sportLabel(sportType: String): String = SPORT_LABELS[sportType] ?: sportType.replace(CAMEL, " ")

    /** "2025/07/31 18:31" */
    fun dateTime(t: LocalDateTime): String = CARD_DATE.format(t)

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

    /** [statsItems] as values for the classic stats sticker (unit kept inside the value). */
    fun statsValues(a: StravaActivity): List<StatValue> = statsItems(a).map { (label, value) -> StatValue(label, value) }

    /**
     * Stats for the card row (left / centre / right): duration, distance, average pace
     * (speed for rides). Activities without distance: duration, average and maximum heart rate.
     */
    fun cardStats(a: StravaActivity): List<StatValue> {
        val out = mutableListOf(StatValue("지속 시간", cardDuration(a.movingTimeSec)))
        if (a.distanceMeters > 0) {
            out += StatValue("거리", String.format(Locale.US, "%.2f", a.distanceMeters / 1000.0), "km")
            if (a.movingTimeSec > 0) {
                out += when (kindOf(a.sportType)) {
                    SportKind.RIDE -> StatValue(
                        "평균 속도",
                        String.format(Locale.US, "%.1f", a.distanceMeters / a.movingTimeSec * 3.6),
                        "km/h",
                    )
                    SportKind.SWIM -> StatValue("평균 페이스", cardPace(a.movingTimeSec / (a.distanceMeters / 100.0)), "/100m")
                    SportKind.FOOT, SportKind.OTHER ->
                        StatValue("평균 페이스", cardPace(a.movingTimeSec / (a.distanceMeters / 1000.0)), "/km")
                }
            }
        } else {
            a.averageHeartrate?.takeIf { it > 0 }?.let { out += StatValue("평균 심박수", it.roundToInt().toString(), "bpm") }
            a.maxHeartrate?.takeIf { it > 0 }?.let { out += StatValue("최고 심박수", it.roundToInt().toString(), "bpm") }
        }
        return out
    }

    /** Card style duration: "39'27", "1:13'20". */
    fun cardDuration(seconds: Int): String {
        val s = seconds.coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) {
            String.format(Locale.US, "%d:%02d'%02d", h, m, sec)
        } else {
            String.format(Locale.US, "%02d'%02d", m, sec)
        }
    }

    /** Pace value from seconds per km (or per 100 m), classic style: "5:24". */
    fun paceValue(secondsPerUnit: Double): String {
        val total = secondsPerUnit.roundToInt().coerceAtLeast(0)
        return String.format(Locale.US, "%d:%02d", total / 60, total % 60)
    }

    /** Card style pace from seconds per km (or per 100 m): "04'49". */
    fun cardPace(secondsPerUnit: Double): String {
        val total = secondsPerUnit.roundToInt().coerceAtLeast(0)
        return String.format(Locale.US, "%02d'%02d", total / 60, total % 60)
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
