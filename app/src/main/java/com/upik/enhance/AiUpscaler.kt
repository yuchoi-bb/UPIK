package com.upik.enhance

import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.gpu.CompatibilityList
import org.tensorflow.lite.gpu.GpuDelegate
import java.io.Closeable
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.sqrt

/**
 * 2단계: Real-ESRGAN(TFLite)으로 AI 업스케일.
 *
 * 모델은 x4(realesr-general-x4v3)를 쓰고, 출력은 [targetScale]배(기본 2배)로 맞춘다.
 * 모델 준비 방법은 scripts/convert_realesrgan.py를 참고.
 *
 * 주의: GPU delegate는 자신을 만든 스레드에서만 써야 한다.
 * create()와 upscale()은 반드시 같은 단일 스레드에서 호출해야 한다
 * (EnhancePipeline이 전용 디스패처로 이를 보장한다).
 */
class AiUpscaler private constructor(
    private val interpreter: Interpreter,
    private val gpu: GpuDelegate?,
    val targetScale: Int,
    overlap: Int,
    /** 입력이 이보다 크면 먼저 줄인다. 출력 메모리 = 입력 × targetScale² × 4바이트. */
    private val maxInputPixels: Int,
) : Closeable {

    val tileSize: Int
    val modelScale: Int
    val usingGpu: Boolean get() = gpu != null

    private val inBuf: ByteBuffer
    private val outBuf: ByteBuffer
    private val tiler: TiledUpscaler

    init {
        val inT = interpreter.getInputTensor(0)
        val outT = interpreter.getOutputTensor(0)
        val inShape = inT.shape()   // [1, H, W, 3]
        val outShape = outT.shape() // [1, H*s, W*s, 3]
        check(inT.dataType() == DataType.FLOAT32 && outT.dataType() == DataType.FLOAT32) {
            "float32 입출력 모델이 필요합니다 (현재 입력 ${inT.dataType()}, 출력 ${outT.dataType()})"
        }
        check(inShape.size == 4 && inShape[3] == 3 && inShape[1] == inShape[2]) {
            "입력은 NHWC [1, N, N, 3] 형태여야 합니다: ${inShape.contentToString()}"
        }
        check(outShape.size == 4 && outShape[3] == 3 && outShape[1] % inShape[1] == 0) {
            "출력 형태를 알 수 없습니다: ${outShape.contentToString()}"
        }
        tileSize = inShape[1]
        modelScale = outShape[1] / inShape[1]

        inBuf = ByteBuffer.allocateDirect(inT.numBytes()).order(ByteOrder.nativeOrder())
        outBuf = ByteBuffer.allocateDirect(outT.numBytes()).order(ByteOrder.nativeOrder())
        tiler = TiledUpscaler(tileSize, modelScale, targetScale, overlap) { input, output ->
            inBuf.rewind()
            inBuf.asFloatBuffer().put(input)
            outBuf.rewind()
            interpreter.run(inBuf, outBuf)
            outBuf.rewind()
            outBuf.asFloatBuffer().get(output)
        }
    }

    suspend fun upscale(src: Bitmap, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): Bitmap {
        val ctx = currentCoroutineContext()
        val input = src.ensureArgb8888().limitPixels(maxInputPixels)
        val w = input.width
        val h = input.height
        val pixels = IntArray(w * h)
        input.getPixels(pixels, 0, w, 0, 0, w, h)
        if (input !== src) input.recycle()

        val out = tiler.upscale(pixels, w, h) { done, total ->
            ctx.ensureActive() // 취소되면 다음 타일로 넘어가지 않는다
            onProgress(done, total)
        }
        return Bitmap.createBitmap(out, w * targetScale, h * targetScale, Bitmap.Config.ARGB_8888)
    }

    override fun close() {
        interpreter.close()
        gpu?.close()
    }

    companion object {
        const val DEFAULT_MODEL_ASSET = "realesrgan_x4.tflite"

        fun create(
            context: Context,
            assetName: String = DEFAULT_MODEL_ASSET,
            targetScale: Int = 2,
            overlap: Int = 16,
            maxInputPixels: Int = 4_000_000,
            useGpu: Boolean = true,
        ): AiUpscaler {
            val model = context.assets.openFd(assetName).use { fd ->
                FileInputStream(fd.fileDescriptor).channel.use { ch ->
                    ch.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
                }
            }

            if (useGpu) {
                runCatching {
                    val compat = CompatibilityList()
                    if (compat.isDelegateSupportedOnThisDevice) {
                        val delegate = GpuDelegate(compat.bestOptionsForThisDevice)
                        val interp = Interpreter(model, Interpreter.Options().addDelegate(delegate))
                        return AiUpscaler(interp, delegate, targetScale, overlap, maxInputPixels)
                    }
                }
                // GPU를 쓸 수 없으면 CPU로 넘어간다.
            }
            val interp = Interpreter(model, Interpreter.Options().setNumThreads(4))
            return AiUpscaler(interp, null, targetScale, overlap, maxInputPixels)
        }
    }
}

private fun Bitmap.limitPixels(maxPixels: Int): Bitmap {
    val px = width.toLong() * height
    if (px <= maxPixels) return this
    val s = sqrt(maxPixels.toDouble() / px)
    return Bitmap.createScaledBitmap(this, (width * s).toInt(), (height * s).toInt(), true)
}
