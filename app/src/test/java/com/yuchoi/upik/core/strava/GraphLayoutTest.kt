package com.yuchoi.upik.core.strava

import org.junit.Assert.assertEquals
import org.junit.Test

class GraphLayoutTest {

    @Test
    fun widerStickerGetsWiderBitmapAtTheSameDensity() {
        // Placed at 0.5 of the visible width with a 1200 px bitmap → 2400 px per width.
        assertEquals(1200 to 440, GraphLayout.canvasSize(2400f, 0.5f, 440f / 1200f, 300, 150))
        assertEquals(2400 to 880, GraphLayout.canvasSize(2400f, 1.0f, 440f / 1200f, 300, 150))
        // Stretched taller: only the height changes.
        assertEquals(1200 to 900, GraphLayout.canvasSize(2400f, 0.5f, 0.75f, 300, 150))
    }

    @Test
    fun clampsToMinimumAndMaximum() {
        assertEquals(300 to 150, GraphLayout.canvasSize(2400f, 0.05f, 0.1f, 300, 150))
        assertEquals(GraphLayout.MAX_PX to GraphLayout.MAX_PX, GraphLayout.canvasSize(2400f, 3f, 2f, 300, 150))
    }

    @Test
    fun minimumFraction() {
        assertEquals(0.125f, GraphLayout.minVisibleFraction(300, 2400f), 1e-6f)
        assertEquals(0f, GraphLayout.minVisibleFraction(300, 0f), 0f)
    }
}
