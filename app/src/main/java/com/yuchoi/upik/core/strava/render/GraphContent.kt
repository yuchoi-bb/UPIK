package com.yuchoi.upik.core.strava.render

import android.graphics.Bitmap

/**
 * A graph sticker that can be drawn again at any size. Its text keeps the same pixel size,
 * so enlarging or stretching the sticker makes only the graph bigger.
 *
 * @property render draws the graph at exactly width × height pixels.
 * @property minWidthPx/[minHeightPx] smallest size that still fits the text.
 * @property pxPerWidth bitmap pixels per unit of visible (crop) width, fixed when the sticker
 *   is placed; it keeps the text the same size on the photo however the sticker is resized.
 */
class GraphContent(
    val render: (width: Int, height: Int) -> Bitmap,
    val minWidthPx: Int,
    val minHeightPx: Int,
    val pxPerWidth: Float = 0f,
) {
    fun withDensity(pxPerWidth: Float) = GraphContent(render, minWidthPx, minHeightPx, pxPerWidth)
}
