package com.yuchoi.upik.core.color

import kotlin.math.pow

/**
 * Folds "filter LUT × intensity" and all colour [Adjustments] into a single baked LUT,
 * so rendering needs only one lookup per pixel no matter how many controls are active.
 */
object ColorPipeline {

    const val BAKE_SIZE = 33

    /** Returns null when the combination is a no-op (vignette is not part of the LUT). */
    fun bake(filter: Lut3D?, intensity: Float, adjust: Adjustments): Lut3D? {
        val f = filter?.takeIf { intensity > 0f }
        if (f == null && adjust.isColorIdentity) return null
        val t = intensity.coerceIn(0f, 1f)
        val tmp = FloatArray(3)
        return Lut3D.build(BAKE_SIZE) { c ->
            if (f != null) {
                f.sample(c[0], c[1], c[2], tmp)
                c[0] += (tmp[0] - c[0]) * t
                c[1] += (tmp[1] - c[1]) * t
                c[2] += (tmp[2] - c[2]) * t
            }
            applyAdjustments(c, adjust)
        }
    }

    /** Applies [a] to the RGB triple [c] (0..1) in place. */
    fun applyAdjustments(c: FloatArray, a: Adjustments) {
        var r = c[0]
        var g = c[1]
        var b = c[2]

        if (a.brightness != 0f) {
            // Gamma curve: lifts/lowers midtones without clipping black or white.
            val gamma = 2f.pow(-a.brightness * 0.9f)
            r = r.coerceIn(0f, 1f).pow(gamma)
            g = g.coerceIn(0f, 1f).pow(gamma)
            b = b.coerceIn(0f, 1f).pow(gamma)
        }
        if (a.contrast != 0f) {
            val k = if (a.contrast > 0f) 1f + a.contrast * 0.8f else 1f + a.contrast * 0.6f
            r = (r - 0.5f) * k + 0.5f
            g = (g - 0.5f) * k + 0.5f
            b = (b - 0.5f) * k + 0.5f
        }
        if (a.highlights != 0f || a.shadows != 0f) {
            val l = luma(r, g, b).coerceIn(0f, 1f)
            val shadowWeight = 1f - smoothstep(0f, 0.55f, l)
            val highlightWeight = smoothstep(0.45f, 1f, l)
            val d = a.shadows * 0.3f * shadowWeight + a.highlights * 0.3f * highlightWeight
            r += d
            g += d
            b += d
        }
        if (a.warmth != 0f) {
            r *= 1f + a.warmth * 0.12f
            b *= 1f - a.warmth * 0.12f
        }
        if (a.tint != 0f) {
            // Positive = magenta, negative = green.
            g *= 1f - a.tint * 0.10f
            r *= 1f + a.tint * 0.03f
            b *= 1f + a.tint * 0.03f
        }
        if (a.saturation != 0f) {
            val l = luma(r, g, b)
            val s = 1f + a.saturation
            r = l + (r - l) * s
            g = l + (g - l) * s
            b = l + (b - l) * s
        }
        if (a.fade > 0f) {
            val lift = 0.12f * a.fade
            val keep = 1f - 0.22f * a.fade
            r = r * keep + lift
            g = g * keep + lift
            b = b * keep + lift
        }

        c[0] = r.coerceIn(0f, 1f)
        c[1] = g.coerceIn(0f, 1f)
        c[2] = b.coerceIn(0f, 1f)
    }
}
