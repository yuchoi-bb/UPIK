package com.yuchoi.upik.core.upscale

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UpscaleMathTest {

    private fun argb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    private fun image(w: Int, h: Int) = IntArray(w * h) { i ->
        val x = i % w
        val y = i / w
        argb((x * 7) and 0xFF, (y * 5) and 0xFF, ((x + y) * 3) and 0xFF)
    }

    /** Stand-in for the network: nearest-neighbour ×[scale] of the planar input. */
    private fun fakeModel(input: FloatArray, size: Int, scale: Int): FloatArray {
        val side = size * scale
        val out = FloatArray(3 * side * side)
        for (c in 0 until 3) for (y in 0 until side) for (x in 0 until side) {
            out[c * side * side + y * side + x] = input[c * size * size + (y / scale) * size + (x / scale)]
        }
        return out
    }

    private fun upscaleTiled(pixels: IntArray, w: Int, h: Int, factor: Int, size: Int, pad: Int): IntArray {
        val out = IntArray(w * factor * h * factor)
        val input = FloatArray(3 * size * size)
        for (tile in UpscaleMath.tiles(w, h, size - 2 * pad)) {
            UpscaleMath.extract(pixels, w, h, tile, pad, size, input)
            val result = fakeModel(input, size, UpscaleMath.MODEL_SCALE)
            UpscaleMath.place(result, size, UpscaleMath.MODEL_SCALE, tile, pad, factor, out, w * factor)
        }
        return out
    }

    private fun nearest(pixels: IntArray, w: Int, h: Int, factor: Int) =
        IntArray(w * factor * h * factor) { i ->
            val x = (i % (w * factor)) / factor
            val y = (i / (w * factor)) / factor
            pixels[y * w + x]
        }

    @Test
    fun tilesCoverTheImageExactlyOnce() {
        val tiles = UpscaleMath.tiles(500, 300, 208)
        assertEquals(3 * 2, tiles.size)
        assertEquals(500 * 300, tiles.sumOf { it.width * it.height })
        assertEquals(Tile(416, 208, 84, 92), tiles.last())
    }

    @Test
    fun tiledX4MatchesWholeImage() {
        val w = 37
        val h = 23
        val px = image(w, h)
        assertArrayEquals(nearest(px, w, h, 4), upscaleTiled(px, w, h, 4, size = 16, pad = 3))
    }

    @Test
    fun tiledX2BoxAveragesWithoutSeams() {
        val w = 29
        val h = 31
        val px = image(w, h)
        assertArrayEquals(nearest(px, w, h, 2), upscaleTiled(px, w, h, 2, size = 12, pad = 2))
    }

    @Test
    fun extractReplicatesBorders() {
        val px = image(4, 3)
        val dest = FloatArray(3 * 6 * 6)
        UpscaleMath.extract(px, 4, 3, Tile(0, 0, 4, 3), pad = 1, size = 6, dest = dest)
        // Top-left context pixel repeats pixel (0,0); red channel of (0,0) is 0.
        assertEquals(0f, dest[0], 0f)
        // (row 1, col 2) is source pixel (1,0): red = 7/255.
        assertEquals(7f / 255f, dest[1 * 6 + 2], 1e-6f)
    }

    @Test
    fun choicesRespectTheSizeLimit() {
        assertEquals(listOf(2, 4), UpscaleMath.choices(1000, 750, 4096).map { it.factor })
        assertEquals(listOf(2), UpscaleMath.choices(1600, 1200, 4096).map { it.factor })
        assertTrue(UpscaleMath.choices(4000, 3000, 4096).isEmpty())
        assertEquals(UpscaleChoice(4, 2000, 1500), UpscaleMath.choices(500, 375, 4096).last())
    }
}
