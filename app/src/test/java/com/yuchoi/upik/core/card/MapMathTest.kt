package com.yuchoi.upik.core.card

import com.yuchoi.upik.core.strava.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MapMathTest {

    @Test
    fun mercatorBasics() {
        assertEquals(128.0, MapMath.worldX(0.0, 0.0), 1e-9)
        assertEquals(128.0, MapMath.worldY(0.0, 0.0), 1e-9)
        assertEquals(512.0, MapMath.worldX(180.0, 1.0), 1e-9)
        assertTrue(MapMath.worldY(60.0, 0.0) < 128.0) // north is up
    }

    @Test
    fun routeFitsTheFrame() {
        // Chiang Dao → Chiang Mai, roughly.
        val pts = listOf(LatLng(19.40, 98.93), LatLng(19.10, 98.80), LatLng(18.80, 98.98))
        val view = MapMath.fit(pts, 100.0, 100.0, 880.0, 1000.0)
        assertNotNull(view)
        view!!
        val xs = pts.map { view.x(it) }
        val ys = pts.map { view.y(it) }
        assertTrue(xs.all { it >= 99f && it <= 981f })
        assertTrue(ys.all { it >= 99f && it <= 1101f })
        // One side touches the frame, the bounding box is centred.
        assertEquals(1000f, ys.max() - ys.min(), 1f)
        assertEquals(600f, (ys.max() + ys.min()) / 2f, 1f)
        assertEquals(540f, (xs.max() + xs.min()) / 2f, 1f)
    }

    @Test
    fun singlePointUsesMaxZoom() {
        val view = MapMath.fit(listOf(LatLng(37.5, 127.0)), 0.0, 0.0, 1080.0, 1350.0)!!
        assertEquals(MapMath.MAX_ZOOM, view.zoom, 1e-9)
        assertEquals(540f, view.x(LatLng(37.5, 127.0)), 1e-3f)
    }

    @Test
    fun tilesCoverThePage() {
        val pts = listOf(LatLng(19.40, 98.93), LatLng(18.80, 98.98))
        val view = MapMath.fit(pts, 100.0, 100.0, 880.0, 1000.0)!!
        val grid = MapMath.tileGrid(view, 1080, 1350)
        val tiles = MapMath.tiles(view, 1080, 1350)
        assertEquals(grid.size, tiles.size)
        // Union of tile rects contains the page corners.
        val rects = grid.map { (tx, ty) -> MapMath.tileRect(view, tx, ty) }
        fun covered(x: Double, y: Double) = rects.any { r -> x >= r[0] && x < r[0] + r[2] && y >= r[1] && y < r[1] + r[2] }
        assertTrue(covered(0.0, 0.0))
        assertTrue(covered(1079.0, 1349.0))
        assertTrue(tiles.all { it.z == view.tileZoom })
        assertTrue(tiles.size <= 40)
    }
}
