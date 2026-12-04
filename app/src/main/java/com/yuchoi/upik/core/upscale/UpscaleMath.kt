package com.yuchoi.upik.core.upscale

import kotlin.math.max
import kotlin.math.min

/** One upscale option shown to the user. */
data class UpscaleChoice(val factor: Int, val outWidth: Int, val outHeight: Int)

/** A region of the source image processed in one model run. */
data class Tile(val x: Int, val y: Int, val width: Int, val height: Int)

/**
 * Tiling for the ×4 super-resolution model, which takes a fixed [input]×[input] RGB patch.
 * Each tile carries [pad] pixels of context on every side (replicated at image borders) that
 * are cut away afterwards, so tiles join without visible seams.
 */
object UpscaleMath {

    const val MODEL_SCALE = 4
    const val INPUT = 256
    const val PAD = 24
    const val TILE = INPUT - 2 * PAD

    /** ×2 / ×4 options whose result fits within [maxEdge] pixels. */
    fun choices(width: Int, height: Int, maxEdge: Int): List<UpscaleChoice> =
        listOf(2, 4)
            .filter { max(width, height) * it <= maxEdge }
            .map { UpscaleChoice(it, width * it, height * it) }

    fun tiles(width: Int, height: Int, tile: Int = TILE): List<Tile> {
        val out = ArrayList<Tile>()
        var y = 0
        while (y < height) {
            val th = min(tile, height - y)
            var x = 0
            while (x < width) {
                out += Tile(x, y, min(tile, width - x), th)
                x += tile
            }
            y += tile
        }
        return out
    }

    /**
     * Fills [dest] (planar R, G, B; each [size]×[size]; values 0..1) with the tile and its
     * [pad] context, starting at (tile.x − pad, tile.y − pad) and clamping to the image.
     */
    fun extract(pixels: IntArray, width: Int, height: Int, tile: Tile, pad: Int, size: Int, dest: FloatArray) {
        val plane = size * size
        val inv = 1f / 255f
        for (row in 0 until size) {
            val sy = (tile.y - pad + row).coerceIn(0, height - 1)
            val srcRow = sy * width
            val dstRow = row * size
            for (col in 0 until size) {
                val sx = (tile.x - pad + col).coerceIn(0, width - 1)
                val p = pixels[srcRow + sx]
                val i = dstRow + col
                dest[i] = ((p shr 16) and 0xFF) * inv
                dest[plane + i] = ((p shr 8) and 0xFF) * inv
                dest[2 * plane + i] = (p and 0xFF) * inv
            }
        }
    }

    /**
     * Copies the useful part of a model result (planar RGB, [size]×[modelScale] square) for
     * [tile] into [out] (ARGB, [outWidth] wide) at [factor]× scale. When [factor] is smaller
     * than [modelScale] the result is box-averaged (e.g. 2×2 for ×2), so tiles still match.
     */
    fun place(
        result: FloatArray,
        size: Int,
        modelScale: Int,
        tile: Tile,
        pad: Int,
        factor: Int,
        out: IntArray,
        outWidth: Int,
    ) {
        require(modelScale % factor == 0) { "factor must divide the model scale" }
        val side = size * modelScale
        val plane = side * side
        val step = modelScale / factor
        val norm = 255f / (step * step)
        val origin = pad * modelScale
        val tw = tile.width * factor
        val th = tile.height * factor
        for (oy in 0 until th) {
            val outRow = (tile.y * factor + oy) * outWidth + tile.x * factor
            val ry = origin + oy * step
            for (ox in 0 until tw) {
                val rx = origin + ox * step
                var r = 0f
                var g = 0f
                var b = 0f
                for (dy in 0 until step) {
                    val base = (ry + dy) * side + rx
                    for (dx in 0 until step) {
                        val i = base + dx
                        r += result[i]
                        g += result[plane + i]
                        b += result[2 * plane + i]
                    }
                }
                out[outRow + ox] = (0xFF shl 24) or (to8(r * norm) shl 16) or (to8(g * norm) shl 8) or to8(b * norm)
            }
        }
    }

    private fun to8(v: Float): Int {
        val i = (v + 0.5f).toInt()
        return if (i < 0) 0 else if (i > 255) 255 else i
    }
}
