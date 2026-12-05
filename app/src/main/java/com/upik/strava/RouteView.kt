package com.upik.strava

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.min

/** summary_polyline을 경로 모양으로 그린다 (지도 없이 선만). */
class RouteView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFC4C02.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 3f * resources.displayMetrics.density
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private var points: List<Pair<Double, Double>> = emptyList()
    private val path = Path()

    fun setPolyline(encoded: String?) {
        points = encoded?.let(Polyline::decode).orEmpty()
        visibility = if (points.size >= 2) VISIBLE else GONE
        requestLayout()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (points.size < 2) return
        // 위도에 따라 경도 1도의 실제 길이가 짧아지므로 보정한다.
        val k = cos(Math.toRadians(points.sumOf { it.first } / points.size))
        val xs = points.map { it.second * k }
        val ys = points.map { -it.first }
        val minX = xs.min(); val maxX = xs.max()
        val minY = ys.min(); val maxY = ys.max()
        val pad = paint.strokeWidth * 2
        val w = width - 2 * pad
        val h = height - 2 * pad
        val spanX = (maxX - minX).coerceAtLeast(1e-9)
        val spanY = (maxY - minY).coerceAtLeast(1e-9)
        val s = min(w / spanX, h / spanY)
        val ox = pad + (w - spanX * s) / 2
        val oy = pad + (h - spanY * s) / 2

        path.reset()
        xs.indices.forEach { i ->
            val x = (ox + (xs[i] - minX) * s).toFloat()
            val y = (oy + (ys[i] - minY) * s).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        canvas.drawPath(path, paint)
    }
}
