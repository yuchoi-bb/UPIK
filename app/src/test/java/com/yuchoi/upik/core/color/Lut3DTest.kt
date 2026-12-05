package com.yuchoi.upik.core.color

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Lut3DTest {

    @Test
    fun identityLutReturnsInput() {
        val lut = Lut3D.identity(17)
        val out = FloatArray(3)
        val samples = listOf(
            floatArrayOf(0f, 0f, 0f),
            floatArrayOf(1f, 1f, 1f),
            floatArrayOf(0.2f, 0.5f, 0.9f),
            floatArrayOf(0.33f, 0.66f, 0.01f),
        )
        for (s in samples) {
            lut.sample(s[0], s[1], s[2], out)
            for (i in 0..2) assertEquals(s[i], out[i], 1e-5f)
        }
    }

    @Test
    fun sampleClampsOutOfRangeInput() {
        val lut = Lut3D.identity(5)
        val out = FloatArray(3)
        lut.sample(-1f, 2f, 0.5f, out)
        assertEquals(0f, out[0], 1e-6f)
        assertEquals(1f, out[1], 1e-6f)
        assertEquals(0.5f, out[2], 1e-6f)
    }

    @Test
    fun buildClampsResults() {
        val lut = Lut3D.build(5) { c ->
            c[0] = 1.5f
            c[1] = -0.2f
        }
        assertTrue(lut.data.all { it in 0f..1f })
        val out = FloatArray(3)
        lut.sample(0.3f, 0.3f, 0.7f, out)
        assertEquals(1f, out[0], 1e-6f)
        assertEquals(0f, out[1], 1e-6f)
        assertEquals(0.7f, out[2], 1e-5f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMismatchedData() {
        Lut3D(3, FloatArray(10))
    }
}
