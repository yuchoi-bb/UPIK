package com.yuchoi.upik.core.strava

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HeartZonesTest {

    private fun red(c: Int) = (c ushr 16) and 0xFF
    private fun green(c: Int) = (c ushr 8) and 0xFF
    private fun blue(c: Int) = c and 0xFF

    @Test
    fun redFrom170() {
        val c = HeartZones.colorAt(175.0)
        assertEquals(0xFFFF1744.toInt(), c)
        assertEquals(c, HeartZones.colorAt(HeartZones.RED_FROM))
        val below = HeartZones.colorAt(150.0)
        assertTrue(green(below) > green(c) + 80) // clearly not red yet
    }

    @Test
    fun lowRatesAreCool() {
        val c = HeartZones.colorAt(100.0)
        assertTrue(blue(c) > red(c))
        // Blends between anchors.
        val mid = HeartZones.colorAt(122.5)
        assertTrue(mid != HeartZones.colorAt(110.0) && mid != HeartZones.colorAt(135.0))
    }

    @Test
    fun gradientRunsTopToBottom() {
        val (colors, positions) = HeartZones.gradient(140.0, 185.0)
        assertEquals(colors.size, positions.size)
        assertEquals(0f, positions.first(), 1e-6f)
        assertEquals(1f, positions.last(), 1e-6f)
        for (i in 1 until positions.size) assertTrue(positions[i] > positions[i - 1])
        assertEquals(0xFFFF1744.toInt(), colors.first()) // top = 185 bpm
        // 170 sits at (185 − 170) / 45 from the top.
        val i170 = colors.indexOf(0xFFFF1744.toInt(), 1)
        assertEquals(15f / 45f, positions[i170], 1e-5f)
    }

    @Test
    fun flatRangeStillValid() {
        val (colors, positions) = HeartZones.gradient(150.0, 150.0)
        assertEquals(2, colors.size)
        assertEquals(1f, positions[1], 0f)
    }

    @Test
    fun rangeHasRoom() {
        val r = HeartZones.range(doubleArrayOf(140.0, 180.0))
        assertEquals(135.2, r.start, 1e-9)
        assertEquals(184.8, r.endInclusive, 1e-9)
    }

    private fun IntArray.indexOf(v: Int, from: Int): Int = (from until size).first { this[it] == v }
}
