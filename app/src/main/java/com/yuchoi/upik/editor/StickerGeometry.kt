package com.yuchoi.upik.editor

import com.yuchoi.upik.core.crop.CropRect
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * Placement of a sticker on the photo, independent of screen or export resolution.
 *
 * @property cx centre x as a fraction of the image width.
 * @property cy centre y as a fraction of the image height.
 * @property widthFrac sticker width as a fraction of the image width (height follows the aspect).
 * @property rotation clockwise rotation in degrees, normalised to (-180, 180].
 * @property aspect height / width of the sticker box when it can be stretched (graph
 *   stickers); null = the sticker image's own aspect.
 */
data class StickerTransform(
    val cx: Float = 0.5f,
    val cy: Float = 0.5f,
    val widthFrac: Float = 0.35f,
    val rotation: Float = 0f,
    val flipped: Boolean = false,
    val aspect: Float? = null,
)

/**
 * The eight resize handles around a sticker: [hx]/[hy] are -1 (left/top), 0 (middle) or
 * 1 (right/bottom) in the sticker's own (unrotated) frame.
 */
enum class ResizeHandle(val hx: Int, val hy: Int) {
    TOP_LEFT(-1, -1),
    TOP(0, -1),
    TOP_RIGHT(1, -1),
    RIGHT(1, 0),
    BOTTOM_RIGHT(1, 1),
    BOTTOM(0, 1),
    BOTTOM_LEFT(-1, 1),
    LEFT(-1, 0),
    ;

    val isCorner: Boolean get() = hx != 0 && hy != 0
}

/** Sticker box in screen pixels after a handle drag. */
data class ResizedBox(val centerX: Float, val centerY: Float, val width: Float, val height: Float)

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

    /**
     * Same spot on the photo after the canvas around it changed: the photo sat at
     * ([fromLeft], [fromTop]) in a [fromW]×[fromH] image and now sits at ([toLeft], [toTop])
     * in a [toW]×[toH] one (pixels). Used when margins are added or removed.
     */
    fun reproject(
        t: StickerTransform,
        fromW: Int,
        fromH: Int,
        fromLeft: Int,
        fromTop: Int,
        toW: Int,
        toH: Int,
        toLeft: Int,
        toTop: Int,
    ): StickerTransform = t.copy(
        cx = (t.cx * fromW - fromLeft + toLeft) / toW,
        cy = (t.cy * fromH - fromTop + toTop) / toH,
        widthFrac = t.widthFrac * fromW / toW,
    )

    /** Inverse of [fromCropSpace]: whole-image placement → relative to the visible crop. */
    fun toCropSpace(t: StickerTransform, crop: CropRect?): StickerTransform {
        if (crop == null || crop.width <= 0f || crop.height <= 0f) return t
        return t.copy(
            cx = (t.cx - crop.left) / crop.width,
            cy = (t.cy - crop.top) / crop.height,
            widthFrac = t.widthFrac / crop.width,
        )
    }

    /** Screen position (x, y) of [handle] on the sticker box (rotation included). */
    fun handlePosition(
        t: StickerTransform,
        aspect: Float,
        boxLeft: Float,
        boxTop: Float,
        boxWidth: Float,
        boxHeight: Float,
        handle: ResizeHandle = ResizeHandle.BOTTOM_RIGHT,
    ): Pair<Float, Float> {
        val w = t.widthFrac * boxWidth
        val h = w * aspect
        val rad = Math.toRadians(t.rotation.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        val lx = handle.hx * w / 2f
        val ly = handle.hy * h / 2f
        return (boxLeft + t.cx * boxWidth + lx * c - ly * s) to (boxTop + t.cy * boxHeight + lx * s + ly * c)
    }

    /**
     * New sticker box (screen pixels) when [handle] is dragged to ([px], [py]). The handle on
     * the opposite side (the opposite corner, or the middle of the opposite edge) stays put.
     *
     * - [free] = false: the sticker keeps its aspect; corners scale along the diagonal,
     *   edge handles by the distance along their axis.
     * - [free] = true (graphs): corners change width and height independently, edge
     *   handles change only their own side.
     *
     * @param centerX/[centerY]/[width]/[height] the box when the drag started (screen px).
     * @param minWidth/[minHeight] smallest allowed size (screen px).
     */
    fun resizeFromHandle(
        centerX: Float,
        centerY: Float,
        width: Float,
        height: Float,
        rotationDeg: Float,
        handle: ResizeHandle,
        px: Float,
        py: Float,
        free: Boolean,
        minWidth: Float,
        minHeight: Float,
    ): ResizedBox {
        val rad = Math.toRadians(rotationDeg.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        val hx = handle.hx.toFloat()
        val hy = handle.hy.toFloat()
        // Fixed point: the opposite handle, in screen space.
        val ax = -hx * width / 2f
        val ay = -hy * height / 2f
        val anchorX = centerX + ax * c - ay * s
        val anchorY = centerY + ax * s + ay * c
        // Pointer relative to the anchor, in the sticker's local frame.
        val dx = px - anchorX
        val dy = py - anchorY
        val vx = dx * c + dy * s
        val vy = -dx * s + dy * c

        var w: Float
        var h: Float
        if (free) {
            w = if (handle.hx != 0) max(minWidth, hx * vx) else width
            h = if (handle.hy != 0) max(minHeight, hy * vy) else height
        } else {
            val scale = when {
                handle.isCorner -> {
                    // Project the pointer onto the anchor → handle diagonal.
                    val ex = hx * width
                    val ey = hy * height
                    (vx * ex + vy * ey) / (ex * ex + ey * ey)
                }
                handle.hx != 0 -> hx * vx / width
                else -> hy * vy / height
            }
            val minScale = max(minWidth / width, minHeight / height)
            val k = max(scale, minScale)
            w = width * k
            h = height * k
        }
        // The new centre lies half the new size away from the anchor, towards the handle.
        val lx = hx * w / 2f
        val ly = hy * h / 2f
        return ResizedBox(anchorX + lx * c - ly * s, anchorY + lx * s + ly * c, w, h)
    }

    /**
     * Zoom factor for dragging the resize handle from ([fromX], [fromY]) to ([toX], [toY]):
     * the ratio of the pointer's distances from the sticker centre ([centerX], [centerY]).
     */
    fun handleZoom(centerX: Float, centerY: Float, fromX: Float, fromY: Float, toX: Float, toY: Float): Float {
        val before = hypot(fromX - centerX, fromY - centerY)
        val after = hypot(toX - centerX, toY - centerY)
        return if (before < 1f) 1f else after / before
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
