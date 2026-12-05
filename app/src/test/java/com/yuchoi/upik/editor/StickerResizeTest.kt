package com.yuchoi.upik.editor

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class StickerResizeTest {

    private val eps = 1e-3f

    /** Screen position of [handle] on a box (centre, size, rotation). */
    private fun handleAt(cx: Float, cy: Float, w: Float, h: Float, rot: Float, handle: ResizeHandle): Pair<Float, Float> {
        val r = Math.toRadians(rot.toDouble())
        val lx = handle.hx * w / 2f
        val ly = handle.hy * h / 2f
        return (cx + lx * cos(r).toFloat() - ly * sin(r).toFloat()) to (cy + lx * sin(r).toFloat() + ly * cos(r).toFloat())
    }

    private fun opposite(h: ResizeHandle) = ResizeHandle.entries.first { it.hx == -h.hx && it.hy == -h.hy }

    @Test
    fun everyHandleKeepsTheOppositeSideInPlace() {
        for (rot in listOf(0f, 30f, -120f)) {
            for (free in listOf(false, true)) {
                for (handle in ResizeHandle.entries) {
                    val (cx, cy, w, h) = listOf(200f, 300f, 160f, 80f)
                    val anchorBefore = handleAt(cx, cy, w, h, rot, opposite(handle))
                    val (px, py) = handleAt(cx, cy, w, h, rot, handle)
                    val r = StickerGeometry.resizeFromHandle(
                        cx, cy, w, h, rot, handle, px + 37f, py - 21f, free, 10f, 10f,
                    )
                    val anchorAfter = handleAt(r.centerX, r.centerY, r.width, r.height, rot, opposite(handle))
                    assertEquals("$handle rot=$rot free=$free x", anchorBefore.first, anchorAfter.first, eps)
                    assertEquals("$handle rot=$rot free=$free y", anchorBefore.second, anchorAfter.second, eps)
                    if (!free) assertEquals("$handle keeps aspect", h / w, r.height / r.width, eps)
                }
            }
        }
    }

    @Test
    fun cornerDragUnrotated() {
        // Box 100×50 centred at (100, 100): top-left corner at (50, 75), bottom-right (150, 125).
        val r = StickerGeometry.resizeFromHandle(100f, 100f, 100f, 50f, 0f, ResizeHandle.BOTTOM_RIGHT, 250f, 175f, false, 1f, 1f)
        assertEquals(200f, r.width, eps)
        assertEquals(100f, r.height, eps)
        assertEquals(150f, r.centerX, eps) // top-left stays at (50, 75)
        assertEquals(125f, r.centerY, eps)
    }

    @Test
    fun topLeftDragGrowsTowardsTopLeft() {
        val r = StickerGeometry.resizeFromHandle(100f, 100f, 100f, 50f, 0f, ResizeHandle.TOP_LEFT, 0f, 50f, false, 1f, 1f)
        assertEquals(150f, r.width, eps) // diagonal projection of (-50, -25) → scale 1.5
        assertEquals(75f, r.height, eps)
        assertEquals(75f, r.centerX, eps) // bottom-right stays at (150, 125)
        assertEquals(87.5f, r.centerY, eps)
    }

    @Test
    fun freeEdgeChangesOnlyOneSide() {
        val r = StickerGeometry.resizeFromHandle(100f, 100f, 100f, 50f, 0f, ResizeHandle.TOP, 300f, 25f, true, 1f, 1f)
        assertEquals(100f, r.width, eps)
        assertEquals(100f, r.height, eps) // bottom edge at 125 → top now 25
        assertEquals(100f, r.centerX, eps)
        assertEquals(75f, r.centerY, eps)
    }

    @Test
    fun freeCornerStretchesIndependently() {
        val r = StickerGeometry.resizeFromHandle(100f, 100f, 100f, 50f, 0f, ResizeHandle.BOTTOM_RIGHT, 350f, 100f, true, 1f, 1f)
        assertEquals(300f, r.width, eps)
        assertEquals(25f, r.height, eps)
    }

    @Test
    fun respectsMinimumSize() {
        val free = StickerGeometry.resizeFromHandle(100f, 100f, 100f, 50f, 0f, ResizeHandle.BOTTOM_RIGHT, 0f, 0f, true, 40f, 30f)
        assertEquals(40f, free.width, eps)
        assertEquals(30f, free.height, eps)
        val uniform = StickerGeometry.resizeFromHandle(100f, 100f, 100f, 50f, 0f, ResizeHandle.RIGHT, 0f, 100f, false, 40f, 0f)
        assertEquals(40f, uniform.width, eps)
        assertEquals(20f, uniform.height, eps)
    }

    @Test
    fun handlePositionsOnRotatedBox() {
        val t = StickerTransform(cx = 0.5f, cy = 0.5f, widthFrac = 0.5f, rotation = 90f)
        // Box 100 px wide (200 px image box), aspect 0.5 → 100×50, rotated 90° clockwise.
        val (x, y) = StickerGeometry.handlePosition(t, 0.5f, 0f, 0f, 200f, 200f, ResizeHandle.RIGHT)
        assertEquals(100f, x, eps)
        assertEquals(150f, y, eps)
    }

    @Test
    fun reprojectKeepsTheSpotOnThePhoto() {
        // 400×300 photo, 50 px margins top and bottom → 400×400.
        val t = StickerTransform(cx = 0.25f, cy = 0.5f, widthFrac = 0.5f)
        val moved = StickerGeometry.reproject(t, 400, 300, 0, 0, 400, 400, 0, 50)
        assertEquals(0.25f, moved.cx, eps)
        assertEquals(200f / 400f, moved.cy, eps) // 150 + 50 = 200
        assertEquals(0.5f, moved.widthFrac, eps)
        val back = StickerGeometry.reproject(moved, 400, 400, 0, 50, 400, 300, 0, 0)
        assertEquals(t.cx, back.cx, eps)
        assertEquals(t.cy, back.cy, eps)
        assertEquals(t.widthFrac, back.widthFrac, eps)
    }
}
