package com.upik.enhance

import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

/**
 * 2단계 구성:
 *  - basic():     기본 보정만 (WB + 노이즈 제거 + CLAHE + 샤프닝)
 *  - aiUpscale(): AI 업스케일(목표 2배) → 톤 보정(WB + CLAHE)
 *  - extendCanvas(): 비율 맞추기 (모자란 영역을 원본 색으로 이어서 채움)
 *
 * AI 단계에서는 원본을 그대로 모델에 넣는다. Real-ESRGAN이 노이즈와 블러를 직접
 * 처리하므로, 미리 샤프닝하면 모델이 그 인공적인 경계까지 키워 버린다.
 * 그래서 AI 결과에는 노이즈 제거와 샤프닝을 빼고 톤 보정만 한다.
 */
class EnhancePipeline(private val context: Context) {

    private val full = ClassicEnhancer()
    private val toneOnly = ClassicEnhancer(
        ClassicEnhancer.Params(denoiseSigma = 0.0, sharpenAmount = 0.0)
    )

    // GPU delegate 제약 때문에 AI 관련 작업은 전부 이 단일 스레드에서 실행한다.
    private val aiExecutor = Executors.newSingleThreadExecutor()
    private val aiDispatcher = aiExecutor.asCoroutineDispatcher()
    private var upscaler: AiUpscaler? = null
    private val extender = CanvasExtender()

    suspend fun basic(src: Bitmap): Bitmap = withContext(Dispatchers.Default) {
        full.enhance(src)
    }

    /** 원본을 자르지 않고 ratioW:ratioH에 맞게 모자란 부분을 채운다 (예: 가로 사진 → 1:1이면 위·아래를 채움). */
    suspend fun extendCanvas(
        src: Bitmap,
        ratioW: Int,
        ratioH: Int,
        mode: CanvasExtender.Mode = CanvasExtender.Mode.MIRROR_BLUR,
    ): Bitmap = withContext(Dispatchers.Default) {
        extender.extend(src, ratioW, ratioH, mode)
    }

    /** @throws java.io.FileNotFoundException assets에 모델이 없을 때 */
    suspend fun aiUpscale(src: Bitmap, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): Bitmap {
        val up = withContext(aiDispatcher) {
            val u = upscaler ?: AiUpscaler.create(context).also { upscaler = it }
            u.upscale(src, onProgress)
        }
        return withContext(Dispatchers.Default) {
            toneOnly.enhance(up).also { up.recycle() }
        }
    }

    fun close() {
        aiExecutor.execute { upscaler?.close(); upscaler = null }
        aiExecutor.shutdown()
    }
}
