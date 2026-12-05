package com.upik.enhance

import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 고정 크기 입력만 받는 SR 모델로 큰 사진을 처리하기 위한 타일링 로직.
 * Android와 TFLite에 의존하지 않으므로 JVM 단위 테스트로 검증할 수 있다.
 *
 * - 사진을 (tileSize - 2*overlap) 크기의 중심 영역으로 나누고, 각 타일 주변에
 *   overlap 픽셀의 여유를 붙여 모델에 넣는다. 결과에서는 중심 영역만 잘라 써서
 *   타일 경계에 이음매가 생기지 않게 한다. 사진 가장자리는 끝 픽셀을 반복해서 채운다.
 * - 모델 배율(modelScale)이 목표 배율(targetScale)보다 크면 f×f 박스 평균으로 줄인다.
 *   예: x4 모델 + 목표 2배 → 타일마다 4배로 만든 뒤 2×2 평균으로 2배가 된다.
 *
 * 픽셀은 ARGB_8888 Int 형식이다. 모델 입력과 출력은 NHWC float [0, 1] RGB 형식이다.
 */
class TiledUpscaler(
    private val tileSize: Int,
    private val modelScale: Int,
    private val targetScale: Int,
    private val overlap: Int,
    /** input: tileSize²×3, output: (tileSize·modelScale)²×3 */
    private val runModel: (input: FloatArray, output: FloatArray) -> Unit,
) {
    init {
        require(targetScale in 1..modelScale && modelScale % targetScale == 0) {
            "targetScale($targetScale)은 modelScale($modelScale)의 약수여야 합니다"
        }
        require(overlap >= 0 && tileSize > 2 * overlap) { "tileSize는 2*overlap보다 커야 합니다" }
    }

    private val outTile = tileSize * modelScale
    private val input = FloatArray(tileSize * tileSize * 3)
    private val output = FloatArray(outTile * outTile * 3)

    /** @param onTile 타일 하나가 끝날 때마다 호출된다. 예외를 던지면 작업이 취소된다. */
    fun upscale(
        pixels: IntArray,
        width: Int,
        height: Int,
        onTile: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): IntArray {
        require(pixels.size == width * height)
        val core = tileSize - 2 * overlap
        val f = modelScale / targetScale
        val outW = width * targetScale
        val out = IntArray(outW * height * targetScale)
        val tilesX = (width + core - 1) / core
        val tilesY = (height + core - 1) / core
        val total = tilesX * tilesY
        var done = 0
        val inv = 1f / (f * f)
        val off = overlap * modelScale

        for (ty in 0 until tilesY) {
            for (tx in 0 until tilesX) {
                val x0 = tx * core
                val y0 = ty * core
                val cw = min(core, width - x0)
                val ch = min(core, height - y0)

                fillInput(pixels, width, height, x0 - overlap, y0 - overlap)
                runModel(input, output)

                for (j in 0 until ch * targetScale) {
                    val outRow = (y0 * targetScale + j) * outW + x0 * targetScale
                    for (i in 0 until cw * targetScale) {
                        var r = 0f
                        var g = 0f
                        var b = 0f
                        for (dy in 0 until f) {
                            val rowBase = (off + j * f + dy) * outTile + off + i * f
                            for (dx in 0 until f) {
                                val idx = (rowBase + dx) * 3
                                r += output[idx]
                                g += output[idx + 1]
                                b += output[idx + 2]
                            }
                        }
                        out[outRow + i] = argb(r * inv, g * inv, b * inv)
                    }
                }
                onTile(++done, total)
            }
        }
        return out
    }

    private fun fillInput(pixels: IntArray, width: Int, height: Int, ox: Int, oy: Int) {
        var k = 0
        for (j in 0 until tileSize) {
            val row = (oy + j).coerceIn(0, height - 1) * width
            for (i in 0 until tileSize) {
                val p = pixels[row + (ox + i).coerceIn(0, width - 1)]
                input[k++] = ((p shr 16) and 0xFF) / 255f
                input[k++] = ((p shr 8) and 0xFF) / 255f
                input[k++] = (p and 0xFF) / 255f
            }
        }
    }

    private fun argb(r: Float, g: Float, b: Float): Int =
        (0xFF shl 24) or (to8(r) shl 16) or (to8(g) shl 8) or to8(b)

    private fun to8(v: Float): Int = (v * 255f).roundToInt().coerceIn(0, 255)
}
