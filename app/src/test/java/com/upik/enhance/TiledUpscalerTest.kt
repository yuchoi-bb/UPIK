package com.upik.enhance

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class TiledUpscalerTest {

    /** 최근접 이웃 확대를 하는 가짜 x4 모델 */
    private fun nearestModel(tile: Int, scale: Int) = { input: FloatArray, output: FloatArray ->
        val o = tile * scale
        for (y in 0 until o) for (x in 0 until o) {
            val si = ((y / scale) * tile + x / scale) * 3
            val di = (y * o + x) * 3
            output[di] = input[si]; output[di + 1] = input[si + 1]; output[di + 2] = input[si + 2]
        }
    }

    private fun randomImage(w: Int, h: Int, seed: Int): IntArray {
        val r = java.util.Random(seed.toLong())
        return IntArray(w * h) { (0xFF shl 24) or (r.nextInt(0x1000000)) }
    }

    /** 기대값: 각 픽셀을 targetScale×targetScale로 복제 */
    private fun nearestReference(px: IntArray, w: Int, h: Int, s: Int): IntArray {
        val out = IntArray(w * s * h * s)
        for (y in 0 until h * s) for (x in 0 until w * s) out[y * w * s + x] = px[(y / s) * w + x / s]
        return out
    }

    private fun check(w: Int, h: Int, tile: Int, overlap: Int, modelScale: Int, target: Int) {
        val px = randomImage(w, h, w * 31 + h)
        val up = TiledUpscaler(tile, modelScale, target, overlap, nearestModel(tile, modelScale))
        var lastDone = 0
        var lastTotal = 0
        val out = up.upscale(px, w, h) { d, t -> lastDone = d; lastTotal = t }
        assertEquals(w * target * h * target, out.size)
        assertEquals(lastTotal, lastDone)
        assertArrayEquals(nearestReference(px, w, h, target), out)
    }

    @Test fun x4ModelToX2_multipleTilesWithRemainder() = check(250, 170, 32, 6, 4, 2)
    @Test fun x4ModelToX4() = check(77, 41, 32, 6, 4, 4)
    @Test fun x4ModelToX1() = check(40, 40, 16, 4, 4, 1)
    @Test fun imageSmallerThanTile() = check(5, 3, 32, 8, 4, 2)
    @Test fun noOverlap() = check(64, 48, 16, 0, 4, 2)

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonDivisorTarget() {
        TiledUpscaler(32, 4, 3, 4) { _, _ -> }
    }
}
