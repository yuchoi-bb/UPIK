package com.yuchoi.upik.core.resize

import org.junit.Assert.assertEquals
import org.junit.Test

class ResizeMathTest {

    @Test
    fun originalKeepsSize() {
        assertEquals(PixelSize(4000, 3000), ResizeMath.target(4000, 3000, ResizeSpec.Original))
    }

    @Test
    fun percentScalesBothSides() {
        assertEquals(PixelSize(2000, 1500), ResizeMath.target(4000, 3000, ResizeSpec.Percent(50)))
        assertEquals(PixelSize(1000, 750), ResizeMath.target(4000, 3000, ResizeSpec.Percent(25)))
    }

    @Test
    fun longEdgeWorksForLandscapeAndPortrait() {
        assertEquals(PixelSize(1080, 810), ResizeMath.target(4000, 3000, ResizeSpec.LongEdge(1080)))
        assertEquals(PixelSize(810, 1080), ResizeMath.target(3000, 4000, ResizeSpec.LongEdge(1080)))
    }

    @Test
    fun neverUpscales() {
        assertEquals(PixelSize(800, 600), ResizeMath.target(800, 600, ResizeSpec.LongEdge(2048)))
        assertEquals(PixelSize(800, 600), ResizeMath.target(800, 600, ResizeSpec.Percent(150)))
    }

    @Test
    fun neverReturnsZero() {
        assertEquals(PixelSize(1, 1), ResizeMath.target(10, 3, ResizeSpec.Percent(1)))
    }

    @Test
    fun decodeSampleSizeTargetsEditResolution() {
        assertEquals(1, ResizeMath.decodeSampleSize(4000, 4096))
        assertEquals(1, ResizeMath.decodeSampleSize(5000, 4096))
        assertEquals(2, ResizeMath.decodeSampleSize(8160, 4096)) // 50MP
        assertEquals(2, ResizeMath.decodeSampleSize(12000, 4096)) // 108MP
        assertEquals(4, ResizeMath.decodeSampleSize(16320, 4096)) // 200MP
    }
}
