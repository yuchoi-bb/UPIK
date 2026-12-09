package com.yuchoi.upik.core.color

import kotlin.math.pow

/** A selectable filter: a built-in preset or a user-imported `.cube` LUT. */
data class FilterItem(
    val id: String,
    val name: String,
    val isCustom: Boolean = false,
)

/**
 * Built-in colour filters. Each preset is a colour function baked into a 33³ LUT on first
 * use, so no binary LUT assets need to ship with the app.
 */
object FilterPresets {

    const val ORIGINAL_ID = "original"
    private const val SIZE = 33

    private class Preset(val item: FilterItem, val fn: ((FloatArray) -> Unit)?)

    private val presets: List<Preset> = listOf(
        Preset(FilterItem(ORIGINAL_ID, "원본"), null),
        Preset(FilterItem("film", "필름")) { c ->
            sCurve(c, 0.35f)
            splitTone(c, -0.01f, 0.025f, 0.03f, 0.04f, 0.02f, -0.02f)
            saturate(c, 0.85f)
            fade(c, 0.05f, 0.08f)
        },
        Preset(FilterItem("soft", "뽀얀")) { c ->
            gamma(c, 0.82f)
            contrast(c, 0.9f)
            add(c, 0.025f, 0f, 0.015f)
            saturate(c, 0.92f)
            fade(c, 0.03f, 0.03f)
        },
        Preset(FilterItem("fresh", "청량")) { c ->
            gamma(c, 0.9f)
            mul(c, 0.96f, 1.01f, 1.06f)
            saturate(c, 1.1f)
            splitTone(c, 0f, 0.01f, 0.03f, -0.01f, 0.02f, 0.03f)
        },
        Preset(FilterItem("cream", "크림")) { c ->
            mul(c, 1.04f, 1f, 0.93f)
            fade(c, 0.07f, 0.12f)
            saturate(c, 0.85f)
            gamma(c, 0.95f)
        },
        Preset(FilterItem("vintage", "빈티지")) { c ->
            sepia(c, 0.35f)
            fade(c, 0.08f, 0.15f)
            contrast(c, 0.92f)
            mul(c, 1.04f, 1f, 0.92f)
        },
        Preset(FilterItem("cinema", "시네마")) { c ->
            splitTone(c, -0.05f, 0.02f, 0.07f, 0.07f, 0.02f, -0.05f)
            contrast(c, 1.12f)
            saturate(c, 0.9f)
        },
        Preset(FilterItem("moody", "무디")) { c ->
            gamma(c, 1.12f)
            saturate(c, 0.75f)
            splitTone(c, -0.02f, 0.03f, 0.02f, 0.02f, 0.01f, -0.01f)
            fade(c, 0.04f, 0.06f)
        },
        Preset(FilterItem("warm", "웜")) { c ->
            mul(c, 1.07f, 1.01f, 0.9f)
            add(c, 0.01f, 0f, 0f)
        },
        Preset(FilterItem("cool", "쿨")) { c ->
            mul(c, 0.94f, 1f, 1.06f)
            add(c, 0f, 0.005f, 0.015f)
            saturate(c, 0.95f)
        },
        Preset(FilterItem("vivid", "비비드")) { c ->
            saturate(c, 1.35f)
            contrast(c, 1.1f)
        },
        Preset(FilterItem("mono", "흑백")) { c ->
            mono(c)
            contrast(c, 1.15f)
        },
        Preset(FilterItem("monofilm", "흑백필름")) { c ->
            mono(c)
            sCurve(c, 0.3f)
            fade(c, 0.06f, 0.1f)
        },
    )

    val items: List<FilterItem> = presets.map { it.item }

    private val cache = HashMap<String, Lut3D>()

    fun isPreset(id: String): Boolean = presets.any { it.item.id == id }

    /** LUT for a preset id, or null for "original" and unknown ids. */
    fun lut(id: String): Lut3D? {
        val fn = presets.firstOrNull { it.item.id == id }?.fn ?: return null
        synchronized(cache) {
            return cache.getOrPut(id) { Lut3D.build(SIZE, fn) }
        }
    }

    // ---- colour helpers (operate in place on an RGB triple in 0..1) ----

    private fun sCurve(c: FloatArray, amount: Float) {
        for (i in 0..2) {
            val v = c[i].coerceIn(0f, 1f)
            c[i] = v + (v * v * (3f - 2f * v) - v) * amount
        }
    }

    private fun saturate(c: FloatArray, s: Float) {
        val l = luma(c[0], c[1], c[2])
        for (i in 0..2) c[i] = l + (c[i] - l) * s
    }

    private fun contrast(c: FloatArray, k: Float) {
        for (i in 0..2) c[i] = (c[i] - 0.5f) * k + 0.5f
    }

    private fun gamma(c: FloatArray, g: Float) {
        for (i in 0..2) c[i] = c[i].coerceIn(0f, 1f).pow(g)
    }

    /** Lifts blacks by [lift] and compresses the range by [compress]. */
    private fun fade(c: FloatArray, lift: Float, compress: Float) {
        for (i in 0..2) c[i] = c[i] * (1f - compress) + lift
    }

    private fun mul(c: FloatArray, r: Float, g: Float, b: Float) {
        c[0] *= r
        c[1] *= g
        c[2] *= b
    }

    private fun add(c: FloatArray, r: Float, g: Float, b: Float) {
        c[0] += r
        c[1] += g
        c[2] += b
    }

    private fun mono(c: FloatArray) {
        val l = luma(c[0], c[1], c[2])
        c[0] = l
        c[1] = l
        c[2] = l
    }

    private fun sepia(c: FloatArray, amount: Float) {
        val r = c[0]
        val g = c[1]
        val b = c[2]
        val sr = 0.393f * r + 0.769f * g + 0.189f * b
        val sg = 0.349f * r + 0.686f * g + 0.168f * b
        val sb = 0.272f * r + 0.534f * g + 0.131f * b
        c[0] = r + (sr - r) * amount
        c[1] = g + (sg - g) * amount
        c[2] = b + (sb - b) * amount
    }

    /** Adds a colour cast to shadows (sr, sg, sb) and highlights (hr, hg, hb). */
    private fun splitTone(c: FloatArray, sr: Float, sg: Float, sb: Float, hr: Float, hg: Float, hb: Float) {
        val l = luma(c[0], c[1], c[2]).coerceIn(0f, 1f)
        val ws = (1f - l) * (1f - l)
        val wh = l * l
        c[0] += sr * ws + hr * wh
        c[1] += sg * ws + hg * wh
        c[2] += sb * ws + hb * wh
    }
}
