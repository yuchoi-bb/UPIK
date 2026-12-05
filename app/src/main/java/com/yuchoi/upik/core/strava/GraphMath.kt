package com.yuchoi.upik.core.strava

import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/** A route projected onto a bitmap: x,y pairs in pixels plus the bitmap size. */
class RouteProjection(val coords: FloatArray, val width: Int, val height: Int)

/** A graph series ready to plot (x and y of equal length, at least 2 points). */
class Series(val xs: DoubleArray, val ys: DoubleArray)

/** Geometry helpers for the elevation/heart-rate graphs and the route sticker. */
object GraphMath {

    /** Points per graph: enough to keep interval peaks (≈ 2 px each on the sticker). */
    const val GRAPH_POINTS = 600

    /** Averages consecutive samples into at most [buckets] points. */
    fun downsample(xs: DoubleArray, ys: DoubleArray, buckets: Int): Series {
        val n = min(xs.size, ys.size)
        if (n <= buckets) return Series(xs.copyOf(n), ys.copyOf(n))
        val outX = DoubleArray(buckets)
        val outY = DoubleArray(buckets)
        for (b in 0 until buckets) {
            val from = (b.toLong() * n / buckets).toInt()
            val to = max(from + 1, ((b + 1).toLong() * n / buckets).toInt())
            var sx = 0.0
            var sy = 0.0
            for (i in from until to) {
                sx += xs[i]
                sy += ys[i]
            }
            outX[b] = sx / (to - from)
            outY[b] = sy / (to - from)
        }
        return Series(outX, outY)
    }

    /** Centred moving average; the window shrinks at the edges. */
    fun movingAverage(values: DoubleArray, window: Int): DoubleArray {
        if (window <= 1 || values.size < 3) return values.copyOf()
        val half = window / 2
        return DoubleArray(values.size) { i ->
            val from = max(0, i - half)
            val to = min(values.size - 1, i + half)
            var sum = 0.0
            for (j in from..to) sum += values[j]
            sum / (to - from + 1)
        }
    }

    /**
     * Maps a series into the rectangle ([left], [top], [width], [height]) as x,y pixel pairs.
     * Y is padded by [padFraction] of the value range so peaks don't touch the edges.
     */
    fun toPoints(
        xs: DoubleArray,
        ys: DoubleArray,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        padFraction: Double = 0.08,
        xRange: ClosedFloatingPointRange<Double>? = null,
        yRange: ClosedFloatingPointRange<Double>? = null,
    ): FloatArray {
        val n = min(xs.size, ys.size)
        val out = FloatArray(n * 2)
        if (n == 0) return out
        var xMin = xs[0]
        var xMax = xs[0]
        var yMin = ys[0]
        var yMax = ys[0]
        for (i in 0 until n) {
            xMin = min(xMin, xs[i])
            xMax = max(xMax, xs[i])
            yMin = min(yMin, ys[i])
            yMax = max(yMax, ys[i])
        }
        // A shared x-range lines up two series drawn in the same graph.
        if (xRange != null) {
            xMin = xRange.start
            xMax = xRange.endInclusive
        }
        // An explicit y-range (e.g. a labelled scale) replaces the data range and padding.
        val fixedY = yRange != null
        if (yRange != null) {
            yMin = yRange.start
            yMax = yRange.endInclusive
        }
        if (yMax - yMin < 1e-9) {
            yMin -= 1.0
            yMax += 1.0
        }
        val pad = if (fixedY) 0.0 else (yMax - yMin) * padFraction
        val lo = yMin - pad
        val hi = yMax + pad
        val useIndex = xMax - xMin < 1e-9
        for (i in 0 until n) {
            val fx = if (useIndex) i.toDouble() / max(1, n - 1) else (xs[i] - xMin) / (xMax - xMin)
            val fy = (ys[i] - lo) / (hi - lo)
            out[i * 2] = (left + width * fx).toFloat()
            out[i * 2 + 1] = (top + height * (1.0 - fy)).toFloat()
        }
        return out
    }

    /** Keeps at most [maxPoints] evenly spaced points, always including the last one. */
    fun simplify(points: List<LatLng>, maxPoints: Int): List<LatLng> {
        if (points.size <= maxPoints || maxPoints < 2) return points
        val step = (points.size - 1).toDouble() / (maxPoints - 1)
        return List(maxPoints) { i -> points[min(points.size - 1, (i * step).toInt())] }.let {
            it.dropLast(1) + points.last()
        }
    }

    /**
     * Projects lat/lng (north up) to pixels, fitting the longer side into [maxSize] minus
     * [padding] on each side and keeping the true shape (longitude scaled by cos(latitude)).
     */
    fun projectRoute(points: List<LatLng>, maxSize: Int, padding: Float): RouteProjection {
        require(points.isNotEmpty()) { "route has no points" }
        val meanLat = points.sumOf { it.lat } / points.size
        val k = cos(Math.toRadians(meanLat))
        val px = DoubleArray(points.size) { points[it].lng * k }
        val py = DoubleArray(points.size) { -points[it].lat }
        val minX = px.min()
        val maxX = px.max()
        val minY = py.min()
        val maxY = py.max()
        val spanX = max(maxX - minX, 1e-9)
        val spanY = max(maxY - minY, 1e-9)
        val available = (maxSize - 2 * padding).coerceAtLeast(1f)
        val scale = available / max(spanX, spanY)
        val minSide = (2 * padding).toInt() + 1
        val width = max(minSide, ceil(spanX * scale + 2 * padding).toInt())
        val height = max(minSide, ceil(spanY * scale + 2 * padding).toInt())
        // Centre degenerate (very thin) routes inside the minimum box.
        val offX = (width - spanX * scale) / 2
        val offY = (height - spanY * scale) / 2
        val coords = FloatArray(points.size * 2)
        for (i in points.indices) {
            coords[i * 2] = (offX + (px[i] - minX) * scale).toFloat()
            coords[i * 2 + 1] = (offY + (py[i] - minY) * scale).toFloat()
        }
        return RouteProjection(coords, width, height)
    }

    /** The x-range covering both series (for drawing them on one axis). */
    fun sharedRange(a: Series, b: Series): ClosedFloatingPointRange<Double> =
        min(a.xs.min(), b.xs.min())..max(a.xs.max(), b.xs.max())

    /** Graph x-axis: elapsed seconds like Strava's charts, else distance, else sample index. */
    fun timeAxis(streams: ActivityStreams, n: Int): DoubleArray =
        streams.time?.takeIf { it.size == n }?.let { t -> DoubleArray(n) { t[it].toDouble() } }
            ?: streams.distance?.takeIf { it.size == n }
            ?: DoubleArray(n) { it.toDouble() }

    /** Elevation over time (lightly smoothed against GPS/barometer noise). */
    fun elevationSeries(streams: ActivityStreams): Series? {
        val alt = streams.altitude ?: return null
        if (alt.size < 2) return null
        val d = downsample(timeAxis(streams, alt.size), alt, GRAPH_POINTS)
        return Series(d.xs, movingAverage(d.ys, 5))
    }

    /** Minimum height of the elevation scale (m), so a flat run doesn't look hilly. */
    const val MIN_ELEVATION_SPAN = 20.0

    /** Elevation scale: the data range, widened around its middle to [MIN_ELEVATION_SPAN]. */
    fun elevationRange(series: Series): ClosedFloatingPointRange<Double> {
        val lo = series.ys.min()
        val hi = series.ys.max()
        if (hi - lo >= MIN_ELEVATION_SPAN) return lo..hi
        val mid = (lo + hi) / 2
        return (mid - MIN_ELEVATION_SPAN / 2)..(mid + MIN_ELEVATION_SPAN / 2)
    }

    /** Heart rate over time, dropping sensor dropouts (0 bpm); keeps interval peaks. */
    fun heartrateSeries(streams: ActivityStreams): Series? {
        val hr = streams.heartrate ?: return null
        val base = timeAxis(streams, hr.size)
        val keep = hr.indices.filter { hr[it] > 0 }
        if (keep.size < 2) return null
        val xs = DoubleArray(keep.size) { base[keep[it]] }
        val ys = DoubleArray(keep.size) { hr[keep[it]].toDouble() }
        val d = downsample(xs, ys, GRAPH_POINTS)
        return Series(d.xs, movingAverage(d.ys, 3))
    }

    /** Below this (m/s, ≈ 20:50 /km) a sample counts as stopped. */
    const val MIN_MOVING_SPEED = 0.8

    /** Strava's velocity_smooth (m/s), else speed derived from the distance and time streams. */
    fun rawSpeed(streams: ActivityStreams): DoubleArray? =
        streams.velocity?.takeIf { it.size >= 2 } ?: deriveSpeed(streams)

    /**
     * Speed (m/s) over time for pace/speed graphs, lightly smoothed. Stops stay in (≈ 0),
     * so rests show as drops like in Strava's own chart.
     */
    fun speedSeries(streams: ActivityStreams): Series? {
        val v = rawSpeed(streams) ?: return null
        val d = downsample(timeAxis(streams, v.size), v, GRAPH_POINTS)
        return Series(d.xs, movingAverage(d.ys, 3))
    }

    /** Speed (m/s) from the distance and time streams, centred over ±[half] samples. */
    fun deriveSpeed(streams: ActivityStreams, half: Int = 5): DoubleArray? {
        val d = streams.distance ?: return null
        val t = streams.time?.takeIf { it.size == d.size } ?: return null
        if (d.size < 2) return null
        return DoubleArray(d.size) { i ->
            val a = max(0, i - half)
            val b = min(d.size - 1, i + half)
            val dt = t[b] - t[a]
            if (dt <= 0) 0.0 else (d[b] - d[a]) / dt
        }
    }

    /** Pace scale in seconds per unit distance: [fastest] at the top, [slowest] at the floor. */
    class PaceScale(val fastest: Double, val slowest: Double)

    /**
     * Fastest = best moving speed (Strava's 최고). Slowest = the slow end of moving (5th
     * percentile), at most twice [averagePace], so recoveries and stops sit on the floor
     * instead of squashing the efforts. Null without moving samples.
     */
    fun paceScale(speeds: DoubleArray, unit: Double, averagePace: Double?): PaceScale? {
        val moving = speeds.filter { it >= MIN_MOVING_SPEED }.sorted()
        if (moving.size < 2) return null
        val fastest = unit / moving.last()
        var slowest = unit / moving[(moving.size * 0.05).toInt().coerceIn(0, moving.size - 1)]
        if (averagePace != null && averagePace > 0) slowest = min(slowest, averagePace * 2)
        slowest = max(slowest, fastest + 30.0)
        return PaceScale(fastest, slowest)
    }

    /** Pace (s per unit) of a speed sample on [scale]; stops and slow parts sit on the floor. */
    fun paceOnScale(speed: Double, unit: Double, scale: PaceScale): Double =
        if (speed < MIN_MOVING_SPEED) scale.slowest else (unit / speed).coerceIn(scale.fastest, scale.slowest)

    /** Route points: the full-resolution stream when available, else the summary polyline. */
    fun routePoints(streams: ActivityStreams?, summaryPolyline: String?): List<LatLng>? {
        streams?.latlng?.takeIf { it.size >= 2 }?.let { return it }
        val decoded = summaryPolyline?.takeIf { it.isNotEmpty() }?.let { Polyline.decode(it) }
        return decoded?.takeIf { it.size >= 2 }
    }
}
