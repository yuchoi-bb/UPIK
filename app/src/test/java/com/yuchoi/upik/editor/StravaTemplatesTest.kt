package com.yuchoi.upik.editor

import com.yuchoi.upik.core.crop.CropAspect
import com.yuchoi.upik.core.crop.CropRect
import com.yuchoi.upik.core.strava.StickerColor
import com.yuchoi.upik.core.strava.StravaStickerKind
import com.yuchoi.upik.core.strava.StravaStickerOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StravaTemplatesTest {

    @Test
    fun cropSpaceRoundTrip() {
        val crop = CropRect(0.1f, 0.2f, 0.7f, 0.9f)
        val t = StickerTransform(cx = 0.42f, cy = 0.61f, widthFrac = 0.33f, rotation = 15f, flipped = true)
        val back = StickerGeometry.fromCropSpace(StickerGeometry.toCropSpace(t, crop), crop)
        assertEquals(t.cx, back.cx, 1e-5f)
        assertEquals(t.cy, back.cy, 1e-5f)
        assertEquals(t.widthFrac, back.widthFrac, 1e-5f)
        assertEquals(15f, back.rotation, 0f)
        assertTrue(back.flipped)
    }

    @Test
    fun templateFromPlacedStoresCropRelativePositions() {
        val crop = CropRect(0.25f, 0f, 0.75f, 1f)
        val placed = listOf(
            StravaStickerKind.ROUTE to StickerTransform(cx = 0.5f, cy = 0.2f, widthFrac = 0.25f),
            StravaStickerKind.STATS to StickerTransform(cx = 0.5f, cy = 0.9f, widthFrac = 0.4f),
        )
        val t = StravaTemplates.fromPlaced("user:1", "러닝", placed, StickerColor.BLACK, crop, CropAspect.FEED_4_5)
        val route = t.placementOf(StravaStickerKind.ROUTE)!!
        assertEquals(0.5f, route.cx, 1e-6f)
        assertEquals(0.5f, route.widthFrac, 1e-6f)
        assertEquals(CropAspect.FEED_4_5, t.cropAspect)
        assertEquals("경로 · 기록 / 검정 / 4:5", t.summary)
        // "원본" is not stored as a crop format.
        assertNull(StravaTemplates.fromPlaced("user:2", "x", placed, StickerColor.WHITE, null, CropAspect.ORIGINAL).cropAspect)
    }

    @Test
    fun duplicateKindsKeepTheLatestPlacement() {
        val placed = listOf(
            StravaStickerKind.STATS to StickerTransform(cx = 0.5f, cy = 0.2f),
            StravaStickerKind.ROUTE to StickerTransform(cx = 0.8f, cy = 0.2f),
            StravaStickerKind.STATS to StickerTransform(cx = 0.5f, cy = 0.9f),
        )
        val t = StravaTemplates.fromPlaced("user:3", "x", placed, StickerColor.WHITE, null, null)
        assertEquals(listOf(StravaStickerKind.STATS, StravaStickerKind.ROUTE), t.kinds)
        assertEquals(0.9f, t.placementOf(StravaStickerKind.STATS)!!.cy, 0f)
    }

    @Test
    fun builtInsAreValid() {
        val ids = StravaTemplates.builtIns.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        for (t in StravaTemplates.builtIns) {
            assertTrue(t.builtIn)
            assertTrue(t.items.isNotEmpty())
            t.items.forEach { assertTrue(it.transform.cx in 0f..1f && it.transform.cy in 0f..1f) }
        }
    }

    @Test
    fun optionsTurnIntoKinds() {
        assertEquals(
            listOf(StravaStickerKind.ROUTE, StravaStickerKind.ELEVATION, StravaStickerKind.HEARTRATE, StravaStickerKind.STATS),
            StravaStickerOptions().kinds(),
        )
        assertEquals(
            listOf(StravaStickerKind.ROUTE, StravaStickerKind.COMBINED, StravaStickerKind.STATS),
            StravaStickerOptions(combineGraphs = true).kinds(),
        )
        // Combining needs both graphs.
        assertEquals(
            listOf(StravaStickerKind.ELEVATION),
            StravaStickerOptions(stats = false, route = false, heartrate = false, combineGraphs = true).kinds(),
        )
    }

    @Test
    fun resizeHandleMath() {
        // 100×100 box, sticker 50% wide with aspect 0.5 → 50×25, centred at (50, 50).
        val t = StickerTransform(cx = 0.5f, cy = 0.5f, widthFrac = 0.5f)
        val (hx, hy) = StickerGeometry.handlePosition(t, 0.5f, 0f, 0f, 100f, 100f)
        assertEquals(75f, hx, 1e-4f)
        assertEquals(62.5f, hy, 1e-4f)
        // Dragging the handle twice as far from the centre doubles the size.
        assertEquals(2f, StickerGeometry.handleZoom(50f, 50f, 75f, 62.5f, 100f, 75f), 1e-4f)
        // Rotated 90°: the corner moves to bottom-left.
        val (rx, ry) = StickerGeometry.handlePosition(t.copy(rotation = 90f), 0.5f, 0f, 0f, 100f, 100f)
        assertEquals(37.5f, rx, 1e-3f)
        assertEquals(75f, ry, 1e-3f)
    }
}
