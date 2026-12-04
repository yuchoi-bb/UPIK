package com.yuchoi.upik.editor

import com.yuchoi.upik.core.crop.CropRect
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Placement of a sticker on the photo, independent of screen or export resolution.
 *
 * @property cx centre x as a fraction of the image width.
 * @property cy centre y as a fraction of the image height.
 * @property widthFrac sticker width as a fraction of the image width (height follows the aspect).
 * @property rotation clockwise rotation in degrees, normalised to (-180, 180].
 */
data class StickerTransform(
    val cx: Float = 0.5f,
    val cy: Float = 0.5f,
    val widthFrac: Float = 0.35f,
    val rotation: Float = 0f,
    val flipped: Boolean = false,
)

object StickerGeometry {

    const val MIN_WIDTH = 0.03f
    const val MAX_WIDTH = 3f

    /** Applies a gesture: [dx]/[dy] are fractions of the image size, [zoom] a factor. */
    fun applyGesture(
        t: StickerTransform,
        dx: Float,
        dy: Float,
        zoom: Float,
        rotationDeg: Float,
    ): StickerTransform = t.copy(
        cx = (t.cx + dx).coerceIn(-0.25f, 1.25f),
        cy = (t.cy + dy).coerceIn(-0.25f, 1.25f),
        widthFrac = (t.widthFrac * zoom).coerceIn(MIN_WIDTH, MAX_WIDTH),
        rotation = normalizeDegrees(t.rotation + rotationDeg),
    )

    /**
     * Converts a placement expressed relative to the visible crop area into full-image
     * coordinates (stickers are always stored relative to the whole image).
     */
    fun fromCropSpace(t: StickerTransform, crop: CropRect?): StickerTransform {
        if (crop == null) return t
        return t.copy(
            cx = crop.left + t.cx * crop.width,
            cy = crop.top + t.cy * crop.height,
            widthFrac = t.widthFrac * crop.width,
        )
    }

    fun normalizeDegrees(degrees: Float): Float {
        var r = degrees % 360f
        if (r > 180f) r -= 360f
        if (r <= -180f) r += 360f
        return r
    }

    /**
     * True when the point ([px], [py]) lies on the sticker. The image occupies the box
     * ([boxLeft], [boxTop], [boxWidth], [boxHeight]) in the same pixel space as the point.
     */
    fun contains(
        t: StickerTransform,
        aspect: Float,
        boxLeft: Float,
        boxTop: Float,
        boxWidth: Float,
        boxHeight: Float,
        px: Float,
        py: Float,
        padding: Float = 0f,
    ): Boolean {
        val w = t.widthFrac * boxWidth
        val h = w * aspect
        val dx = px - (boxLeft + t.cx * boxWidth)
        val dy = py - (boxTop + t.cy * boxHeight)
        // Rotate the point into the sticker's local (unrotated) frame.
        val rad = Math.toRadians(-t.rotation.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        val lx = dx * c - dy * s
        val ly = dx * s + dy * c
        return abs(lx) <= w / 2f + padding && abs(ly) <= h / 2f + padding
    }
}
