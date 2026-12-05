package com.yuchoi.upik.core.strava

import java.time.LocalDateTime

data class LatLng(val lat: Double, val lng: Double)

/** Summary of one activity from `GET /athlete/activities` (only the fields UPIK uses). */
data class StravaActivity(
    val id: Long,
    val name: String,
    val sportType: String,
    /** Start time in the athlete's local time zone. */
    val startLocal: LocalDateTime?,
    val distanceMeters: Double,
    val movingTimeSec: Int,
    val elapsedTimeSec: Int,
    val elevationGainMeters: Double,
    val averageHeartrate: Double?,
    val maxHeartrate: Double?,
    val hasHeartrate: Boolean,
    /** Google-encoded polyline of the route, null for activities without GPS. */
    val summaryPolyline: String?,
) {
    val hasRoute: Boolean get() = !summaryPolyline.isNullOrEmpty()
}

/** Per-sample data from `GET /activities/{id}/streams`. Any stream may be missing. */
class ActivityStreams(
    val distance: DoubleArray? = null,
    val time: IntArray? = null,
    val altitude: DoubleArray? = null,
    val heartrate: IntArray? = null,
    val latlng: List<LatLng>? = null,
    /** Strava's smoothed speed (velocity_smooth), m/s. */
    val velocity: DoubleArray? = null,
)

data class TokenSet(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtEpochSec: Long,
)

/** Colour of the numbers and graph stickers. The route always uses [StravaOrange]. */
enum class StickerColor(val label: String, val argb: Int, val shadowArgb: Int) {
    WHITE("흰색", 0xFFFFFFFF.toInt(), 0x73000000),
    BLACK("검정", 0xFF111111.toInt(), 0),
}

/** Strava orange (#FC5200, Strava API brand guidelines): the route keeps its signature colour. */
object StravaOrange {
    val ARGB: Int = 0xFFFC5200.toInt()
    const val SHADOW_ARGB: Int = 0x59000000
}

enum class StravaStickerKind(val label: String, val needsStreams: Boolean) {
    STATS("기록", false),
    ELEVATION("고도", true),
    HEARTRATE("심박", true),
    ROUTE("경로", true),

    /** Pace over time (speed for rides), faster = higher. */
    PACE("페이스", true),

    /** Elevation (area) and heart rate (line) in one graph sticker. */
    COMBINED("고도+심박", true),

    /** Pace (area) and heart rate (line coloured by zone) in one graph sticker. */
    PACE_HEART("페이스+심박", true),

    /** Activity name. */
    TITLE("제목", false),

    /** Sport type and date/time, right-aligned. */
    INFO("종류·날짜", false),

    /** Card look: wide graph with a scale (min/max) on the right. */
    PACE_CARD("페이스 그래프", true),
    HEARTRATE_CARD("심박 그래프", true),
    ELEVATION_CARD("고도 그래프", true),

    /** Card look: full-width row of stats with labels below. */
    STATS_CARD("기록 한 줄", false),
    ;

    companion object {
        /** Kinds the user picks individually (COMBINED comes from the "한 장으로" switch). */
        val selectable: List<StravaStickerKind> = listOf(ROUTE, ELEVATION, HEARTRATE, PACE, STATS, TITLE, INFO)
    }
}

data class StravaStickerOptions(
    val stats: Boolean = true,
    val elevation: Boolean = true,
    val heartrate: Boolean = true,
    val route: Boolean = true,
    /** With both graphs on: draw them as one sticker. */
    val combineGraphs: Boolean = false,
    val title: Boolean = false,
    val info: Boolean = false,
    val pace: Boolean = false,
    val color: StickerColor = StickerColor.WHITE,
) {
    val any: Boolean get() = stats || elevation || heartrate || route || title || info || pace

    fun isOn(kind: StravaStickerKind): Boolean = when (kind) {
        StravaStickerKind.STATS -> stats
        StravaStickerKind.ELEVATION -> elevation
        StravaStickerKind.HEARTRATE -> heartrate
        StravaStickerKind.ROUTE -> route
        StravaStickerKind.COMBINED -> elevation && heartrate && combineGraphs && !pace
        StravaStickerKind.PACE_HEART -> pace && heartrate && combineGraphs
        StravaStickerKind.TITLE -> title
        StravaStickerKind.INFO -> info
        StravaStickerKind.PACE -> pace
        StravaStickerKind.PACE_CARD, StravaStickerKind.HEARTRATE_CARD, StravaStickerKind.ELEVATION_CARD,
        StravaStickerKind.STATS_CARD,
        -> false
    }

    fun toggled(kind: StravaStickerKind): StravaStickerOptions = when (kind) {
        StravaStickerKind.STATS -> copy(stats = !stats)
        StravaStickerKind.ELEVATION -> copy(elevation = !elevation)
        StravaStickerKind.HEARTRATE -> copy(heartrate = !heartrate)
        StravaStickerKind.ROUTE -> copy(route = !route)
        StravaStickerKind.COMBINED, StravaStickerKind.PACE_HEART -> copy(combineGraphs = !combineGraphs)
        StravaStickerKind.TITLE -> copy(title = !title)
        StravaStickerKind.INFO -> copy(info = !info)
        StravaStickerKind.PACE -> copy(pace = !pace)
        // Card stickers come from templates only.
        StravaStickerKind.PACE_CARD, StravaStickerKind.HEARTRATE_CARD, StravaStickerKind.ELEVATION_CARD,
        StravaStickerKind.STATS_CARD,
        -> this
    }

    /** Stickers to make, in placement order (route, graphs, numbers). */
    fun kinds(): List<StravaStickerKind> = buildList {
        if (route) add(StravaStickerKind.ROUTE)
        when {
            // "한 장으로" puts heart rate together with pace when pace is on, else with elevation.
            combineGraphs && heartrate && pace -> {
                if (elevation) add(StravaStickerKind.ELEVATION)
                add(StravaStickerKind.PACE_HEART)
            }
            combineGraphs && heartrate && elevation -> {
                add(StravaStickerKind.COMBINED)
            }
            else -> {
                if (elevation) add(StravaStickerKind.ELEVATION)
                if (heartrate) add(StravaStickerKind.HEARTRATE)
                if (pace) add(StravaStickerKind.PACE)
            }
        }
        if (stats) add(StravaStickerKind.STATS)
        if (title) add(StravaStickerKind.TITLE)
        if (info) add(StravaStickerKind.INFO)
    }
}
