package com.yuchoi.upik.core.crop

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Fits a photo into another aspect ratio without cutting it: the missing space (top and
 * bottom for a wide photo made 1:1, left and right for a tall one made wide) is filled with
 * the photo's own colours so it doesn't look like a border.
 *
 * Fill: each new row/column copies a row/column from a thin band at the photo's edge,
 * mirrored (so colours and texture continue across the seam). The deeper into the margin, the
 * more it is blended with a heavily blurred copy, so only the colours carry on outwards and
 * nothing from inside the photo (a tree, the sun…) shows up as a reflection.
 *
 * Pure Kotlin on ARGB_8888 ints so it can be unit-tested.
 */
object MarginFill {

    /** Pixels added on each side. */
    data class Padding(val top: Int, val bottom: Int, val left: Int, val right: Int) {
        val isZero: Boolean get() = top == 0 && bottom == 0 && left == 0 && right == 0
    }

    /** Band at the edge used for the mirror, as a fraction of the photo's height (or width). */
    private const val BAND = 0.12
    /** Distance over which the margin fades into the blurred copy (fraction of the margin). */
    private const val FADE = 0.5
    /** The blurred copy is computed at this long edge… */
    private const val WORK_EDGE = 256
    /** …with this box-blur radius (three passes ≈ a Gaussian). */
    private const val BLUR_RADIUS = 9

    /** Ratios closer than this count as equal (no margin needed). */
    private const val RATIO_TOLERANCE = 0.005f

    /** Padding that turns a [w]×[h] photo into [ratio] (width / height) without cropping. */
    fun padding(w: Int, h: Int, ratio: Float): Padding {
        require(w > 0 && h > 0 && ratio > 0f)
        val imageRatio = w.toFloat() / h
        if (abs(imageRatio - ratio) / ratio < RATIO_TOLERANCE) return Padding(0, 0, 0, 0)
        return if (imageRatio > ratio) {
            val total = max(0, (w / ratio).roundToInt() - h)
            Padding(total / 2, total - total / 2, 0, 0)
        } else {
            val total = max(0, (h * ratio).roundToInt() - w)
            Padding(0, 0, total / 2, total - total / 2)
        }
    }

    /** Returns the filled image of (w + left + right) × (h + top + bottom) pixels. */
    fun extend(src: IntArray, w: Int, h: Int, pad: Padding): IntArray {
        require(src.size == w * h)
        val outW = w + pad.left + pad.right
        val outH = h + pad.top + pad.bottom
        val out = IntArray(outW * outH)
        for (y in 0 until h) System.arraycopy(src, y * w, out, (y + pad.top) * outW + pad.left, w)
        if (pad.isZero) return out

        // 1. Mirror from the edge band. Rows first (photo width only), then columns (full height).
        val bandY = max(1.0, BAND * h)
        for (i in 0 until pad.top) copyRow(out, outW, pad.left, w, pad.top + depth(i, bandY, h), pad.top - 1 - i)
        for (i in 0 until pad.bottom) copyRow(out, outW, pad.left, w, pad.top + h - 1 - depth(i, bandY, h), pad.top + h + i)
        val bandX = max(1.0, BAND * w)
        for (i in 0 until pad.left) copyCol(out, outW, outH, pad.left + depth(i, bandX, w), pad.left - 1 - i)
        for (i in 0 until pad.right) copyCol(out, outW, outH, pad.left + w - 1 - depth(i, bandX, w), pad.left + w + i)

        // 2. Blend the margin with a blurred copy, more the further from the photo.
        val scale = min(1.0, WORK_EDGE.toDouble() / max(outW, outH))
        val sw = max(1, (outW * scale).roundToInt())
        val sh = max(1, (outH * scale).roundToInt())
        val small = boxDownscale(out, outW, outH, sw, sh)
        repeat(3) { blur(small, sw, sh, BLUR_RADIUS) }

        val fadeTop = max(1.0, pad.top * FADE)
        val fadeBottom = max(1.0, pad.bottom * FADE)
        val fadeLeft = max(1.0, pad.left * FADE)
        val fadeRight = max(1.0, pad.right * FADE)
        for (y in 0 until outH) {
            val dy = when {
                y < pad.top -> (pad.top - y) / fadeTop
                y >= pad.top + h -> (y - pad.top - h + 1) / fadeBottom
                else -> 0.0
            }
            for (x in 0 until outW) {
                val dx = when {
                    x < pad.left -> (pad.left - x) / fadeLeft
                    x >= pad.left + w -> (x - pad.left - w + 1) / fadeRight
                    else -> 0.0
                }
                if (dx == 0.0 && dy == 0.0) continue
                val t = min(1.0, max(dx, dy))
                val weight = t * t * (3 - 2 * t) // smoothstep: 0 at the seam, 1 far out
                val i = y * outW + x
                out[i] = mix(out[i], sample(small, sw, sh, (x + 0.5) * sw / outW - 0.5, (y + 0.5) * sh / outH - 0.5), weight)
            }
        }
        return out
    }

    /**
     * How many rows inside the edge the i-th margin row copies: like a mirror next to the
     * seam (1, 2, 3, …), but never deeper than [band].
     */
    internal fun depth(i: Int, band: Double, size: Int): Int =
        min(size - 1, max(1, (band * (1.0 - exp(-(i + 1) / band))).roundToInt()))

    private fun copyRow(a: IntArray, stride: Int, x0: Int, len: Int, fromY: Int, toY: Int) {
        System.arraycopy(a, fromY * stride + x0, a, toY * stride + x0, len)
    }

    private fun copyCol(a: IntArray, stride: Int, rows: Int, fromX: Int, toX: Int) {
        for (y in 0 until rows) a[y * stride + toX] = a[y * stride + fromX]
    }

    /** Area-average downscale of ARGB pixels into float RGB planes (r, g, b interleaved). */
    private fun boxDownscale(src: IntArray, w: Int, h: Int, sw: Int, sh: Int): FloatArray {
        val sum = FloatArray(sw * sh * 3)
        val count = IntArray(sw * sh)
        for (y in 0 until h) {
            val sy = min(sh - 1, y * sh / h)
            for (x in 0 until w) {
                val sx = min(sw - 1, x * sw / w)
                val p = src[y * w + x]
                val j = sy * sw + sx
                sum[j * 3] += ((p shr 16) and 0xFF).toFloat()
                sum[j * 3 + 1] += ((p shr 8) and 0xFF).toFloat()
                sum[j * 3 + 2] += (p and 0xFF).toFloat()
                count[j]++
            }
        }
        for (j in count.indices) {
            val n = max(1, count[j]).toFloat()
            sum[j * 3] /= n
            sum[j * 3 + 1] /= n
            sum[j * 3 + 2] /= n
        }
        return sum
    }

    /** One horizontal + vertical box-blur pass (edges clamped), in place. */
    private fun blur(img: FloatArray, w: Int, h: Int, r: Int) {
        val line = FloatArray(max(w, h) * 3)
        for (y in 0 until h) {
            for (x in 0 until w) for (c in 0..2) line[x * 3 + c] = img[(y * w + x) * 3 + c]
            for (x in 0 until w) for (c in 0..2) {
                var acc = 0f
                for (k in -r..r) acc += line[(x + k).coerceIn(0, w - 1) * 3 + c]
                img[(y * w + x) * 3 + c] = acc / (2 * r + 1)
            }
        }
        for (x in 0 until w) {
            for (y in 0 until h) for (c in 0..2) line[y * 3 + c] = img[(y * w + x) * 3 + c]
            for (y in 0 until h) for (c in 0..2) {
                var acc = 0f
                for (k in -r..r) acc += line[(y + k).coerceIn(0, h - 1) * 3 + c]
                img[(y * w + x) * 3 + c] = acc / (2 * r + 1)
            }
        }
    }

    /** Bilinear sample of the blurred copy, packed as opaque ARGB. */
    private fun sample(img: FloatArray, w: Int, h: Int, fx: Double, fy: Double): Int {
        val x = fx.coerceIn(0.0, (w - 1).toDouble())
        val y = fy.coerceIn(0.0, (h - 1).toDouble())
        val x0 = x.toInt()
        val y0 = y.toInt()
        val x1 = min(w - 1, x0 + 1)
        val y1 = min(h - 1, y0 + 1)
        val ax = (x - x0).toFloat()
        val ay = (y - y0).toFloat()
        var argb = 0xFF shl 24
        for (c in 0..2) {
            val top = img[(y0 * w + x0) * 3 + c] * (1 - ax) + img[(y0 * w + x1) * 3 + c] * ax
            val bottom = img[(y1 * w + x0) * 3 + c] * (1 - ax) + img[(y1 * w + x1) * 3 + c] * ax
            val v = (top * (1 - ay) + bottom * ay).roundToInt().coerceIn(0, 255)
            argb = argb or (v shl (16 - 8 * c))
        }
        return argb
    }

    private fun mix(a: Int, b: Int, t: Double): Int {
        var argb = 0xFF shl 24
        for (shift in intArrayOf(16, 8, 0)) {
            val ca = (a shr shift) and 0xFF
            val cb = (b shr shift) and 0xFF
            argb = argb or ((ca + (cb - ca) * t).roundToInt().coerceIn(0, 255) shl shift)
        }
        return argb
    }
}
