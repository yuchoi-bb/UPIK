package com.yuchoi.upik.core.color

/**
 * Manual tone/colour adjustments. All values are 0 when neutral.
 * Ranges: -1..1, except [fade] which is 0..1.
 */
data class Adjustments(
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val warmth: Float = 0f,
    val tint: Float = 0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val fade: Float = 0f,
    /** Spatial effect, applied per pixel position rather than through the LUT. */
    val vignette: Float = 0f,
) {
    /** True when no per-pixel colour change is requested (the vignette is handled separately). */
    val isColorIdentity: Boolean
        get() = brightness == 0f && contrast == 0f && saturation == 0f && warmth == 0f &&
            tint == 0f && highlights == 0f && shadows == 0f && fade == 0f

    val isIdentity: Boolean
        get() = isColorIdentity && vignette == 0f
}
