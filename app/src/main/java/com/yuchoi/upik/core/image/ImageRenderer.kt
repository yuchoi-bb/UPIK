package com.yuchoi.upik.core.image

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import com.yuchoi.upik.core.color.ColorMath
import com.yuchoi.upik.core.color.Lut3D
import com.yuchoi.upik.core.crop.CropMath
import com.yuchoi.upik.core.crop.CropRect
import com.yuchoi.upik.core.resize.ResizeMath
import com.yuchoi.upik.core.resize.ResizeSpec
import com.yuchoi.upik.editor.PlacedSticker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.min

object ImageRenderer {

    /** Pixels per processing band (≈1 MB of ARGB ints per worker). */
    private const val BAND_PIXELS = 1 shl 18

    /**
     * Applies a baked colour LUT and vignette, processing horizontal bands in parallel.
     * Returns [src] itself when there is nothing to do, otherwise a new mutable bitmap.
     */
    suspend fun applyColor(src: Bitmap, lut: Lut3D?, vignette: Float): Bitmap {
        if (lut == null && vignette == 0f) return src
        val w = src.width
        val h = src.height
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val bandRows = (BAND_PIXELS / w).coerceAtLeast(8)
        val pixelLock = Mutex()
        coroutineScope {
            var y = 0
            while (y < h) {
                val y0 = y
                val rows = min(bandRows, h - y0)
                launch(Dispatchers.Default) {
                    val buffer = IntArray(w * rows)
                    pixelLock.withLock { src.getPixels(buffer, 0, w, 0, y0, w, rows) }
                    ColorMath.process(buffer, w, rows, y0, h, lut, vignette)
                    pixelLock.withLock { out.setPixels(buffer, 0, w, 0, y0, w, rows) }
                }
                y += rows
            }
        }
        out.setHasAlpha(src.hasAlpha())
        return out
    }

    /** Draws [stickers] onto [canvas], which covers an image of [width]×[height]. */
    fun drawStickers(canvas: Canvas, width: Int, height: Int, stickers: List<PlacedSticker>) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val matrix = Matrix()
        for (sticker in stickers) {
            val bmp = sticker.bitmap
            val t = sticker.transform
            // The box may be stretched (graphs) while the bitmap is being drawn again.
            val boxWidth = t.widthFrac * width
            val scaleX = boxWidth / bmp.width
            val scaleY = boxWidth * sticker.aspect / bmp.height
            matrix.reset()
            matrix.postTranslate(-bmp.width / 2f, -bmp.height / 2f)
            if (t.flipped) matrix.postScale(-1f, 1f)
            matrix.postScale(scaleX, scaleY)
            matrix.postRotate(t.rotation)
            matrix.postTranslate(t.cx * width, t.cy * height)
            canvas.drawBitmap(bmp, matrix, paint)
        }
    }

    /** Full-resolution export: colour → stickers → crop → downscale. Never modifies [source]. */
    suspend fun renderExport(
        source: Bitmap,
        lut: Lut3D?,
        vignette: Float,
        stickers: List<PlacedSticker>,
        crop: CropRect?,
        cropRatio: Float?,
        resize: ResizeSpec,
    ): Bitmap {
        var out = applyColor(source, lut, vignette)
        if (stickers.isNotEmpty()) {
            if (out === source || !out.isMutable) {
                out = out.copy(Bitmap.Config.ARGB_8888, true)
                    ?: throw IllegalStateException("Bitmap 복사 실패")
            }
            drawStickers(Canvas(out), out.width, out.height, stickers)
        }
        if (crop != null) {
            val area = CropMath.toPixels(crop, out.width, out.height, cropRatio)
            if (area.width != out.width || area.height != out.height) {
                val cropped = Bitmap.createBitmap(out, area.x, area.y, area.width, area.height)
                if (out !== source && cropped !== out) out.recycle()
                out = cropped
            }
        }
        val target = ResizeMath.target(out.width, out.height, resize)
        if (target.width != out.width || target.height != out.height) {
            val scaled = BitmapOps.downscale(out, target.width, target.height)
            if (out !== source && scaled !== out) out.recycle()
            out = scaled
        }
        return out
    }
}
