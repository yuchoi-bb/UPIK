package com.yuchoi.upik.core.strava.render

import android.graphics.Bitmap
import com.yuchoi.upik.core.strava.ActivityStreams
import com.yuchoi.upik.core.strava.ElasticStats
import com.yuchoi.upik.core.strava.GraphMath
import com.yuchoi.upik.core.strava.Series
import com.yuchoi.upik.core.strava.SportKind
import com.yuchoi.upik.core.strava.StickerColor
import com.yuchoi.upik.core.strava.StravaActivity
import com.yuchoi.upik.core.strava.StravaFormat
import com.yuchoi.upik.core.strava.StravaStickerKind
import java.util.Locale
import kotlin.math.roundToInt

class StravaStickerResult(
    /** Rendered stickers in placement order (the last one ends up selected). */
    val stickers: List<Pair<StravaStickerKind, Bitmap>>,
    /** Requested stickers that could not be made because the activity lacks that data. */
    val skipped: List<StravaStickerKind>,
)

object StravaStickerBuilder {

    /** Renders [kinds] (route always in Strava orange; the rest in [color]). */
    fun build(
        activity: StravaActivity,
        streams: ActivityStreams?,
        kinds: List<StravaStickerKind>,
        color: StickerColor,
    ): StravaStickerResult {
        val made = mutableListOf<Pair<StravaStickerKind, Bitmap>>()
        val skipped = mutableListOf<StravaStickerKind>()
        val elevation by lazy { streams?.let { GraphMath.elevationSeries(it) } }
        val heartrate by lazy { streams?.let { GraphMath.heartrateSeries(it) } }
        val speed by lazy { streams?.let { GraphMath.speedSeries(it) } }
        val sport = StravaFormat.kindOf(activity.sportType)

        fun heartrateCaption(): String? {
            val hr = heartrate ?: return null
            return StravaFormat.heartrateCaption(
                activity.averageHeartrate ?: hr.ys.average(),
                activity.maxHeartrate ?: hr.ys.max(),
            )
        }

        // ---- card graphs (scale on the right, labels from the raw data where possible)

        fun heartrateCard(): Bitmap? {
            val series = heartrate ?: return null
            val raw = streams?.heartrate?.filter { it > 0 }.orEmpty()
            val lo = raw.minOrNull()?.toDouble() ?: series.ys.min()
            val hi = raw.maxOrNull()?.toDouble() ?: series.ys.max()
            return StravaStickerRenderer.axisGraph(
                series, "심박수", "${hi.roundToInt()} bpm", "${lo.roundToInt()} bpm", lo..hi, color,
            )
        }

        fun elevationCard(): Bitmap? {
            val series = elevation ?: return null
            val raw = streams?.altitude
            val lo = raw?.minOrNull() ?: series.ys.min()
            val hi = raw?.maxOrNull() ?: series.ys.max()
            return StravaStickerRenderer.axisGraph(
                series, "고도", "${hi.roundToInt()} m", "${lo.roundToInt()} m", lo..hi, color,
            )
        }

        /** Pace (faster = higher) for runs/walks/swims, speed for rides. */
        fun paceCard(): Bitmap? {
            val v = speed ?: return null
            val vMin = v.ys.min()
            val vMax = v.ys.max()
            if (sport == SportKind.RIDE) {
                fun kmh(x: Double) = String.format(Locale.US, "%.1f km/h", x * 3.6)
                return StravaStickerRenderer.axisGraph(v, "속도", kmh(vMax), kmh(vMin), vMin..vMax, color)
            }
            val unit = if (sport == SportKind.SWIM) 100.0 else 1000.0
            val suffix = if (sport == SportKind.SWIM) "/100m" else "/km"
            // Plot negative pace so that faster (smaller) pace is higher.
            val pace = Series(v.xs, DoubleArray(v.ys.size) { -unit / v.ys[it] })
            val fastest = unit / vMax
            val slowest = unit / vMin
            return StravaStickerRenderer.axisGraph(
                pace, "페이스",
                "${StravaFormat.cardPace(fastest)} $suffix", "${StravaFormat.cardPace(slowest)} $suffix",
                -slowest..-fastest, color,
            )
        }

        /** A card graph slot falls back to another card graph the activity has data for. */
        fun cardGraph(order: List<StravaStickerKind>): Bitmap? {
            for (k in order) {
                if (k != order.first() && k in kinds) continue
                val bitmap = when (k) {
                    StravaStickerKind.PACE_CARD -> paceCard()
                    StravaStickerKind.HEARTRATE_CARD -> heartrateCard()
                    StravaStickerKind.ELEVATION_CARD -> elevationCard()
                    else -> null
                }
                if (bitmap != null) return bitmap
            }
            return null
        }

        for (kind in kinds) {
            val bitmap: Bitmap? = when (kind) {
                StravaStickerKind.ROUTE ->
                    GraphMath.routePoints(streams, activity.summaryPolyline)?.let { StravaStickerRenderer.route(it) }
                StravaStickerKind.ELEVATION ->
                    elevation?.let { StravaStickerRenderer.graph(it, StravaFormat.elevationCaption(activity), color) }
                StravaStickerKind.HEARTRATE ->
                    heartrate?.let { StravaStickerRenderer.graph(it, heartrateCaption(), color) }
                StravaStickerKind.COMBINED -> {
                    val e = elevation
                    val h = heartrate
                    when {
                        e != null && h != null -> StravaStickerRenderer.combinedGraph(
                            e, h, StravaFormat.elevationCaption(activity), heartrateCaption(), color,
                        )
                        // Only one series available: still fill the slot with that graph.
                        e != null -> StravaStickerRenderer.graph(e, StravaFormat.elevationCaption(activity), color)
                        h != null -> StravaStickerRenderer.graph(h, heartrateCaption(), color)
                        else -> null
                    }
                }
                StravaStickerKind.STATS, StravaStickerKind.STATS_CARD -> {
                    val content = ElasticStats.contentFor(kind, activity, color)
                    content?.let { StravaStickerRenderer.elasticStats(it, it.width) }
                }
                StravaStickerKind.TITLE ->
                    StravaStickerRenderer.title(activity.name.ifBlank { StravaFormat.sportLabel(activity.sportType) }, color)
                StravaStickerKind.INFO -> StravaStickerRenderer.info(
                    StravaFormat.sportLabel(activity.sportType),
                    activity.startLocal?.let { StravaFormat.dateTime(it) },
                    color,
                )
                StravaStickerKind.PACE_CARD -> cardGraph(
                    listOf(StravaStickerKind.PACE_CARD, StravaStickerKind.HEARTRATE_CARD, StravaStickerKind.ELEVATION_CARD),
                )
                StravaStickerKind.HEARTRATE_CARD -> cardGraph(
                    listOf(StravaStickerKind.HEARTRATE_CARD, StravaStickerKind.PACE_CARD, StravaStickerKind.ELEVATION_CARD),
                )
                StravaStickerKind.ELEVATION_CARD -> elevationCard()
            }
            if (bitmap != null) made += kind to bitmap else skipped += kind
        }
        return StravaStickerResult(made, skipped)
    }
}
