package com.upik.enhance

import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.Rect
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 캔버스 확장 (아웃페인팅의 비 AI 버전).
 * 원본을 자르지 않고 목표 비율에 맞게 모자란 부분을 원본 색으로 이어서 채운다.
 *
 * MIRROR_BLUR (기본)
 *   1. 원본 가장자리 근처의 띠(높이의 12%) 안에서만 거울처럼 뒤집어 덧붙인다.
 *      경계에서 멀어질수록 반사 깊이가 그 띠 두께에 수렴하므로, 사진 안쪽의 사물
 *      (산, 해, 나무 등)이 확장 영역에 비쳐 나오지 않고 가장자리 색만 이어진다.
 *   2. 경계에서 멀어질수록 크게 블러 처리한 버전과 섞어서, 늘어난 줄무늬 없이 색만
 *      부드럽게 번져 나가게 한다.
 *
 * BLUR_BACKGROUND
 *   원본을 꽉 차게 키워 강하게 블러 처리하고 살짝 어둡게 만든 배경 위에 원본을 가운데 올린다.
 *   인스타그램 스타일이며, 경계는 보이지만 어떤 사진에서도 무난하다.
 */
class CanvasExtender {

    enum class Mode { MIRROR_BLUR, BLUR_BACKGROUND }

    data class Params(
        /** 반사에 쓰는 가장자리 띠 두께 (원본 높이 또는 너비 대비 비율) */
        val bandRatio: Double = 0.12,
        /** 블러 버전과 완전히 섞이기까지 걸리는 거리 (덧붙인 영역 길이 대비 비율) */
        val fadeRatio: Double = 0.5,
        /** 배경 블러 강도: 블러 계산용으로 축소할 해상도의 긴 변 길이 (작을수록 더 흐려짐) */
        val blurWorkSide: Int = 256,
        val blurSigma: Double = 6.0,
        /** BLUR_BACKGROUND 배경 밝기 (1.0 = 그대로) */
        val backgroundBrightness: Double = 0.85,
    )

    fun extend(src: Bitmap, ratioW: Int, ratioH: Int, mode: Mode = Mode.MIRROR_BLUR, params: Params = Params()): Bitmap {
        val pad = CanvasPadding.compute(src.width, src.height, ratioW, ratioH)
        if (pad.isZero) return src

        val rgba = Mat()
        Utils.bitmapToMat(src.ensureArgb8888(), rgba)
        val rgb = Mat()
        Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)
        rgba.release()

        val out = when (mode) {
            Mode.MIRROR_BLUR -> mirrorBlur(rgb, pad, params)
            Mode.BLUR_BACKGROUND -> blurBackground(rgb, pad, params)
        }
        rgb.release()

        val outRgba = Mat()
        Imgproc.cvtColor(out, outRgba, Imgproc.COLOR_RGB2RGBA)
        out.release()
        val bmp = Bitmap.createBitmap(outRgba.cols(), outRgba.rows(), Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(outRgba, bmp)
        outRgba.release()
        return bmp
    }

    private fun mirrorBlur(rgb: Mat, pad: CanvasPadding, p: Params): Mat {
        val h = rgb.rows()
        val w = rgb.cols()
        val padded = Mat.zeros(h + pad.top + pad.bottom, w + pad.left + pad.right, rgb.type())
        val inner = padded.submat(Rect(pad.left, pad.top, w, h))
        rgb.copyTo(inner)
        inner.release()

        // 확장 영역의 각 줄(또는 열)을 띠 안의 반사 위치에서 복사한다.
        if (pad.isVertical) {
            val band = max(1.0, p.bandRatio * h)
            for (i in 0 until pad.top) copyLine(rgb, padded, src = reflectDepth(i, band, h), dst = pad.top - 1 - i)
            for (i in 0 until pad.bottom) copyLine(rgb, padded, src = h - 1 - reflectDepth(i, band, h), dst = pad.top + h + i)
        } else {
            val band = max(1.0, p.bandRatio * w)
            for (i in 0 until pad.left) copyLine(rgb, padded, src = reflectDepth(i, band, w), dst = pad.left - 1 - i, vertical = false)
            for (i in 0 until pad.right) copyLine(rgb, padded, src = w - 1 - reflectDepth(i, band, w), dst = pad.left + w + i, vertical = false)
        }

        val blurred = heavyBlur(padded, p)
        if (pad.isVertical) {
            blendLines(padded, blurred, count = pad.top, fadeLen = fade(pad.top, p)) { i -> pad.top - 1 - i }
            blendLines(padded, blurred, count = pad.bottom, fadeLen = fade(pad.bottom, p)) { i -> pad.top + h + i }
        } else {
            blendLines(padded, blurred, count = pad.left, fadeLen = fade(pad.left, p), vertical = false) { i -> pad.left - 1 - i }
            blendLines(padded, blurred, count = pad.right, fadeLen = fade(pad.right, p), vertical = false) { i -> pad.left + w + i }
        }
        blurred.release()
        return padded
    }

    /**
     * 경계에서 i번째 확장 줄이 가져올 원본 줄의 깊이 (가장자리에서 몇 줄 안쪽인지).
     * 경계 근처에서는 일반 거울 반사(1, 2, 3…)와 거의 같고, 멀어질수록 band에 수렴한다.
     */
    private fun reflectDepth(i: Int, band: Double, size: Int): Int =
        (band * (1.0 - exp(-(i + 1) / band))).roundToInt().coerceIn(1, max(1, size - 1))

    /**
     * 원본의 src번째 줄(열)을 결과의 dst번째 줄(열)에 복사한다.
     * 확장은 한 방향으로만 하므로 줄 길이는 항상 같다. 1픽셀짜리 사진에 대비해 src를 범위 안으로 맞춘다.
     */
    private fun copyLine(from: Mat, to: Mat, src: Int, dst: Int, vertical: Boolean = true) {
        val s = if (vertical) from.row(src.coerceIn(0, from.rows() - 1)) else from.col(src.coerceIn(0, from.cols() - 1))
        val d = if (vertical) to.row(dst) else to.col(dst)
        s.copyTo(d)
        s.release()
        d.release()
    }

    /**
     * @param indexAt 경계에서 i번째로 떨어진 줄의 실제 좌표
     * @param vertical true면 행(위·아래 확장), false면 열(좌·우 확장)
     */
    private inline fun blendLines(
        target: Mat,
        blurred: Mat,
        count: Int,
        fadeLen: Int,
        vertical: Boolean = true,
        indexAt: (Int) -> Int,
    ) {
        for (i in 0 until count) {
            val t = ((i + 1).toDouble() / fadeLen).coerceIn(0.0, 1.0)
            val w = t * t * (3 - 2 * t) // smoothstep: 경계에서는 0, 멀어질수록 1
            val idx = indexAt(i)
            val dst = if (vertical) target.row(idx) else target.col(idx)
            val blur = if (vertical) blurred.row(idx) else blurred.col(idx)
            Core.addWeighted(dst, 1.0 - w, blur, w, 0.0, dst)
            dst.release()
            blur.release()
        }
    }

    private fun fade(padLen: Int, p: Params): Int = max(1, (padLen * p.fadeRatio).roundToInt())

    private fun blurBackground(rgb: Mat, pad: CanvasPadding, p: Params): Mat {
        val outW = rgb.cols() + pad.left + pad.right
        val outH = rgb.rows() + pad.top + pad.bottom
        // 원본을 캔버스가 꽉 차게(cover) 키운 뒤 가운데를 잘라 배경으로 쓴다.
        val s = max(outW.toDouble() / rgb.cols(), outH.toDouble() / rgb.rows())
        val coverW = max(outW, (rgb.cols() * s).roundToInt())
        val coverH = max(outH, (rgb.rows() * s).roundToInt())
        val cover = Mat()
        Imgproc.resize(rgb, cover, Size(coverW.toDouble(), coverH.toDouble()), 0.0, 0.0, Imgproc.INTER_LINEAR)
        val bgView = cover.submat(Rect((coverW - outW) / 2, (coverH - outH) / 2, outW, outH))
        val bg = heavyBlur(bgView, p)
        bgView.release()
        cover.release()
        bg.convertTo(bg, -1, p.backgroundBrightness, 0.0)

        val center = bg.submat(Rect(pad.left, pad.top, rgb.cols(), rgb.rows()))
        rgb.copyTo(center)
        center.release()
        return bg
    }

    /** 큰 시그마의 블러를 빠르게 하기 위해 줄였다가 블러 처리한 뒤 다시 키운다. */
    private fun heavyBlur(src: Mat, p: Params): Mat {
        val s = p.blurWorkSide.toDouble() / max(src.cols(), src.rows())
        val small = Mat()
        if (s < 1.0) {
            Imgproc.resize(src, small, Size(), s, s, Imgproc.INTER_AREA)
        } else {
            src.copyTo(small)
        }
        Imgproc.GaussianBlur(small, small, Size(0.0, 0.0), p.blurSigma)
        val out = Mat()
        Imgproc.resize(small, out, src.size(), 0.0, 0.0, Imgproc.INTER_LINEAR)
        small.release()
        return out
    }
}
