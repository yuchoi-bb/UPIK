package com.yuchoi.upik.core.strava

import kotlin.math.roundToInt

/**
 * Bitmap size for a graph sticker. The bitmap density (pixels per visible width) never
 * changes, so text drawn at a fixed pixel size stays the same size on the photo while the
 * sticker grows, shrinks or is stretched.
 */
object GraphLayout {

    const val MAX_PX = 4096

    /**
     * @param pxPerWidth bitmap pixels per unit of visible width.
     * @param visibleWidth sticker width as a fraction of the visible (crop) width.
     * @param aspect sticker height / width.
     */
    fun canvasSize(pxPerWidth: Float, visibleWidth: Float, aspect: Float, minW: Int, minH: Int): Pair<Int, Int> {
        val w = pxPerWidth * visibleWidth
        val width = w.roundToInt().coerceIn(minW, MAX_PX)
        val height = (w * aspect).roundToInt().coerceIn(minH, MAX_PX)
        return width to height
    }

    /** Smallest sticker width, as a fraction of the visible width, that fits [minPx] pixels. */
    fun minVisibleFraction(minPx: Int, pxPerWidth: Float): Float =
        if (pxPerWidth <= 0f) 0f else minPx / pxPerWidth
}
