package com.yuchoi.upik.core.strava.render

import android.graphics.Bitmap
import com.yuchoi.upik.core.strava.ActivityStreams
import com.yuchoi.upik.core.strava.GraphMath
import com.yuchoi.upik.core.strava.StickerColor
import com.yuchoi.upik.core.strava.StravaActivity
import com.yuchoi.upik.core.strava.StravaFormat
import com.yuchoi.upik.core.strava.StravaStickerKind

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

        fun heartrateCaption(): String? {
            val hr = heartrate ?: return null
            return StravaFormat.heartrateCaption(
                activity.averageHeartrate ?: hr.ys.average(),
                activity.maxHeartrate ?: hr.ys.max(),
            )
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
                StravaStickerKind.STATS ->
                    StravaStickerRenderer.stats(StravaFormat.statsItems(activity), color)
            }
            if (bitmap != null) made += kind to bitmap else skipped += kind
        }
        return StravaStickerResult(made, skipped)
    }
}
