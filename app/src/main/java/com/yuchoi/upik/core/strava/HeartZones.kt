package com.yuchoi.upik.core.strava

import kotlin.math.max
import kotlin.math.min

/**
 * Colours for heart-rate lines: calm blue/green at low rates, amber and orange as it climbs,
 * red from [RED_FROM] bpm, so hard efforts stand out. Pure Kotlin (unit-tested); the
 * renderer turns [gradient] into a vertical shader, which colours the line by its value.
 */
object HeartZones {

    const val RED_FROM = 170.0

    /** (bpm, colour) anchors, low to high; colours in between are blended. */
    val anchors: List<Pair<Double, Int>> = listOf(
        110.0 to 0xFF4FC3F7.toInt(), // light blue
        135.0 to 0xFF66BB6A.toInt(), // green
        152.0 to 0xFFFFCA28.toInt(), // amber
        166.0 to 0xFFFF7043.toInt(), // orange
        RED_FROM to 0xFFFF1744.toInt(), // red
    )

    /** Colour for [bpm]. */
    fun colorAt(bpm: Double): Int {
        val first = anchors.first()
        val last = anchors.last()
        if (bpm <= first.first) return first.second
        if (bpm >= last.first) return last.second
        for (i in 1 until anchors.size) {
            val (b1, c1) = anchors[i]
            if (bpm <= b1) {
                val (b0, c0) = anchors[i - 1]
                return blend(c0, c1, ((bpm - b0) / (b1 - b0)).toFloat())
            }
        }
        return last.second
    }

    /**
     * Colour stops for a vertical gradient over a graph whose top is [hi] bpm and bottom
     * [lo] bpm: positions go 0 (top) → 1 (bottom), strictly increasing.
     */
    fun gradient(lo: Double, hi: Double): Pair<IntArray, FloatArray> {
        if (hi - lo < 1e-6) {
            val c = colorAt(hi)
            return intArrayOf(c, c) to floatArrayOf(0f, 1f)
        }
        val colors = ArrayList<Int>()
        val positions = ArrayList<Float>()
        fun add(bpm: Double) {
            val p = ((hi - bpm) / (hi - lo)).toFloat()
            if (positions.isNotEmpty() && p <= positions.last()) return
            colors += colorAt(bpm)
            positions += p
        }
        add(hi)
        for ((bpm, _) in anchors.asReversed()) if (bpm < hi && bpm > lo) add(bpm)
        add(lo)
        return colors.toIntArray() to positions.toFloatArray()
    }

    /** Vertical range for a heart-rate series: data range with [padFraction] room. */
    fun range(ys: DoubleArray, padFraction: Double = 0.12): ClosedFloatingPointRange<Double> {
        var lo = ys.minOrNull() ?: 0.0
        var hi = ys.maxOrNull() ?: 0.0
        if (hi - lo < 1e-9) {
            lo -= 1.0
            hi += 1.0
        }
        val pad = (hi - lo) * padFraction
        return (lo - pad)..(hi + pad)
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        val u = min(1f, max(0f, t))
        fun ch(shift: Int): Int {
            val x = (a ushr shift) and 0xFF
            val y = (b ushr shift) and 0xFF
            return (x + (y - x) * u + 0.5f).toInt().coerceIn(0, 255) shl shift
        }
        return ch(24) or ch(16) or ch(8) or ch(0)
    }
}
