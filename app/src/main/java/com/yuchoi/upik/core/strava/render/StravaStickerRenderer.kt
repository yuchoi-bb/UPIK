package com.yuchoi.upik.core.strava.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import com.yuchoi.upik.core.strava.GraphMath
import com.yuchoi.upik.core.strava.LatLng
import com.yuchoi.upik.core.strava.Series
import com.yuchoi.upik.core.strava.StickerColor
import com.yuchoi.upik.core.strava.StravaOrange
import kotlin.math.ceil
import kotlin.math.max

/**
 * Draws Strava stickers as transparent bitmaps. They are rendered large (≈1200px wide)
 * so they stay sharp when scaled up on a full-resolution photo.
 */
object StravaStickerRenderer {

    private val LABEL_FACE: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val VALUE_FACE: Typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    private val CAPTION_FACE: Typeface = Typeface.create("sans-serif", Typeface.BOLD)

    /** Numbers sticker: one column per item, small label above a large value. */
    fun stats(items: List<Pair<String, String>>, color: StickerColor): Bitmap {
        require(items.isNotEmpty()) { "no stats" }
        val label = textPaint(color, 46f, LABEL_FACE, alpha = 215)
        val value = textPaint(color, 112f, VALUE_FACE, alpha = 255)
        val pad = 28f
        val gap = 84f
        val lm = label.fontMetrics
        val vm = value.fontMetrics
        val labelHeight = lm.descent - lm.ascent
        val valueHeight = vm.descent - vm.ascent
        val widths = items.map { (l, v) -> max(label.measureText(l), value.measureText(v)) }
        val width = ceil(widths.sum() + gap * (items.size - 1) + pad * 2).toInt()
        val height = ceil(pad * 2 + labelHeight + 6f + valueHeight).toInt()
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        var x = pad
        items.forEachIndexed { i, (l, v) ->
            canvas.drawText(l, x, pad - lm.ascent, label)
            canvas.drawText(v, x, pad + labelHeight + 6f - vm.ascent, value)
            x += widths[i] + gap
        }
        return bitmap
    }

    /** Area graph (elevation / heart rate) with an optional caption above it. */
    fun graph(
        series: Series,
        caption: String?,
        color: StickerColor,
        width: Int = 1200,
        height: Int = 440,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val pad = 20f
        var top = pad
        if (caption != null) {
            val paint = textPaint(color, 50f, CAPTION_FACE, alpha = 255)
            val fm = paint.fontMetrics
            canvas.drawText(caption, pad, top - fm.ascent, paint)
            top += (fm.descent - fm.ascent) + 18f
        }
        val bottom = height - pad
        val pts = GraphMath.toPoints(series.xs, series.ys, pad, top, width - 2 * pad, bottom - top)
        if (pts.size < 4) return bitmap

        val line = Path().apply {
            moveTo(pts[0], pts[1])
            var i = 2
            while (i < pts.size) {
                lineTo(pts[i], pts[i + 1])
                i += 2
            }
        }
        val area = Path(line).apply {
            lineTo(pts[pts.size - 2], bottom)
            lineTo(pts[0], bottom)
            close()
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(
                0f, top, 0f, bottom,
                withAlpha(color.argb, 120), withAlpha(color.argb, 10),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawPath(area, fill)
        canvas.drawPath(line, strokePaint(color, 8f))
        return bitmap
    }

    /**
     * Elevation (filled area) and heart rate (line) on one shared distance axis, each with
     * its own vertical scale, under a single caption.
     */
    fun combinedGraph(
        elevation: Series,
        heartrate: Series,
        elevationCaption: String?,
        heartrateCaption: String?,
        color: StickerColor,
        width: Int = 1200,
        height: Int = 480,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val pad = 20f
        var top = pad
        if (elevationCaption != null || heartrateCaption != null) {
            top += drawLegend(canvas, color, pad, top, width - 2 * pad, elevationCaption, heartrateCaption) + 18f
        }
        val bottom = height - pad
        val range = GraphMath.sharedRange(elevation, heartrate)
        val areaPts = GraphMath.toPoints(elevation.xs, elevation.ys, pad, top, width - 2 * pad, bottom - top, xRange = range)
        val linePts = GraphMath.toPoints(
            heartrate.xs, heartrate.ys, pad, top, width - 2 * pad, bottom - top,
            padFraction = 0.12, xRange = range,
        )
        if (areaPts.size >= 4) {
            val outline = polyline(areaPts)
            val area = Path(outline).apply {
                lineTo(areaPts[areaPts.size - 2], bottom)
                lineTo(areaPts[0], bottom)
                close()
            }
            val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                shader = LinearGradient(
                    0f, top, 0f, bottom,
                    withAlpha(color.argb, 105), withAlpha(color.argb, 8),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawPath(area, fill)
            canvas.drawPath(outline, strokePaint(color, 3f).apply { alpha = 150 })
        }
        if (linePts.size >= 4) canvas.drawPath(polyline(linePts), strokePaint(color, 8f))
        return bitmap
    }

    /**
     * One-line legend: [filled swatch] elevation text, [line swatch] heart-rate text.
     * Shrinks the text to fit [maxWidth]. Returns the height used.
     */
    private fun drawLegend(
        canvas: Canvas,
        color: StickerColor,
        left: Float,
        top: Float,
        maxWidth: Float,
        elevationText: String?,
        heartrateText: String?,
    ): Float {
        var size = 46f
        val paint = textPaint(color, size, CAPTION_FACE, alpha = 255)
        val swatch = 0.9f
        val gap = 0.35f
        val between = 1.2f
        fun totalWidth(): Float {
            var w = 0f
            elevationText?.let { w += size * (swatch + gap) + paint.measureText(it) }
            heartrateText?.let {
                if (w > 0f) w += size * between
                w += size * (swatch + gap) + paint.measureText(it)
            }
            return w
        }
        while (size > 26f && totalWidth() > maxWidth) {
            size -= 2f
            paint.textSize = size
        }
        val fm = paint.fontMetrics
        val lineHeight = fm.descent - fm.ascent
        val baseline = top - fm.ascent
        val midY = top + lineHeight / 2f
        var x = left
        elevationText?.let { text ->
            val s = size * swatch
            val box = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                this.color = withAlpha(color.argb, 150)
                applyShadow(this, color)
            }
            canvas.drawRoundRect(x, midY - s / 2f, x + s, midY + s / 2f, s * 0.2f, s * 0.2f, box)
            x += size * (swatch + gap)
            canvas.drawText(text, x, baseline, paint)
            x += paint.measureText(text) + size * between
        }
        heartrateText?.let { text ->
            val s = size * swatch
            canvas.drawLine(x, midY, x + s, midY, strokePaint(color, 8f))
            x += size * (swatch + gap)
            canvas.drawText(text, x, baseline, paint)
        }
        return lineHeight
    }

    private fun polyline(pts: FloatArray) = Path().apply {
        moveTo(pts[0], pts[1])
        var i = 2
        while (i < pts.size) {
            lineTo(pts[i], pts[i + 1])
            i += 2
        }
    }

    /**
     * Route outline (north up) in Strava orange, whatever colour the other stickers use,
     * with a filled start dot and a ring at the finish.
     */
    fun route(points: List<LatLng>, maxSize: Int = 1000): Bitmap {
        val stroke = 14f
        val projection = GraphMath.projectRoute(GraphMath.simplify(points, 3000), maxSize, stroke * 2)
        val c = projection.coords
        val bitmap = Bitmap.createBitmap(projection.width, projection.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val path = Path().apply {
            moveTo(c[0], c[1])
            var i = 2
            while (i < c.size) {
                lineTo(c[i], c[i + 1])
                i += 2
            }
        }
        canvas.drawPath(path, routePaint(stroke))
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = StravaOrange.ARGB
            setShadowLayer(8f, 0f, 2f, StravaOrange.SHADOW_ARGB)
        }
        canvas.drawCircle(c[0], c[1], stroke * 0.95f, dot)
        canvas.drawCircle(c[c.size - 2], c[c.size - 1], stroke * 0.95f, routePaint(stroke * 0.5f))
        return bitmap
    }

    private fun routePaint(width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = width
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        color = StravaOrange.ARGB
        setShadowLayer(8f, 0f, 2f, StravaOrange.SHADOW_ARGB)
    }

    private fun textPaint(color: StickerColor, size: Float, face: Typeface, alpha: Int) =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.color = withAlpha(color.argb, alpha)
            textSize = size
            typeface = face
            applyShadow(this, color)
        }

    private fun strokePaint(color: StickerColor, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = width
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        this.color = color.argb
        applyShadow(this, color)
    }

    /** A soft shadow keeps white stickers readable on bright photos. */
    private fun applyShadow(paint: Paint, color: StickerColor) {
        if ((color.shadowArgb ushr 24) != 0) paint.setShadowLayer(8f, 0f, 2f, color.shadowArgb)
    }

    private fun withAlpha(argb: Int, alpha: Int): Int = (argb and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)
}
