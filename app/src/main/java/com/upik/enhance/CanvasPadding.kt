package com.upik.enhance

import kotlin.math.roundToLong

/**
 * 원본을 자르지 않고 목표 비율(ratioW:ratioH)에 맞추려면 각 방향에 몇 픽셀을 덧붙여야 하는지 계산한다.
 * - 원본이 목표보다 가로로 길면 위·아래에 덧붙인다.
 * - 원본이 목표보다 세로로 길면 좌·우에 덧붙인다.
 * 남는 1픽셀은 아래쪽 또는 오른쪽에 붙인다.
 */
data class CanvasPadding(val top: Int, val bottom: Int, val left: Int, val right: Int) {
    val isZero: Boolean get() = top == 0 && bottom == 0 && left == 0 && right == 0
    val isVertical: Boolean get() = top + bottom > 0

    companion object {
        fun compute(width: Int, height: Int, ratioW: Int, ratioH: Int): CanvasPadding {
            require(width > 0 && height > 0 && ratioW > 0 && ratioH > 0)
            // width/height 와 ratioW/ratioH 비교 (정수 곱으로 비교해서 오차 없음)
            val lhs = width.toLong() * ratioH
            val rhs = height.toLong() * ratioW
            return when {
                lhs > rhs -> { // 가로가 더 김 → 세로를 늘림
                    val newH = (width.toDouble() * ratioH / ratioW).roundToLong().toInt()
                    val total = (newH - height).coerceAtLeast(0)
                    CanvasPadding(total / 2, total - total / 2, 0, 0)
                }
                lhs < rhs -> { // 세로가 더 김 → 가로를 늘림
                    val newW = (height.toDouble() * ratioW / ratioH).roundToLong().toInt()
                    val total = (newW - width).coerceAtLeast(0)
                    CanvasPadding(0, 0, total / 2, total - total / 2)
                }
                else -> CanvasPadding(0, 0, 0, 0)
            }
        }
    }
}
