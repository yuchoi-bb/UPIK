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
    /** Graph stickers, so they can be drawn again when resized (text keeps its size). */
    val graphs: Map<StravaStickerKind, GraphContent> = emptyMap(),
)

/** A pace (or speed) graph ready to draw: series on its scale, scale labels, caption. */
class PaceView(
    val series: Series,
    val range: ClosedFloatingPointRange<Double>,
    val name: String,
    val topLabel: String,
    val bottomLabel: String,
    val caption: String,
)

object StravaStickerBuilder {

    /** Pace over time (speed for rides) on its scale, or null without speed data. */
    fun paceView(activity: StravaActivity, streams: ActivityStreams?): PaceView? {
        val s = streams ?: return null
        val v = GraphMath.speedSeries(s) ?: return null
        val raw = GraphMath.rawSpeed(s) ?: return null
        return paceViewOf(activity, v, raw)
    }

    private fun paceViewOf(activity: StravaActivity, v: Series, raw: DoubleArray): PaceView? {
        val sport = StravaFormat.kindOf(activity.sportType)
        if (sport == SportKind.RIDE) {
            val top = raw.max() * 3.6
            if (top <= 0.0) return null
            fun kmh(x: Double) = String.format(Locale.US, "%.1f", x)
            val avg = if (activity.movingTimeSec > 0) activity.distanceMeters / activity.movingTimeSec * 3.6 else null
            return PaceView(
                series = Series(v.xs, DoubleArray(v.ys.size) { v.ys[it] * 3.6 }),
                range = 0.0..top,
                name = "속도",
                topLabel = "${kmh(top)} km/h",
                bottomLabel = "0 km/h",
                caption = "속도 " + listOfNotNull(avg?.let { "평균 ${kmh(it)}" }, "최고 ${kmh(top)} km/h").joinToString(" · "),
            )
        }
        val unit = if (sport == SportKind.SWIM) 100.0 else 1000.0
        val suffix = if (sport == SportKind.SWIM) "/100m" else "/km"
        val average = if (activity.distanceMeters > 0 && activity.movingTimeSec > 0) {
            activity.movingTimeSec / (activity.distanceMeters / unit)
        } else {
            null
        }
        val scale = GraphMath.paceScale(raw, unit, average) ?: return null
        return PaceView(
            // Negative pace: faster (smaller) is higher.
            series = Series(v.xs, DoubleArray(v.ys.size) { -GraphMath.paceOnScale(v.ys[it], unit, scale) }),
            range = -scale.slowest..-scale.fastest,
            name = "페이스",
            topLabel = "${StravaFormat.cardPace(scale.fastest)} $suffix",
            bottomLabel = "${StravaFormat.cardPace(scale.slowest)} $suffix",
            caption = "페이스 " + listOfNotNull(
                average?.let { "평균 ${StravaFormat.paceValue(it)}" },
                "최고 ${StravaFormat.paceValue(scale.fastest)} $suffix",
            ).joinToString(" · "),
        )
    }

    /** "심박 평균 164 · 최고 179" from the activity, falling back to the stream. */
    fun heartrateCaption(activity: StravaActivity, hr: Series?): String? {
        if (hr == null) return null
        return StravaFormat.heartrateCaption(activity.averageHeartrate ?: hr.ys.average(), activity.maxHeartrate ?: hr.ys.max())
    }

    /** Default bitmap sizes (same as before graphs became resizable). */
    private val LINE_SIZE = 1200 to 440
    private val COMBINED_SIZE = 1200 to 480
    private val CARD_SIZE = 1400 to 400

    /** Renders [kinds] (route always in Strava orange; the rest in [color]). */
    fun build(
        activity: StravaActivity,
        streams: ActivityStreams?,
        kinds: List<StravaStickerKind>,
        color: StickerColor,
    ): StravaStickerResult {
        val made = mutableListOf<Pair<StravaStickerKind, Bitmap>>()
        val skipped = mutableListOf<StravaStickerKind>()
        val graphs = HashMap<StravaStickerKind, GraphContent>()
        val elevation by lazy { streams?.let { GraphMath.elevationSeries(it) } }
        val heartrate by lazy { streams?.let { GraphMath.heartrateSeries(it) } }
        val speed by lazy { streams?.let { GraphMath.speedSeries(it) } }
        val rawSpeed by lazy { streams?.let { GraphMath.rawSpeed(it) } }

        /**
         * Pace over time (faster = higher; stops sit on the floor like in Strava's chart),
         * or speed for rides: series on its scale, labels and caption.
         */
        fun paceView(): PaceView? {
            val v = speed ?: return null
            val raw = rawSpeed ?: return null
            return paceViewOf(activity, v, raw)
        }

        fun heartrateCaption(): String? {
            val hr = heartrate ?: return null
            return StravaFormat.heartrateCaption(
                activity.averageHeartrate ?: hr.ys.average(),
                activity.maxHeartrate ?: hr.ys.max(),
            )
        }

        // ---- card graphs (scale on the right, labels from the raw data where possible)

        fun heartrateCard(): GraphContent? {
            val series = heartrate ?: return null
            val raw = streams?.heartrate?.filter { it > 0 }.orEmpty()
            val lo = raw.minOrNull()?.toDouble() ?: series.ys.min()
            val hi = raw.maxOrNull()?.toDouble() ?: series.ys.max()
            return StravaStickerRenderer.axisContent(
                series, "심박수", "${hi.roundToInt()} bpm", "${lo.roundToInt()} bpm", lo..hi, color,
            )
        }

        fun elevationCard(): GraphContent? {
            val series = elevation ?: return null
            // Flat runs keep a minimum scale so they don't look hilly.
            val range = GraphMath.elevationRange(series)
            return StravaStickerRenderer.axisContent(
                series, "고도", "${range.endInclusive.roundToInt()} m", "${range.start.roundToInt()} m", range, color,
            )
        }

        fun paceCard(): GraphContent? = paceView()?.let {
            StravaStickerRenderer.axisContent(it.series, it.name, it.topLabel, it.bottomLabel, it.range, color)
        }

        /** A card graph slot falls back to another card graph the activity has data for. */
        fun cardGraph(order: List<StravaStickerKind>): GraphContent? {
            for (k in order) {
                if (k != order.first() && k in kinds) continue
                val content = when (k) {
                    StravaStickerKind.PACE_CARD -> paceCard()
                    StravaStickerKind.HEARTRATE_CARD -> heartrateCard()
                    StravaStickerKind.ELEVATION_CARD -> elevationCard()
                    else -> null
                }
                if (content != null) return content
            }
            return null
        }

        for (kind in kinds) {
            // Graphs are kept as content so they can be drawn again at another size.
            val graph: Pair<GraphContent, Pair<Int, Int>>? = when (kind) {
                StravaStickerKind.ELEVATION -> elevation?.let {
                    StravaStickerRenderer.graphContent(
                        it, StravaFormat.elevationCaption(activity), color, yRange = GraphMath.elevationRange(it),
                    ) to LINE_SIZE
                }
                StravaStickerKind.PACE ->
                    paceView()?.let { StravaStickerRenderer.graphContent(it.series, it.caption, color, yRange = it.range) to LINE_SIZE }
                StravaStickerKind.HEARTRATE ->
                    heartrate?.let {
                        StravaStickerRenderer.graphContent(it, heartrateCaption(), color, heartZones = true) to LINE_SIZE
                    }
                StravaStickerKind.PACE_HEART -> {
                    val p = paceView()
                    val h = heartrate
                    when {
                        p != null && h != null -> StravaStickerRenderer.paceHeartContent(
                            p.series, p.range, h, p.caption, heartrateCaption(), color,
                        ) to COMBINED_SIZE
                        // Only one series available: still fill the slot with that graph.
                        p != null -> StravaStickerRenderer.graphContent(p.series, p.caption, color, yRange = p.range) to LINE_SIZE
                        h != null -> StravaStickerRenderer.graphContent(h, heartrateCaption(), color, heartZones = true) to LINE_SIZE
                        else -> null
                    }
                }
                StravaStickerKind.COMBINED -> {
                    val e = elevation
                    val h = heartrate
                    when {
                        e != null && h != null -> StravaStickerRenderer.combinedContent(
                            e, h, StravaFormat.elevationCaption(activity), heartrateCaption(), color,
                            elevationRange = GraphMath.elevationRange(e),
                        ) to COMBINED_SIZE
                        // Only one series available: still fill the slot with that graph.
                        e != null -> StravaStickerRenderer.graphContent(
                            e, StravaFormat.elevationCaption(activity), color, yRange = GraphMath.elevationRange(e),
                        ) to LINE_SIZE
                        h != null -> StravaStickerRenderer.graphContent(h, heartrateCaption(), color, heartZones = true) to LINE_SIZE
                        else -> null
                    }
                }
                StravaStickerKind.PACE_CARD -> cardGraph(
                    listOf(StravaStickerKind.PACE_CARD, StravaStickerKind.HEARTRATE_CARD, StravaStickerKind.ELEVATION_CARD),
                )?.let { it to CARD_SIZE }
                StravaStickerKind.HEARTRATE_CARD -> cardGraph(
                    listOf(StravaStickerKind.HEARTRATE_CARD, StravaStickerKind.PACE_CARD, StravaStickerKind.ELEVATION_CARD),
                )?.let { it to CARD_SIZE }
                StravaStickerKind.ELEVATION_CARD -> elevationCard()?.let { it to CARD_SIZE }
                else -> null
            }
            val bitmap: Bitmap? = if (graph != null) {
                val (content, size) = graph
                graphs[kind] = content
                content.render(size.first, size.second)
            } else {
                when (kind) {
                    StravaStickerKind.ROUTE ->
                        GraphMath.routePoints(streams, activity.summaryPolyline)?.let { StravaStickerRenderer.route(it) }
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
                    // Graph kinds without data end up here.
                    else -> null
                }
            }
            if (bitmap != null) made += kind to bitmap else skipped += kind
        }
        return StravaStickerResult(made, skipped, graphs)
    }
}
