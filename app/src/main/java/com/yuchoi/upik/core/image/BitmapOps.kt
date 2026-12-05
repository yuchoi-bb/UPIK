package com.yuchoi.upik.core.image

import android.graphics.Bitmap
import com.yuchoi.upik.core.crop.MarginFill
import com.yuchoi.upik.core.resize.ResizeMath
import com.yuchoi.upik.core.resize.ResizeSpec

object BitmapOps {

    /** Returns [src] if it is already ARGB_8888, otherwise a converted copy. */
    fun ensureArgb8888(src: Bitmap): Bitmap {
        if (src.config == Bitmap.Config.ARGB_8888) return src
        return src.copy(Bitmap.Config.ARGB_8888, false)
            ?: throw IllegalStateException("Bitmap 변환 실패 (${src.config})")
    }

    /**
     * High-quality downscale: repeated 2× bilinear halving (≈ box filter, no aliasing),
     * then one final bilinear step to the exact size. Never upscales and never recycles [src].
     */
    fun downscale(src: Bitmap, targetWidth: Int, targetHeight: Int): Bitmap {
        if (targetWidth >= src.width && targetHeight >= src.height) return src
        var current = src
        while (current.width / 2 >= targetWidth && current.height / 2 >= targetHeight) {
            val next = Bitmap.createScaledBitmap(current, current.width / 2, current.height / 2, true)
            if (current !== src) current.recycle()
            current = next
        }
        if (current.width != targetWidth || current.height != targetHeight) {
            val next = Bitmap.createScaledBitmap(current, targetWidth, targetHeight, true)
            if (current !== src && next !== current) current.recycle()
            current = next
        }
        return current
    }

    /**
     * [src] fitted into [ratio] (width / height) without cropping: the missing space is filled
     * with the photo's own colours ([MarginFill]). Returns [src] itself when no margin is needed.
     */
    fun extendToRatio(src: Bitmap, ratio: Float): Pair<Bitmap, MarginFill.Padding> {
        val pad = MarginFill.padding(src.width, src.height, ratio)
        if (pad.isZero) return src to pad
        val argb = ensureArgb8888(src)
        val pixels = IntArray(argb.width * argb.height)
        argb.getPixels(pixels, 0, argb.width, 0, 0, argb.width, argb.height)
        val outW = argb.width + pad.left + pad.right
        val outH = argb.height + pad.top + pad.bottom
        val out = MarginFill.extend(pixels, argb.width, argb.height, pad)
        return Bitmap.createBitmap(out, outW, outH, Bitmap.Config.ARGB_8888) to pad
    }

    fun downscaleToLongEdge(src: Bitmap, maxEdge: Int): Bitmap {
        val target = ResizeMath.target(src.width, src.height, ResizeSpec.LongEdge(maxEdge))
        return downscale(src, target.width, target.height)
    }

    /** Crops fully transparent margins (e.g. around a sticker PNG). Returns [src] if none. */
    fun trimTransparent(src: Bitmap, alphaThreshold: Int = 8): Bitmap {
        if (!src.hasAlpha()) return src
        val w = src.width
        val h = src.height
        val row = IntArray(w)
        var top = -1
        var bottom = -1
        var left = w
        var right = -1
        for (y in 0 until h) {
            src.getPixels(row, 0, w, 0, y, w, 1)
            var first = -1
            var last = -1
            for (x in 0 until w) {
                if ((row[x] ushr 24) > alphaThreshold) {
                    if (first < 0) first = x
                    last = x
                }
            }
            if (first >= 0) {
                if (top < 0) top = y
                bottom = y
                if (first < left) left = first
                if (last > right) right = last
            }
        }
        if (top < 0) return src // Fully transparent: keep as is.
        if (left == 0 && top == 0 && right == w - 1 && bottom == h - 1) return src
        return Bitmap.createBitmap(src, left, top, right - left + 1, bottom - top + 1)
    }
}
