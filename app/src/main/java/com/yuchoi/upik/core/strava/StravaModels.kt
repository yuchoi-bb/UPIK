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

enum class StravaStickerKind(val label: String) {
    STATS("기록"),
    ELEVATION("고도"),
    HEARTRATE("심박"),
    ROUTE("경로"),
}

data class StravaStickerOptions(
    val stats: Boolean = true,
    val elevation: Boolean = true,
    val heartrate: Boolean = true,
    val route: Boolean = true,
    val color: StickerColor = StickerColor.WHITE,
) {
    val any: Boolean get() = stats || elevation || heartrate || route

    fun isOn(kind: StravaStickerKind): Boolean = when (kind) {
        StravaStickerKind.STATS -> stats
        StravaStickerKind.ELEVATION -> elevation
        StravaStickerKind.HEARTRATE -> heartrate
        StravaStickerKind.ROUTE -> route
    }

    fun toggled(kind: StravaStickerKind): StravaStickerOptions = when (kind) {
        StravaStickerKind.STATS -> copy(stats = !stats)
        StravaStickerKind.ELEVATION -> copy(elevation = !elevation)
        StravaStickerKind.HEARTRATE -> copy(heartrate = !heartrate)
        StravaStickerKind.ROUTE -> copy(route = !route)
    }
}
