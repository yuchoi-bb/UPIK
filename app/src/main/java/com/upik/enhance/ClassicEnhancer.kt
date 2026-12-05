package com.upik.enhance

import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/**
 * 1단계: 딥러닝 없이 OpenCV로 하는 기본 보정.
 *
 * 순서: 화이트밸런스 → 노이즈 제거 → CLAHE(밝기 대비) → 언샤프 마스크(선명도)
 * 노이즈를 먼저 줄여야 대비와 선명도를 올릴 때 노이즈가 같이 커지지 않는다.
 */
class ClassicEnhancer(private val params: Params = Params()) {

    data class Params(
        /** Gray World 자동 화이트밸런스 */
        val whiteBalance: Boolean = true,
        /** 0이면 노이즈 제거를 끈다. 양방향 필터의 색 차이 시그마 값. */
        val denoiseSigma: Double = 25.0,
        /** 0이면 CLAHE를 끈다. 값이 클수록 대비가 강해진다 (보통 1.5~3). */
        val claheClipLimit: Double = 2.0,
        val claheTileGrid: Int = 8,
        /** 0이면 샤프닝을 끈다. 0.3~1.0 정도를 권장. */
        val sharpenAmount: Double = 0.6,
        val sharpenSigma: Double = 1.2,
    )

    fun enhance(src: Bitmap): Bitmap {
        val rgba = Mat()
        Utils.bitmapToMat(src.ensureArgb8888(), rgba)
        var rgb = Mat()
        Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)
        rgba.release()

        if (params.whiteBalance) grayWorld(rgb)
        if (params.denoiseSigma > 0) rgb = denoise(rgb)
        if (params.claheClipLimit > 0) clahe(rgb)
        if (params.sharpenAmount > 0) rgb = unsharp(rgb)

        val outRgba = Mat()
        Imgproc.cvtColor(rgb, outRgba, Imgproc.COLOR_RGB2RGBA)
        rgb.release()
        val out = Bitmap.createBitmap(outRgba.cols(), outRgba.rows(), Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(outRgba, out)
        outRgba.release()
        return out
    }

    /** 채널 평균이 같아지도록 R/G/B 게인을 맞춘다. */
    private fun grayWorld(rgb: Mat) {
        val mean = Core.mean(rgb)
        val gray = (mean.`val`[0] + mean.`val`[1] + mean.`val`[2]) / 3.0
        val gains = DoubleArray(3) { c -> if (mean.`val`[c] > 1.0) gray / mean.`val`[c] else 1.0 }
        Core.multiply(rgb, Scalar(gains[0], gains[1], gains[2]), rgb)
    }

    /**
     * 경계를 살리면서 노이즈를 줄인다.
     * 품질이 더 필요하면 Photo.fastNlMeansDenoisingColored로 바꿀 수 있지만 훨씬 느리다.
     */
    private fun denoise(rgb: Mat): Mat {
        val dst = Mat()
        Imgproc.bilateralFilter(rgb, dst, 7, params.denoiseSigma, params.denoiseSigma / 4.0)
        rgb.release()
        return dst
    }

    /** 색이 틀어지지 않도록 Lab 색공간의 밝기(L) 채널에만 CLAHE를 적용한다. */
    private fun clahe(rgb: Mat) {
        val lab = Mat()
        Imgproc.cvtColor(rgb, lab, Imgproc.COLOR_RGB2Lab)
        val channels = ArrayList<Mat>(3)
        Core.split(lab, channels)
        val clahe = Imgproc.createCLAHE(
            params.claheClipLimit,
            Size(params.claheTileGrid.toDouble(), params.claheTileGrid.toDouble()),
        )
        clahe.apply(channels[0], channels[0])
        Core.merge(channels, lab)
        Imgproc.cvtColor(lab, rgb, Imgproc.COLOR_Lab2RGB)
        channels.forEach { it.release() }
        lab.release()
    }

    /** out = src*(1+amount) - blur*amount */
    private fun unsharp(rgb: Mat): Mat {
        val blur = Mat()
        Imgproc.GaussianBlur(rgb, blur, Size(0.0, 0.0), params.sharpenSigma)
        val dst = Mat()
        Core.addWeighted(rgb, 1.0 + params.sharpenAmount, blur, -params.sharpenAmount, 0.0, dst)
        blur.release()
        rgb.release()
        return dst
    }
}

/** OpenCV의 Utils.bitmapToMat은 ARGB_8888(또는 RGB_565)만 받는다. */
internal fun Bitmap.ensureArgb8888(): Bitmap =
    if (config == Bitmap.Config.ARGB_8888) this else copy(Bitmap.Config.ARGB_8888, false)
