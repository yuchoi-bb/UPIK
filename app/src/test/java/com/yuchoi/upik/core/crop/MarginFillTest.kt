package com.yuchoi.upik.core.crop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class MarginFillTest {

    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    private fun r(p: Int) = (p shr 16) and 0xFF
    private fun g(p: Int) = (p shr 8) and 0xFF
    private fun b(p: Int) = p and 0xFF

    @Test
    fun paddingForFormats() {
        assertEquals(MarginFill.Padding(500, 500, 0, 0), MarginFill.padding(4000, 3000, 1f))
        assertEquals(MarginFill.Padding(0, 0, 500, 500), MarginFill.padding(3000, 4000, 1f))
        assertEquals(MarginFill.Padding(1000, 1000, 0, 0), MarginFill.padding(4000, 3000, 4f / 5f))
        assertEquals(MarginFill.Padding(1, 2, 0, 0), MarginFill.padding(103, 100, 1f))
        assertTrue(MarginFill.padding(1080, 1080, 1f).isZero)
        assertTrue(MarginFill.padding(1081, 1080, 1f).isZero) // within tolerance
    }

    @Test
    fun keepsThePhotoAndFillsToTheNewSize() {
        val w = 60
        val h = 40
        val src = IntArray(w * h) { i -> rgb((i * 7) % 256, (i * 13) % 256, (i * 3) % 256) }
        val pad = MarginFill.padding(w, h, 1f)
        val out = MarginFill.extend(src, w, h, pad)
        assertEquals(60 * 60, out.size)
        for (y in 0 until h) for (x in 0 until w) {
            assertEquals(src[y * w + x], out[(y + pad.top) * w + x])
        }
        assertTrue(out.all { (it ushr 24) == 0xFF })
    }

    @Test
    fun uniformPhotoGivesUniformMargins() {
        val c = rgb(30, 120, 200)
        val out = MarginFill.extend(IntArray(80 * 50) { c }, 80, 50, MarginFill.padding(80, 50, 1f))
        for (p in out) {
            assertTrue(abs(r(p) - 30) <= 1 && abs(g(p) - 120) <= 1 && abs(b(p) - 200) <= 1)
        }
    }

    @Test
    fun rowNextToTheSeamMirrorsTheEdge() {
        val w = 50
        val h = 100
        // Every row has its own grey level.
        val src = IntArray(w * h) { i -> (i / w * 2).let { v -> rgb(v, v, v) } }
        val p = MarginFill.Padding(20, 20, 0, 0)
        val out = MarginFill.extend(src, w, h, p)
        // The first margin row above the photo copies photo row 1 (mirror), barely blended.
        val firstMargin = out[(p.top - 1) * w + w / 2]
        assertTrue("got ${r(firstMargin)}", abs(r(firstMargin) - r(src[1 * w])) <= 3)
        val lastMargin = out[(p.top + h) * w + w / 2]
        assertTrue("got ${r(lastMargin)}", abs(r(lastMargin) - r(src[(h - 2) * w])) <= 3)
    }

    @Test
    fun objectsInsideThePhotoDoNotShowUpInTheMargin() {
        // Sky-blue photo with a bright red block in the middle (far from the edges).
        val w = 120
        val h = 80
        val sky = rgb(90, 150, 230)
        val src = IntArray(w * h) { i ->
            val x = i % w
            val y = i / w
            if (x in 50..70 && y in 30..50) rgb(255, 0, 0) else sky
        }
        val pad = MarginFill.padding(w, h, 1f)
        val out = MarginFill.extend(src, w, h, pad)
        for (y in 0 until pad.top) for (x in 0 until w) {
            val q = out[y * w + x]
            assertTrue("red leaked at ($x,$y): ${r(q)}", r(q) < 120)
        }
    }

    @Test
    fun depthStaysInTheBand() {
        assertEquals(1, MarginFill.depth(0, 10.0, 100))
        assertTrue(MarginFill.depth(1000, 10.0, 100) <= 10)
        assertEquals(0, MarginFill.depth(5, 1.0, 1)) // one-row photo
    }
}
