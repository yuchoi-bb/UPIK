package com.yuchoi.upik.core.upscale

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.Closeable
import java.nio.FloatBuffer

/**
 * On-device AI upscaling with Real-ESRGAN (realesr-general-x4v3, denoise strength 0.5),
 * converted to ONNX and run with ONNX Runtime (XNNPACK when available).
 */
class OnnxUpscaler(private val context: Context) : Closeable {

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private var session: OrtSession? = null

    /**
     * Upscales [source] by [factor] (2 or 4). Runs tile by tile, reporting progress (0..1),
     * and stops between tiles when the coroutine is cancelled. Blocking per tile: call from
     * Dispatchers.Default.
     */
    suspend fun upscale(source: Bitmap, factor: Int, onProgress: (Float) -> Unit): Bitmap {
        require(factor == 2 || factor == 4) { "factor must be 2 or 4" }
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        val outW = w * factor
        val outH = h * factor
        val out = IntArray(outW * outH)

        val s = session()
        val inputName = s.inputNames.first()
        val size = UpscaleMath.INPUT
        val shape = longArrayOf(1, 3, size.toLong(), size.toLong())
        val input = FloatArray(3 * size * size)
        val result = FloatArray(3 * size * size * UpscaleMath.MODEL_SCALE * UpscaleMath.MODEL_SCALE)
        val tiles = UpscaleMath.tiles(w, h)
        onProgress(0f)
        tiles.forEachIndexed { index, tile ->
            currentCoroutineContext().ensureActive()
            UpscaleMath.extract(pixels, w, h, tile, UpscaleMath.PAD, size, input)
            OnnxTensor.createTensor(env, FloatBuffer.wrap(input), shape).use { tensor ->
                s.run(mapOf(inputName to tensor)).use { outputs ->
                    (outputs.get(0) as OnnxTensor).floatBuffer.get(result)
                }
            }
            UpscaleMath.place(result, size, UpscaleMath.MODEL_SCALE, tile, UpscaleMath.PAD, factor, out, outW)
            onProgress((index + 1f) / tiles.size)
        }
        return Bitmap.createBitmap(out, outW, outH, Bitmap.Config.ARGB_8888)
    }

    private fun session(): OrtSession {
        session?.let { return it }
        val model = context.assets.open(MODEL_ASSET).use { it.readBytes() }
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        val options = OrtSession.SessionOptions().apply {
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        try {
            // XNNPACK does the threading itself; keep ONNX Runtime's own pool small.
            options.addXnnpack(mapOf("intra_op_num_threads" to threads.toString()))
            options.setIntraOpNumThreads(1)
        } catch (e: Exception) {
            options.setIntraOpNumThreads(threads)
        }
        return env.createSession(model, options).also { session = it }
    }

    override fun close() {
        session?.close()
        session = null
    }

    companion object {
        const val MODEL_ASSET = "models/realesr_general_x4v3_dn05_256.onnx"
    }
}
