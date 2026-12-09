package com.yuchoi.upik.core.crop

import com.yuchoi.upik.core.resize.PixelSize
import com.yuchoi.upik.core.resize.ResizeMath
import com.yuchoi.upik.core.resize.ResizeSpec
import com.yuchoi.upik.editor.StickerGeometry
import com.yuchoi.upik.editor.StickerTransform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CropMathTest {

    @Test
    fun initialFrameIsLargestCentredFrame() {
        // Portrait phone photo 3000×4000 (3:4) cropped to 4:5 uses the full width.
        val r = CropMath.initial(3000, 4000, 4f / 5f)
        assertEquals(0f, r.left, 1e-6f)
        assertEquals(1f, r.right, 1e-6f)
        assertEquals(0.9375f, r.height, 1e-5f)
        assertEquals(0.5f, r.centerY, 1e-6f)
        // Landscape 4000×3000 to 1:1 uses the full height.
        val sq = CropMath.initial(4000, 3000, 1f)
        assertEquals(1f, sq.height, 1e-6f)
        assertEquals(0.75f, sq.width, 1e-6f)
    }

    @Test
    fun pixelsKeepTheExactRatio() {
        val px = CropMath.toPixels(CropMath.initial(3000, 4000, 4f / 5f), 3000, 4000, 4f / 5f)
        assertEquals(PixelRect(0, 125, 3000, 3750), px)
        val story = CropMath.toPixels(CropMath.initial(3000, 4000, 9f / 16f), 3000, 4000, 9f / 16f)
        assertEquals(4000, story.height)
        assertEquals(2250, story.width)
    }

    @Test
    fun moveStaysInsideTheImage() {
        val r = CropMath.initial(3000, 4000, 1f) // full width, 0.75 height
        val down = CropMath.move(r, 0f, 1f)
        assertEquals(1f, down.bottom, 1e-6f)
        val left = CropMath.move(r, -0.5f, 0f)
        assertEquals(0f, left.left, 1e-6f)
    }

    @Test
    fun scaleKeepsRatioAndLimits() {
        val w = 3000
        val h = 4000
        val ratio = 1f
        val full = CropMath.initial(w, h, ratio)
        val half = CropMath.scale(full, 0.5f, w, h, ratio)
        assertEquals(0.5f, half.width, 1e-5f)
        assertEquals(half.width * w, half.height * h, 1f) // still square in pixels
        val tooSmall = CropMath.scale(full, 0.01f, w, h, ratio)
        assertEquals(CropMath.MIN_FRACTION, tooSmall.width, 1e-5f)
        val tooBig = CropMath.scale(half, 10f, w, h, ratio)
        assertEquals(1f, tooBig.width, 1e-5f)
        assertTrue(tooBig.bottom <= 1f + 1e-6f && tooBig.top >= -1e-6f)
    }

    @Test
    fun instagramWidthPreset() {
        assertEquals(PixelSize(1080, 1350), ResizeMath.target(3000, 3750, ResizeSpec.INSTAGRAM))
        assertEquals(PixelSize(1080, 1440), ResizeMath.target(3000, 4000, ResizeSpec.INSTAGRAM))
        assertEquals(PixelSize(1080, 1920), ResizeMath.target(2250, 4000, ResizeSpec.INSTAGRAM))
        // Never enlarges small images.
        assertEquals(PixelSize(800, 1000), ResizeMath.target(800, 1000, ResizeSpec.INSTAGRAM))
    }

    @Test
    fun stickerPlacementFollowsTheCrop() {
        val crop = CropRect(0.25f, 0.1f, 0.75f, 0.9f)
        val t = StickerGeometry.fromCropSpace(StickerTransform(cx = 0.5f, cy = 0.5f, widthFrac = 0.4f), crop)
        assertEquals(0.5f, t.cx, 1e-6f)
        assertEquals(0.5f, t.cy, 1e-6f)
        assertEquals(0.2f, t.widthFrac, 1e-6f)
        val corner = StickerGeometry.fromCropSpace(StickerTransform(cx = 0f, cy = 1f), crop)
        assertEquals(0.25f, corner.cx, 1e-6f)
        assertEquals(0.9f, corner.cy, 1e-6f)
    }
}
