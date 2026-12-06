package com.yuchoi.upik.core.crop

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Crop presets, mostly Instagram formats. [ratio] is width / height; null = no crop. */
enum class CropAspect(val label: String, val description: String, val ratio: Float?) {
    ORIGINAL("원본", "자르지 않음", null),
    SQUARE("1:1", "정사각", 1f),
    FEED_4_5("4:5", "피드", 4f / 5f),
    FEED_3_4("3:4", "피드", 3f / 4f),
    STORY_9_16("9:16", "스토리", 9f / 16f),
    LANDSCAPE("1.91:1", "가로", 1.91f),
}

/** Crop area as fractions of the image width/height (0..1). */
data class CropRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}

data class PixelRect(val x: Int, val y: Int, val width: Int, val height: Int)

object CropMath {

    /** Smallest frame, as a fraction of the largest possible frame. */
    const val MIN_FRACTION = 0.15f

    /** Largest centred frame with [ratio] inside a [w]×[h] image. */
    fun initial(w: Int, h: Int, ratio: Float): CropRect {
        val imageRatio = w.toFloat() / h
        return if (ratio < imageRatio) {
            val nw = ratio / imageRatio
            CropRect((1f - nw) / 2f, 0f, (1f + nw) / 2f, 1f)
        } else {
            val nh = imageRatio / ratio
            CropRect(0f, (1f - nh) / 2f, 1f, (1f + nh) / 2f)
        }
    }

    /** Moves the frame by [dx]/[dy] (fractions of the image), keeping it inside the image. */
    fun move(r: CropRect, dx: Float, dy: Float): CropRect {
        val left = clamp(r.left + dx, 0f, 1f - r.width)
        val top = clamp(r.top + dy, 0f, 1f - r.height)
        return CropRect(left, top, left + r.width, top + r.height)
    }

    /** Scales the frame around its centre, keeping [ratio] and staying inside the image. */
    fun scale(r: CropRect, factor: Float, w: Int, h: Int, ratio: Float): CropRect {
        val maxWidth = initial(w, h, ratio).width
        val newWidth = clamp(r.width * factor, maxWidth * MIN_FRACTION, maxWidth)
        val newHeight = min(1f, newWidth * w / (h * ratio))
        val left = clamp(r.centerX - newWidth / 2f, 0f, 1f - newWidth)
        val top = clamp(r.centerY - newHeight / 2f, 0f, 1f - newHeight)
        return CropRect(left, top, left + newWidth, top + newHeight)
    }

    /** Pixel area of [r] on a [w]×[h] image; with a [ratio] the result keeps it exactly. */
    fun toPixels(r: CropRect, w: Int, h: Int, ratio: Float?): PixelRect {
        var cw = (r.width * w).roundToInt().coerceIn(1, w)
        var ch = (r.height * h).roundToInt().coerceIn(1, h)
        if (ratio != null) {
            val fromWidth = (cw / ratio).roundToInt()
            if (fromWidth <= h) {
                ch = max(1, fromWidth)
            } else {
                ch = h
                cw = (h * ratio).roundToInt().coerceIn(1, w)
            }
        }
        val x = (r.left * w).roundToInt().coerceIn(0, w - cw)
        val y = (r.top * h).roundToInt().coerceIn(0, h - ch)
        return PixelRect(x, y, cw, ch)
    }

    private fun clamp(v: Float, lo: Float, hi: Float): Float = if (hi < lo) lo else v.coerceIn(lo, hi)
}
