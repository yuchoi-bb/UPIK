package com.yuchoi.upik.core.color

import kotlin.math.min

/**
 * A 3D colour lookup table.
 *
 * Layout follows the `.cube` convention: red changes fastest, then green, then blue.
 * Each grid entry stores r, g, b in 0..1, so [data] has `size³ × 3` floats.
 */
class Lut3D(val size: Int, val data: FloatArray) {

    init {
        require(size >= 2) { "LUT size must be >= 2 (was $size)" }
        require(data.size == size * size * size * 3) {
            "LUT data length ${data.size} does not match size $size"
        }
    }

    /** Trilinear lookup. Inputs are clamped to 0..1; the result is written to [out]. */
    fun sample(r: Float, g: Float, b: Float, out: FloatArray) {
        val n = size
        val n1 = n - 1
        val rf = r.coerceIn(0f, 1f) * n1
        val gf = g.coerceIn(0f, 1f) * n1
        val bf = b.coerceIn(0f, 1f) * n1
        val r0 = min(rf.toInt(), n1 - 1)
        val g0 = min(gf.toInt(), n1 - 1)
        val b0 = min(bf.toInt(), n1 - 1)
        val fr = rf - r0
        val fg = gf - g0
        val fb = bf - b0
        val sR = 3
        val sG = n * 3
        val sB = n * n * 3
        val base = b0 * sB + g0 * sG + r0 * sR
        for (c in 0..2) {
            val i = base + c
            val c00 = data[i] + (data[i + sR] - data[i]) * fr
            val c10 = data[i + sG] + (data[i + sG + sR] - data[i + sG]) * fr
            val c01 = data[i + sB] + (data[i + sB + sR] - data[i + sB]) * fr
            val c11 = data[i + sB + sG] + (data[i + sB + sG + sR] - data[i + sB + sG]) * fr
            val c0 = c00 + (c10 - c00) * fg
            val c1 = c01 + (c11 - c01) * fg
            out[c] = c0 + (c1 - c0) * fb
        }
    }

    companion object {
        fun identity(size: Int = 33): Lut3D = build(size) { }

        /**
         * Builds a LUT by evaluating [fn] at every grid point. [fn] receives the grid colour
         * (r, g, b in 0..1) and modifies it in place; results are clamped to 0..1.
         */
        inline fun build(size: Int, fn: (FloatArray) -> Unit): Lut3D {
            val data = FloatArray(size * size * size * 3)
            val rgb = FloatArray(3)
            val inv = 1f / (size - 1)
            var i = 0
            for (b in 0 until size) {
                for (g in 0 until size) {
                    for (r in 0 until size) {
                        rgb[0] = r * inv
                        rgb[1] = g * inv
                        rgb[2] = b * inv
                        fn(rgb)
                        data[i++] = rgb[0].coerceIn(0f, 1f)
                        data[i++] = rgb[1].coerceIn(0f, 1f)
                        data[i++] = rgb[2].coerceIn(0f, 1f)
                    }
                }
            }
            return Lut3D(size, data)
        }
    }
}
