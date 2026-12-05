package com.yuchoi.upik.core.color

import kotlin.math.min
import kotlin.math.sqrt

/**
 * Per-pixel colour processing on packed ARGB ints (non-premultiplied, as returned by
 * `Bitmap.getPixels`). Kept free of Android APIs so it can be unit tested on the JVM.
 */
object ColorMath {

    /**
     * Applies [lut] (when not null) and a [vignette] (when non-zero) to [rows] rows of
     * [pixels] in place. Alpha is preserved.
     *
     * @param yOffset y of the first row within the full image (needed for the vignette).
     * @param imageHeight height of the full image (needed for the vignette).
     * @param vignette -1..1; positive darkens the edges, negative brightens them.
     */
    fun process(
        pixels: IntArray,
        width: Int,
        rows: Int,
        yOffset: Int,
        imageHeight: Int,
        lut: Lut3D?,
        vignette: Float,
    ) {
        val vig = vignette.coerceIn(-1f, 1f)
        if (lut == null && vig == 0f) return

        val data = lut?.data
        val n = lut?.size ?: 2
        val n1 = n - 1
        // For every 8-bit value: lower grid index and interpolation weight.
        val idx = IntArray(256)
        val frac = FloatArray(256)
        for (v in 0..255) {
            val f = v * n1 / 255f
            val i = min(f.toInt(), n1 - 1)
            idx[v] = i
            frac[v] = f - i
        }
        val sR = 3
        val sG = n * 3
        val sB = n * n * 3

        // Elliptical vignette, normalised so the corners sit at distance 1.
        val dx2 = if (vig != 0f) {
            FloatArray(width) { x ->
                val d = (x + 0.5f) / width * 2f - 1f
                d * d
            }
        } else {
            null
        }

        var i = 0
        for (row in 0 until rows) {
            val dy = (yOffset + row + 0.5f) / imageHeight * 2f - 1f
            val dy2 = dy * dy
            for (x in 0 until width) {
                val p = pixels[i]
                val r8 = (p shr 16) and 0xFF
                val g8 = (p shr 8) and 0xFF
                val b8 = p and 0xFF
                var r: Float
                var g: Float
                var b: Float
                if (data != null) {
                    val fr = frac[r8]
                    val fg = frac[g8]
                    val fb = frac[b8]
                    val base = idx[b8] * sB + idx[g8] * sG + idx[r8] * sR
                    r = trilinear(data, base, sR, sG, sB, fr, fg, fb)
                    g = trilinear(data, base + 1, sR, sG, sB, fr, fg, fb)
                    b = trilinear(data, base + 2, sR, sG, sB, fr, fg, fb)
                } else {
                    r = r8 / 255f
                    g = g8 / 255f
                    b = b8 / 255f
                }
                if (dx2 != null) {
                    val w = smoothstep(0.35f, 1f, sqrt((dx2[x] + dy2) * 0.5f))
                    if (vig > 0f) {
                        val k = 1f - vig * 0.8f * w
                        r *= k
                        g *= k
                        b *= k
                    } else {
                        val k = -vig * 0.7f * w
                        r += (1f - r) * k
                        g += (1f - g) * k
                        b += (1f - b) * k
                    }
                }
                pixels[i] = (p and -0x1000000) or (to8(r) shl 16) or (to8(g) shl 8) or to8(b)
                i++
            }
        }
    }

    @Suppress("NOTHING_TO_INLINE")
    private inline fun trilinear(
        d: FloatArray,
        base: Int,
        sR: Int,
        sG: Int,
        sB: Int,
        fr: Float,
        fg: Float,
        fb: Float,
    ): Float {
        val c00 = d[base] + (d[base + sR] - d[base]) * fr
        val c10 = d[base + sG] + (d[base + sG + sR] - d[base + sG]) * fr
        val c01 = d[base + sB] + (d[base + sB + sR] - d[base + sB]) * fr
        val c11 = d[base + sB + sG] + (d[base + sB + sG + sR] - d[base + sB + sG]) * fr
        val c0 = c00 + (c10 - c00) * fg
        val c1 = c01 + (c11 - c01) * fg
        return c0 + (c1 - c0) * fb
    }

    @Suppress("NOTHING_TO_INLINE")
    private inline fun to8(v: Float): Int {
        val i = (v * 255f + 0.5f).toInt()
        return if (i < 0) 0 else if (i > 255) 255 else i
    }
}
