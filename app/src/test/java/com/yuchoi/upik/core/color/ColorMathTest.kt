package com.yuchoi.upik.core.color

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ColorMathTest {

    private fun argb(a: Int, r: Int, g: Int, b: Int) = (a shl 24) or (r shl 16) or (g shl 8) or b
    private fun red(p: Int) = (p shr 16) and 0xFF
    private fun green(p: Int) = (p shr 8) and 0xFF
    private fun blue(p: Int) = p and 0xFF

    private fun gradient(w: Int, h: Int) = IntArray(w * h) { i ->
        argb(0xFF, (i * 13) and 0xFF, (i * 7) and 0xFF, (i * 29) and 0xFF)
    }

    @Test
    fun identityLutKeepsPixels() {
        val w = 64
        val h = 8
        val pixels = gradient(w, h)
        val original = pixels.copyOf()
        ColorMath.process(pixels, w, h, 0, h, Lut3D.identity(33), 0f)
        for (i in pixels.indices) {
            assertTrue(abs(red(pixels[i]) - red(original[i])) <= 1)
            assertTrue(abs(green(pixels[i]) - green(original[i])) <= 1)
            assertTrue(abs(blue(pixels[i]) - blue(original[i])) <= 1)
        }
    }

    @Test
    fun noLutAndNoVignetteIsNoOp() {
        val pixels = gradient(16, 4)
        val original = pixels.copyOf()
        ColorMath.process(pixels, 16, 4, 0, 4, null, 0f)
        assertArrayEquals(original, pixels)
    }

    @Test
    fun alphaIsPreserved() {
        val input = intArrayOf(argb(0x40, 200, 100, 50), argb(0x00, 0, 0, 0), argb(0xFF, 255, 255, 255))
        val lut = Lut3D.build(9) { c -> c[0] = 1f - c[0] }

        val withVignette = input.copyOf()
        ColorMath.process(withVignette, 3, 1, 0, 1, lut, 0.5f)
        assertEquals(0x40, withVignette[0] ushr 24)
        assertEquals(0x00, withVignette[1] ushr 24)
        assertEquals(0xFF, withVignette[2] ushr 24)

        val lutOnly = input.copyOf()
        ColorMath.process(lutOnly, 3, 1, 0, 1, lut, 0f)
        assertEquals(55, red(lutOnly[0]), 1.0)
        assertEquals(100, green(lutOnly[0]), 1.0)
    }

    private fun assertEquals(expected: Int, actual: Int, tolerance: Double) {
        assertTrue("expected $expected±$tolerance but was $actual", abs(expected - actual) <= tolerance)
    }

    @Test
    fun vignetteDarkensCornersButNotCentre() {
        val size = 101
        val grey = argb(0xFF, 128, 128, 128)
        val pixels = IntArray(size * size) { grey }
        ColorMath.process(pixels, size, size, 0, size, null, 1f)
        val centre = pixels[(size / 2) * size + size / 2]
        val corner = pixels[0]
        assertEquals(128, red(centre), 1.0)
        assertTrue("corner ${red(corner)} should be darker", red(corner) < 60)
    }

    @Test
    fun negativeVignetteBrightensCorners() {
        val size = 51
        val pixels = IntArray(size * size) { argb(0xFF, 100, 100, 100) }
        ColorMath.process(pixels, size, size, 0, size, null, -1f)
        assertTrue(red(pixels[0]) > 150)
    }

    @Test
    fun bandProcessingMatchesWholeImage() {
        val w = 40
        val h = 30
        val lut = Lut3D.build(17) { c -> c[1] = c[1] * 0.5f }
        val whole = gradient(w, h)
        ColorMath.process(whole, w, h, 0, h, lut, 0.6f)

        val banded = gradient(w, h)
        var y = 0
        while (y < h) {
            val rows = minOf(7, h - y)
            val band = banded.copyOfRange(y * w, (y + rows) * w)
            ColorMath.process(band, w, rows, y, h, lut, 0.6f)
            band.copyInto(banded, y * w)
            y += rows
        }
        assertArrayEquals(whole, banded)
    }
}
