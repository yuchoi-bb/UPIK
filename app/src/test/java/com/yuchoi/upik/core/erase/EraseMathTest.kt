package com.yuchoi.upik.core.erase

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EraseMathTest {

    @Test
    fun boundsCoverPointsPlusRadius() {
        val s = BrushStroke(listOf(0.5f to 0.5f, 0.6f to 0.5f), radius = 0.01f)
        val b = EraseMath.bounds(listOf(s), 1000, 800)!!
        assertEquals(PixelBox(490, 390, 120, 20), b)
        assertNull(EraseMath.bounds(emptyList(), 1000, 800))
    }

    @Test
    fun boundsAreClampedToTheImage() {
        val b = EraseMath.bounds(listOf(BrushStroke(listOf(0f to 0f), 0.05f)), 1000, 800)!!
        assertEquals(PixelBox(0, 0, 50, 50), b)
    }

    @Test
    fun cropHasContextAndStaysInside() {
        val crop = EraseMath.cropRect(PixelBox(490, 390, 120, 20), 4000, 3000)
        assertEquals(512, crop.width) // 120 + 2·128 = 376 → at least 512
        assertEquals(512, crop.height)
        assertTrue(crop.x <= 490 && crop.right >= 610 && crop.y <= 390 && crop.bottom >= 410)

        val big = EraseMath.cropRect(PixelBox(100, 100, 900, 300), 4000, 3000)
        assertEquals(900 + 256, big.width)
        assertEquals(0, big.x) // shifted right to stay inside

        val edge = EraseMath.cropRect(PixelBox(3950, 2950, 40, 40), 4000, 3000)
        assertEquals(4000, edge.right)
        assertEquals(3000, edge.bottom)

        val small = EraseMath.cropRect(PixelBox(10, 10, 20, 20), 300, 200)
        assertEquals(PixelBox(0, 0, 300, 200), small) // image smaller than the minimum crop
    }

    @Test
    fun rasterizePaintsTheBrushPath() {
        val w = 200
        val h = 100
        val crop = PixelBox(0, 0, w, h)
        // Horizontal stroke from (50, 50) to (150, 50), radius 10 px.
        val mask = EraseMath.rasterize(listOf(BrushStroke(listOf(0.25f to 0.5f, 0.75f to 0.5f), 0.05f)), w, h, crop)
        fun at(x: Int, y: Int) = mask[y * w + x].toInt() and 0xFF
        assertEquals(0, at(100, 50))
        assertEquals(0, at(45, 50)) // round cap
        assertEquals(0, at(100, 58))
        assertEquals(255, at(100, 62))
        assertEquals(255, at(30, 50))
        assertEquals(255, at(170, 50))
        val painted = EraseMath.paintedFraction(mask)
        // ≈ rectangle 100×20 + circle π·10² ≈ 2314 px of 20000.
        assertTrue("painted=$painted", painted in 0.10f..0.13f)
    }

    @Test
    fun rasterizeSinglePointAndCropOffset() {
        val crop = PixelBox(40, 40, 20, 20)
        val mask = EraseMath.rasterize(listOf(BrushStroke(listOf(0.5f to 0.5f), 0.03f)), 100, 100, crop)
        // Dot of radius 3 px at (50, 50) → crop-local (10, 10).
        assertEquals(0, mask[10 * 20 + 10].toInt())
        assertEquals(255, mask[0].toInt() and 0xFF)
        assertTrue(EraseMath.paintedFraction(mask) < 0.1f)
    }
}
