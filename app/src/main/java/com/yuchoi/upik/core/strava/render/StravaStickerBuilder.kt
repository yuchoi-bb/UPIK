package com.yuchoi.upik.core.strava.render

import android.graphics.Bitmap
import com.yuchoi.upik.core.strava.ActivityStreams
import com.yuchoi.upik.core.strava.GraphMath
import com.yuchoi.upik.core.strava.StravaActivity
import com.yuchoi.upik.core.strava.StravaFormat
import com.yuchoi.upik.core.strava.StravaStickerKind
import com.yuchoi.upik.core.strava.StravaStickerOptions

class StravaStickerResult(
    /** Rendered stickers in placement order (the last one ends up selected). */
    val stickers: List<Pair<StravaStickerKind, Bitmap>>,
    /** Requested stickers that could not be made because the activity lacks that data. */
    val skipped: List<StravaStickerKind>,
)

object StravaStickerBuilder {

    fun build(
        activity: StravaActivity,
        streams: ActivityStreams?,
        options: StravaStickerOptions,
    ): StravaStickerResult {
        val color = options.color
        val made = mutableListOf<Pair<StravaStickerKind, Bitmap>>()
        val skipped = mutableListOf<StravaStickerKind>()

        if (options.route) {
            val points = GraphMath.routePoints(streams, activity.summaryPolyline)
            if (points != null) {
                made += StravaStickerKind.ROUTE to StravaStickerRenderer.route(points, color)
            } else {
                skipped += StravaStickerKind.ROUTE
            }
        }
        if (options.elevation) {
            val series = streams?.let { GraphMath.elevationSeries(it) }
            if (series != null) {
                made += StravaStickerKind.ELEVATION to
                    StravaStickerRenderer.graph(series, StravaFormat.elevationCaption(activity), color)
            } else {
                skipped += StravaStickerKind.ELEVATION
            }
        }
        if (options.heartrate) {
            val series = streams?.let { GraphMath.heartrateSeries(it) }
            if (series != null) {
                val caption = StravaFormat.heartrateCaption(
                    activity.averageHeartrate ?: series.ys.average(),
                    activity.maxHeartrate ?: series.ys.max(),
                )
                made += StravaStickerKind.HEARTRATE to StravaStickerRenderer.graph(series, caption, color)
            } else {
                skipped += StravaStickerKind.HEARTRATE
            }
        }
        if (options.stats) {
            made += StravaStickerKind.STATS to StravaStickerRenderer.stats(StravaFormat.statsItems(activity), color)
        }
        return StravaStickerResult(made, skipped)
    }
}
