package com.yuchoi.upik.core.erase

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * On-device object removal with MI-GAN (Picsart AI Research, MIT), run with ONNX Runtime.
 *
 * The model pipeline takes an RGB image and a mask (255 keep, 0 erase) of any size, crops
 * around the mask, inpaints at 512 px and blends the result back. Only a region around the
 * strokes ([EraseMath.cropRect]) is sent, so large photos keep their resolution elsewhere.
 */
class OnnxEraser(private val context: Context) : Closeable {

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private var session: OrtSession? = null

    /**
     * Erases what [strokes] cover in [source]. Returns the new bitmap and a patch holding the
     * original pixels of the changed region (for undo), or null when nothing is painted.
     * Blocking: call from Dispatchers.Default.
     */
    fun erase(source: Bitmap, strokes: List<BrushStroke>): Pair<Bitmap, ErasePatch>? {
        val w = source.width
        val h = source.height
        val bounds = EraseMath.bounds(strokes, w, h) ?: return null
        val crop = EraseMath.cropRect(bounds, w, h)
        val mask = EraseMath.rasterize(strokes, w, h, crop)
        if (EraseMath.paintedFraction(mask) == 0f) return null

        val cw = crop.width
        val ch = crop.height
        val n = cw * ch
        val original = IntArray(n)
        source.getPixels(original, 0, cw, crop.x, crop.y, cw, ch)

        val image = ByteBuffer.allocateDirect(3 * n).order(ByteOrder.nativeOrder())
        for (c in 0 until 3) {
            val shift = 16 - 8 * c
            for (i in 0 until n) image.put(((original[i] shr shift) and 0xFF).toByte())
        }
        image.rewind()
        val maskBuf = ByteBuffer.allocateDirect(n).order(ByteOrder.nativeOrder())
        maskBuf.put(mask).rewind()

        val s = session()
        val names = s.inputNames.toList()
        val imageName = names.firstOrNull { it.contains("image") } ?: names[0]
        val maskName = names.firstOrNull { it.contains("mask") } ?: names[1]
        val result = IntArray(n)
        OnnxTensor.createTensor(env, image, longArrayOf(1, 3, ch.toLong(), cw.toLong()), OnnxJavaType.UINT8).use { imageT ->
            OnnxTensor.createTensor(env, maskBuf, longArrayOf(1, 1, ch.toLong(), cw.toLong()), OnnxJavaType.UINT8).use { maskT ->
                s.run(mapOf(imageName to imageT, maskName to maskT)).use { outputs ->
                    val out = (outputs.get(0) as OnnxTensor).byteBuffer
                    for (i in 0 until n) {
                        val r = out.get(i).toInt() and 0xFF
                        val g = out.get(n + i).toInt() and 0xFF
                        val b = out.get(2 * n + i).toInt() and 0xFF
                        result[i] = (original[i] and 0xFF000000.toInt()) or (r shl 16) or (g shl 8) or b
                    }
                }
            }
        }

        val bitmap = source.copy(Bitmap.Config.ARGB_8888, true)
        bitmap.setPixels(result, 0, cw, crop.x, crop.y, cw, ch)
        return bitmap to ErasePatch(crop, original)
    }

    private fun session(): OrtSession {
        session?.let { return it }
        val model = context.assets.open(MODEL_ASSET).use { it.readBytes() }
        val options = OrtSession.SessionOptions().apply {
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
        }
        return env.createSession(model, options).also { session = it }
    }

    override fun close() {
        session?.close()
        session = null
    }

    companion object {
        const val MODEL_ASSET = "models/migan_pipeline_v2.onnx"

        /** Returns a copy of [bitmap] with [patch]'s pixels put back (undo of an erase). */
        fun applyPatch(bitmap: Bitmap, patch: ErasePatch): Bitmap {
            val b = patch.box
            val out = bitmap.copy(Bitmap.Config.ARGB_8888, true)
            if (b.right <= out.width && b.bottom <= out.height) {
                out.setPixels(patch.pixels, 0, b.width, b.x, b.y, b.width, b.height)
            }
            return out
        }
    }
}
