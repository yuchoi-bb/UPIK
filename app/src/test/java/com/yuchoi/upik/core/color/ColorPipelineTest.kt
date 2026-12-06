package com.yuchoi.upik.core.color

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorPipelineTest {

    private fun sample(lut: Lut3D, r: Float, g: Float, b: Float): FloatArray {
        val out = FloatArray(3)
        lut.sample(r, g, b, out)
        return out
    }

    @Test
    fun neutralSettingsBakeToNothing() {
        assertNull(ColorPipeline.bake(null, 1f, Adjustments()))
        // The vignette is spatial and must not force a LUT.
        assertNull(ColorPipeline.bake(null, 1f, Adjustments(vignette = 0.7f)))
    }

    @Test
    fun zeroIntensityIgnoresFilter() {
        assertNull(ColorPipeline.bake(FilterPresets.lut("mono"), 0f, Adjustments()))
    }

    @Test
    fun brightnessLiftsMidtonesButKeepsEndpoints() {
        val lut = ColorPipeline.bake(null, 1f, Adjustments(brightness = 0.5f))
        assertNotNull(lut)
        assertTrue(sample(lut!!, 0.5f, 0.5f, 0.5f)[0] > 0.58f)
        assertEquals(0f, sample(lut, 0f, 0f, 0f)[0], 1e-4f)
        assertEquals(1f, sample(lut, 1f, 1f, 1f)[0], 1e-4f)
    }

    @Test
    fun fullDesaturationIsGrey() {
        val lut = ColorPipeline.bake(null, 1f, Adjustments(saturation = -1f))!!
        val c = sample(lut, 0.8f, 0.2f, 0.1f)
        assertEquals(c[0], c[1], 1e-3f)
        assertEquals(c[1], c[2], 1e-3f)
    }

    @Test
    fun halfIntensityBlendsFilter() {
        val invert = Lut3D.build(17) { c ->
            c[0] = 1f - c[0]
            c[1] = 1f - c[1]
            c[2] = 1f - c[2]
        }
        val lut = ColorPipeline.bake(invert, 0.5f, Adjustments())!!
        val c = sample(lut, 0.2f, 0.2f, 0.2f)
        assertEquals(0.5f, c[0], 1e-3f)
    }

    @Test
    fun warmthShiftsRedAndBlue() {
        val lut = ColorPipeline.bake(null, 1f, Adjustments(warmth = 1f))!!
        val c = sample(lut, 0.5f, 0.5f, 0.5f)
        assertTrue(c[0] > 0.5f)
        assertTrue(c[2] < 0.5f)
    }
}
