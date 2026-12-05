package com.yuchoi.upik.core.erase

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * A brush stroke painted over the part to erase.
 * @property points (x, y) as fractions of the image width / height.
 * @property radius brush radius as a fraction of the image width.
 */
data class BrushStroke(val points: List<Pair<Float, Float>>, val radius: Float)

/** Rectangle in image pixels. */
data class PixelBox(val x: Int, val y: Int, val width: Int, val height: Int) {
    val right: Int get() = x + width
    val bottom: Int get() = y + height
}

/** Pixels of a region before it was erased, so the erase can be undone. */
class ErasePatch(val box: PixelBox, val pixels: IntArray)

/**
 * Turns brush strokes into the inputs of the inpainting model (pure Kotlin, unit-tested).
 *
 * Only a region around the strokes is sent to the model: the strokes' bounds plus [PAD]
 * pixels of context on each side, at least [MIN_CROP] square (the model works at 512 px),
 * kept inside the image.
 */
object EraseMath {

    const val PAD = 128
    const val MIN_CROP = 512

    /** Pixel bounds of everything painted, or null when nothing is. */
    fun bounds(strokes: List<BrushStroke>, w: Int, h: Int): PixelBox? {
        var x0 = Float.MAX_VALUE
        var y0 = Float.MAX_VALUE
        var x1 = -Float.MAX_VALUE
        var y1 = -Float.MAX_VALUE
        for (s in strokes) {
            val r = s.radius * w
            for ((fx, fy) in s.points) {
                x0 = min(x0, fx * w - r)
                y0 = min(y0, fy * h - r)
                x1 = max(x1, fx * w + r)
                y1 = max(y1, fy * h + r)
            }
        }
        if (x0 > x1) return null
        val left = floor(x0).toInt().coerceIn(0, w)
        val top = floor(y0).toInt().coerceIn(0, h)
        val right = ceil(x1).toInt().coerceIn(0, w)
        val bottom = ceil(y1).toInt().coerceIn(0, h)
        if (right <= left || bottom <= top) return null
        return PixelBox(left, top, right - left, bottom - top)
    }

    /** Square region around [b] with context, inside a [w]×[h] image. */
    fun cropRect(b: PixelBox, w: Int, h: Int): PixelBox {
        val side = max(max(b.width, b.height) + 2 * PAD, MIN_CROP)
        val cw = min(side, w)
        val ch = min(side, h)
        val cx = b.x + b.width / 2
        val cy = b.y + b.height / 2
        val x = (cx - cw / 2).coerceIn(0, w - cw)
        val y = (cy - ch / 2).coerceIn(0, h - ch)
        return PixelBox(x, y, cw, ch)
    }

    /**
     * Mask for [crop]: 0 where painted (to erase), 255 elsewhere (keep), row by row.
     * A pixel is painted when its centre is within the brush radius of a stroke.
     */
    fun rasterize(strokes: List<BrushStroke>, w: Int, h: Int, crop: PixelBox): ByteArray {
        val mask = ByteArray(crop.width * crop.height) { 0xFF.toByte() }
        for (s in strokes) {
            if (s.points.isEmpty()) continue
            val r = s.radius * w
            val pts = s.points.map { (fx, fy) -> fx * w to fy * h }
            val segments = if (pts.size == 1) listOf(pts[0] to pts[0]) else pts.zipWithNext()
            for ((a, b) in segments) paintCapsule(mask, crop, a.first, a.second, b.first, b.second, r)
        }
        return mask
    }

    /** Paints every pixel whose centre lies within [r] of the segment (ax, ay)–(bx, by). */
    private fun paintCapsule(mask: ByteArray, crop: PixelBox, ax: Float, ay: Float, bx: Float, by: Float, r: Float) {
        val x0 = max(crop.x, floor(min(ax, bx) - r).toInt())
        val x1 = min(crop.right - 1, ceil(max(ax, bx) + r).toInt())
        val y0 = max(crop.y, floor(min(ay, by) - r).toInt())
        val y1 = min(crop.bottom - 1, ceil(max(ay, by) + r).toInt())
        if (x0 > x1 || y0 > y1) return
        val dx = bx - ax
        val dy = by - ay
        val len2 = dx * dx + dy * dy
        val r2 = r * r
        for (y in y0..y1) {
            val py = y + 0.5f
            for (x in x0..x1) {
                val px = x + 0.5f
                val t = if (len2 == 0f) 0f else (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0f, 1f)
                val qx = ax + t * dx - px
                val qy = ay + t * dy - py
                if (qx * qx + qy * qy <= r2) mask[(y - crop.y) * crop.width + (x - crop.x)] = 0
            }
        }
    }

    /** Share of [crop] that is painted (0..1), for a quick "too big?" check. */
    fun paintedFraction(mask: ByteArray): Float =
        if (mask.isEmpty()) 0f else mask.count { it.toInt() == 0 }.toFloat() / mask.size

    /** Brush radius as a fraction of the image width for a brush of [px] screen pixels. */
    fun radiusFraction(px: Float, imageBoxWidth: Float): Float =
        if (imageBoxWidth <= 0f) 0f else px / imageBoxWidth
}
