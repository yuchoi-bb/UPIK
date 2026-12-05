package com.yuchoi.upik.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StickerGeometryTest {

    // A wide, flat sticker: 50% of a 100×100 box wide, aspect 0.2 → 50×10 px, centred.
    private val flat = StickerTransform(cx = 0.5f, cy = 0.5f, widthFrac = 0.5f)

    @Test
    fun hitsInsideAndMissesOutside() {
        assertTrue(StickerGeometry.contains(flat, 0.2f, 0f, 0f, 100f, 100f, 50f, 50f))
        assertTrue(StickerGeometry.contains(flat, 0.2f, 0f, 0f, 100f, 100f, 74f, 54f))
        assertFalse(StickerGeometry.contains(flat, 0.2f, 0f, 0f, 100f, 100f, 50f, 30f))
        assertFalse(StickerGeometry.contains(flat, 0.2f, 0f, 0f, 100f, 100f, 80f, 50f))
    }

    @Test
    fun rotationIsTakenIntoAccount() {
        val rotated = flat.copy(rotation = 90f)
        // After a quarter turn the sticker is tall and narrow.
        assertTrue(StickerGeometry.contains(rotated, 0.2f, 0f, 0f, 100f, 100f, 50f, 30f))
        assertFalse(StickerGeometry.contains(rotated, 0.2f, 0f, 0f, 100f, 100f, 70f, 50f))
    }

    @Test
    fun respectsBoxOffsetAndPadding() {
        assertTrue(StickerGeometry.contains(flat, 0.2f, 20f, 40f, 100f, 100f, 70f, 90f))
        assertFalse(StickerGeometry.contains(flat, 0.2f, 20f, 40f, 100f, 100f, 70f, 100f))
        assertTrue(StickerGeometry.contains(flat, 0.2f, 20f, 40f, 100f, 100f, 70f, 100f, padding = 6f))
    }

    @Test
    fun gestureMovesScalesAndRotates() {
        val t = StickerGeometry.applyGesture(flat, 0.1f, -0.2f, 2f, 30f)
        assertEquals(0.6f, t.cx, 1e-6f)
        assertEquals(0.3f, t.cy, 1e-6f)
        assertEquals(1f, t.widthFrac, 1e-6f)
        assertEquals(30f, t.rotation, 1e-6f)
    }

    @Test
    fun gestureClampsValues() {
        val t = StickerGeometry.applyGesture(flat, 5f, -5f, 100f, 0f)
        assertEquals(1.25f, t.cx, 1e-6f)
        assertEquals(-0.25f, t.cy, 1e-6f)
        assertEquals(StickerGeometry.MAX_WIDTH, t.widthFrac, 1e-6f)
        val small = StickerGeometry.applyGesture(flat, 0f, 0f, 0.0001f, 0f)
        assertEquals(StickerGeometry.MIN_WIDTH, small.widthFrac, 1e-6f)
    }

    @Test
    fun normalisesDegrees() {
        assertEquals(-170f, StickerGeometry.normalizeDegrees(190f), 1e-4f)
        assertEquals(180f, StickerGeometry.normalizeDegrees(-180f), 1e-4f)
        assertEquals(10f, StickerGeometry.normalizeDegrees(370f), 1e-4f)
        assertEquals(-90f, StickerGeometry.normalizeDegrees(-450f), 1e-4f)
    }
}
