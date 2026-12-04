package com.yuchoi.upik.core.resize

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** How the exported image should be reduced. Images are never enlarged. */
sealed interface ResizeSpec {
    data object Original : ResizeSpec
    data class Percent(val percent: Int) : ResizeSpec
    data class LongEdge(val pixels: Int) : ResizeSpec

    /** Fixed width (Instagram uses 1080px wide images). */
    data class Width(val pixels: Int) : ResizeSpec

    companion object {
        val INSTAGRAM: ResizeSpec = Width(1080)
    }
}

data class PixelSize(val width: Int, val height: Int)

object ResizeMath {

    /** Output size for [width]×[height] under [spec], keeping the aspect ratio. */
    fun target(width: Int, height: Int, spec: ResizeSpec): PixelSize {
        val scale = when (spec) {
            ResizeSpec.Original -> 1.0
            is ResizeSpec.Percent -> spec.percent.coerceIn(1, 100) / 100.0
            is ResizeSpec.LongEdge -> min(1.0, spec.pixels.toDouble() / max(width, height))
            is ResizeSpec.Width -> min(1.0, spec.pixels.toDouble() / width)
        }
        if (scale >= 1.0) return PixelSize(width, height)
        return PixelSize(
            max(1, (width * scale).roundToInt()),
            max(1, (height * scale).roundToInt()),
        )
    }

    /**
     * Power-of-two decoder sample size for an image whose long edge is [longEdge], aiming for
     * roughly [maxEdge] pixels. Allows a 10% undershoot so e.g. 8160px (50MP) decodes at
     * half size instead of full size; the caller then downsizes precisely.
     */
    fun decodeSampleSize(longEdge: Int, maxEdge: Int): Int {
        var sample = 1
        while (longEdge / (sample * 2) >= maxEdge * 0.9f) sample *= 2
        return sample
    }
}
