package com.yuchoi.upik.core.strava.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import com.yuchoi.upik.core.strava.GraphMath
import com.yuchoi.upik.core.strava.HeartZones
import com.yuchoi.upik.core.strava.LatLng
import com.yuchoi.upik.core.strava.ElasticStats
import com.yuchoi.upik.core.strava.Series
import com.yuchoi.upik.core.strava.StatValue
import com.yuchoi.upik.core.strava.StatsContent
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

    /**
     * Numbers sticker: one column per item, small label above a large value. With [width]
     * the columns are spread edge to edge over that many pixels (shrinking the text only if
     * they don't fit); without it they sit at a fixed gap. [scale] multiplies the text size.
     */
    fun stats(items: List<StatValue>, color: StickerColor, width: Int? = null, scale: Float = 1f): Bitmap {
        require(items.isNotEmpty()) { "no stats" }
        val label = textPaint(color, 46f * scale, LABEL_FACE, alpha = 215)
        val value = textPaint(color, 112f * scale, VALUE_FACE, alpha = 255)
        var s = scale
        fun text(item: StatValue) = if (item.unit.isEmpty()) item.value else "${item.value} ${item.unit}"
        fun columns() = items.map { max(label.measureText(it.label), value.measureText(text(it))) }
        val n = items.size
        if (width != null) {
            while (s > 0.2f && columns().sum() + 24f * s * (n - 1) + 56f * s > width) {
                s *= 0.95f
                label.textSize = 46f * s
                value.textSize = 112f * s
            }
        }
        val pad = 28f * s
        val cols = columns()
        val canvasWidth = width ?: ceil(cols.sum() + 84f * s * (n - 1) + pad * 2).toInt()
        val gap = if (n < 2) 0f else (canvasWidth - pad * 2 - cols.sum()) / (n - 1)
        val lm = label.fontMetrics
        val vm = value.fontMetrics
        val labelHeight = lm.descent - lm.ascent
        val valueHeight = vm.descent - vm.ascent
        val height = ceil(pad * 2 + labelHeight + 6f * s + valueHeight).toInt()
        val bitmap = Bitmap.createBitmap(canvasWidth, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        // A single item is centred; several are spread from edge to edge.
        var x = if (n == 1) (canvasWidth - cols[0]) / 2f else pad
        items.forEachIndexed { i, item ->
            canvas.drawText(item.label, x, pad - lm.ascent, label)
            canvas.drawText(text(item), x, pad + labelHeight + 6f * s - vm.ascent, value)
            x += cols[i] + gap
        }
        return bitmap
    }

    /** A stats sticker laid out for [width] (fraction of the visible width). */
    fun elasticStats(content: StatsContent, width: Float): Bitmap {
        val canvas = ElasticStats.canvasWidth(content.card, width)
        val scale = ElasticStats.textScale(content.card, width)
        return if (content.card) {
            statsRow(content.items, content.color, canvas, scale)
        } else {
            stats(content.items, content.color, canvas, scale)
        }
    }

    /**
     * Area graph (elevation / heart rate / pace) with an optional caption above it. With
     * [yRange] the series is drawn on that fixed scale (values outside stay on the frame).
     */
    fun graph(
        series: Series,
        caption: String?,
        color: StickerColor,
        width: Int = 1200,
        height: Int = 440,
        yRange: ClosedFloatingPointRange<Double>? = null,
        heartZones: Boolean = false,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val pad = 20f
        val range = yRange ?: if (heartZones) HeartZones.range(series.ys, 0.08) else null
        var top = pad
        if (caption != null) {
            val paint = textPaint(color, 50f, CAPTION_FACE, alpha = 255)
            val fm = paint.fontMetrics
            canvas.drawText(caption, pad, top - fm.ascent, paint)
            top += (fm.descent - fm.ascent) + 18f
        }
        val bottom = height - pad
        val pts = GraphMath.toPoints(series.xs, series.ys, pad, top, width - 2 * pad, bottom - top, yRange = range)
        if (pts.size < 4) return bitmap
        clampY(pts, top, bottom)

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
        if (heartZones && range != null) {
            // Coloured by value: red from 170 bpm.
            val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                shader = zoneShader(range, top, bottom, alpha = 80)
            }
            canvas.drawPath(area, fill)
            canvas.drawPath(line, zonePaint(range, top, bottom, 6f, color))
            return bitmap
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
        canvas.drawPath(line, strokePaint(color, 6f))
        return bitmap
    }

    /** Vertical gradient in heart-rate zone colours for a plot showing [range] bpm. */
    private fun zoneShader(range: ClosedFloatingPointRange<Double>, top: Float, bottom: Float, alpha: Int = 255): Shader {
        val (colors, positions) = HeartZones.gradient(range.start, range.endInclusive)
        val c = if (alpha >= 255) colors else IntArray(colors.size) { withAlpha(colors[it], alpha) }
        return LinearGradient(0f, top, 0f, bottom, c, positions, Shader.TileMode.CLAMP)
    }

    /** Line paint coloured by heart rate (see [HeartZones]). */
    private fun zonePaint(range: ClosedFloatingPointRange<Double>, top: Float, bottom: Float, width: Float, color: StickerColor) =
        strokePaint(color, width).apply { shader = zoneShader(range, top, bottom) }

    // ------------------------------------------------------------ resizable graphs
    // Text is drawn at a fixed pixel size, so a graph rendered at a bigger size has a bigger
    // plot area but the same text size. The minimum sizes keep the text inside the sticker.

    private const val MIN_PLOT = 60f

    fun graphContent(
        series: Series,
        caption: String?,
        color: StickerColor,
        yRange: ClosedFloatingPointRange<Double>? = null,
        heartZones: Boolean = false,
    ): GraphContent {
        val pad = 20f
        var minW = 240f
        var minH = pad * 2 + MIN_PLOT
        if (caption != null) {
            val paint = textPaint(color, 50f, CAPTION_FACE, alpha = 255)
            val fm = paint.fontMetrics
            minW = max(minW, paint.measureText(caption) + pad * 2)
            minH += fm.descent - fm.ascent + 18f
        }
        return GraphContent(
            render = { w, h -> graph(series, caption, color, w, h, yRange, heartZones) },
            minWidthPx = ceil(minW).toInt(),
            minHeightPx = ceil(minH).toInt(),
        )
    }

    fun combinedContent(
        elevation: Series,
        heartrate: Series,
        elevationCaption: String?,
        heartrateCaption: String?,
        color: StickerColor,
        elevationRange: ClosedFloatingPointRange<Double>? = null,
    ): GraphContent {
        val pad = 20f
        var minH = pad * 2 + MIN_PLOT
        if (elevationCaption != null || heartrateCaption != null) {
            // The legend shrinks to fit the width, so only its full height matters here.
            val fm = textPaint(color, 46f, CAPTION_FACE, alpha = 255).fontMetrics
            minH += fm.descent - fm.ascent + 18f
        }
        return GraphContent(
            render = { w, h ->
                combinedGraph(elevation, heartrate, elevationCaption, heartrateCaption, color, w, h, elevationRange)
            },
            minWidthPx = 480,
            minHeightPx = ceil(minH).toInt(),
        )
    }

    fun axisContent(
        series: Series,
        name: String,
        topLabel: String,
        bottomLabel: String,
        yRange: ClosedFloatingPointRange<Double>,
        color: StickerColor,
    ): GraphContent {
        val pad = 12f
        val nameText = textPaint(color, 34f, CAPTION_FACE, alpha = 255)
        val valueText = textPaint(color, 34f, LABEL_FACE, alpha = 235)
        val fm = valueText.fontMetrics
        val labelHeight = fm.descent - fm.ascent
        val labelsWidth = valueText.measureText(topLabel) + 14f + nameText.measureText(name)
        val minW = max(260f, max(labelsWidth, valueText.measureText(bottomLabel)) + pad * 2 + 2f)
        val minH = 2 * (pad + labelHeight + 14f) + MIN_PLOT
        return GraphContent(
            render = { w, h -> axisGraph(series, name, topLabel, bottomLabel, yRange, color, w, h) },
            minWidthPx = ceil(minW).toInt(),
            minHeightPx = ceil(minH).toInt(),
        )
    }

    /** Keeps the y of x,y pairs inside [top]..[bottom]. */
    private fun clampY(pts: FloatArray, top: Float, bottom: Float) {
        var i = 1
        while (i < pts.size) {
            pts[i] = pts[i].coerceIn(top, bottom)
            i += 2
        }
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
        elevationRange: ClosedFloatingPointRange<Double>? = null,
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
        val areaPts = GraphMath.toPoints(
            elevation.xs, elevation.ys, pad, top, width - 2 * pad, bottom - top,
            xRange = range, yRange = elevationRange,
        )
        val hrRange = HeartZones.range(heartrate.ys)
        val linePts = GraphMath.toPoints(
            heartrate.xs, heartrate.ys, pad, top, width - 2 * pad, bottom - top,
            xRange = range, yRange = hrRange,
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
        if (linePts.size >= 4) canvas.drawPath(polyline(linePts), zonePaint(hrRange, top, bottom, 6f, color))
        return bitmap
    }

    // ------------------------------------------------------------ pace + heart rate

    /** Pace area colour: violet, apart from every heart-rate colour. */
    private const val PACE_ARGB = 0xFFB388FF.toInt()
    private const val LEGEND_SIZE = 40f
    private const val LEGEND_MIN_SIZE = 26f
    private const val LEGEND_LINE_GAP = 8f

    fun paceHeartContent(
        pace: Series,
        paceRange: ClosedFloatingPointRange<Double>,
        heartrate: Series,
        paceCaption: String?,
        heartrateCaption: String?,
        color: StickerColor,
    ): GraphContent {
        val pad = 20f
        var minH = pad * 2 + MIN_PLOT
        val lines = listOfNotNull(paceCaption, heartrateCaption).size
        if (lines > 0) {
            // Room for the legend on two lines (used when one line doesn't fit).
            val fm = textPaint(color, LEGEND_SIZE, CAPTION_FACE, alpha = 255).fontMetrics
            minH += lines * (fm.descent - fm.ascent) + (lines - 1) * LEGEND_LINE_GAP + 18f
        }
        return GraphContent(
            render = { w, h -> paceHeartGraph(pace, paceRange, heartrate, paceCaption, heartrateCaption, color, w, h) },
            minWidthPx = 480,
            minHeightPx = ceil(minH).toInt(),
        )
    }

    /**
     * Pace (violet area, faster = higher) and heart rate (line coloured by zone, red from
     * 170 bpm) on one time axis, each on its own scale. The two captions sit above the plot,
     * side by side when they fit, else one under the other, so they never overlap.
     */
    fun paceHeartGraph(
        pace: Series,
        paceRange: ClosedFloatingPointRange<Double>,
        heartrate: Series,
        paceCaption: String?,
        heartrateCaption: String?,
        color: StickerColor,
        width: Int = 1200,
        height: Int = 480,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val pad = 20f
        val hrRange = HeartZones.range(heartrate.ys)
        var top = pad
        if (paceCaption != null || heartrateCaption != null) {
            top += drawPaceHeartLegend(canvas, color, pad, top, width - 2 * pad, paceCaption, heartrateCaption) + 18f
        }
        val bottom = height - pad
        if (bottom - top < 8f) return bitmap
        val xRange = GraphMath.sharedRange(pace, heartrate)
        val areaPts = GraphMath.toPoints(
            pace.xs, pace.ys, pad, top, width - 2 * pad, bottom - top, xRange = xRange, yRange = paceRange,
        )
        val linePts = GraphMath.toPoints(
            heartrate.xs, heartrate.ys, pad, top, width - 2 * pad, bottom - top, xRange = xRange, yRange = hrRange,
        )
        if (areaPts.size >= 4) {
            clampY(areaPts, top, bottom)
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
                    withAlpha(PACE_ARGB, 150), withAlpha(PACE_ARGB, 20),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawPath(area, fill)
            canvas.drawPath(outline, strokePaint(color, 3f).apply { this.color = withAlpha(PACE_ARGB, 220) })
        }
        if (linePts.size >= 4) canvas.drawPath(polyline(linePts), zonePaint(hrRange, top, bottom, 6f, color))
        return bitmap
    }

    /**
     * Legend for the pace + heart-rate graph: [violet box] pace text, [zone-coloured line]
     * heart-rate text. One line when both fit at a readable size, otherwise two lines.
     * Returns the height used.
     */
    private fun drawPaceHeartLegend(
        canvas: Canvas,
        color: StickerColor,
        left: Float,
        top: Float,
        maxWidth: Float,
        paceText: String?,
        heartrateText: String?,
    ): Float {
        val paint = textPaint(color, LEGEND_SIZE, CAPTION_FACE, alpha = 255)
        val swatch = 0.9f
        val gap = 0.35f
        val between = 1.2f
        val entries = listOfNotNull(paceText?.let { true to it }, heartrateText?.let { false to it })
        fun entryWidth(text: String) = paint.textSize * (swatch + gap) + paint.measureText(text)
        fun oneLineWidth() = entries.sumOf { entryWidth(it.second).toDouble() }.toFloat() +
            paint.textSize * between * (entries.size - 1)
        val oneLine = entries.size < 2 || oneLineWidth() <= maxWidth
        if (oneLine) {
            while (paint.textSize > LEGEND_MIN_SIZE && oneLineWidth() > maxWidth) paint.textSize -= 2f
        } else {
            while (paint.textSize > LEGEND_MIN_SIZE && entries.maxOf { entryWidth(it.second) } > maxWidth) paint.textSize -= 2f
        }
        val size = paint.textSize
        val fm = paint.fontMetrics
        val lineHeight = fm.descent - fm.ascent
        var x = left
        var y = top
        entries.forEachIndexed { i, (isPace, text) ->
            if (i > 0) {
                if (oneLine) {
                    x += size * between
                } else {
                    x = left
                    y += lineHeight + LEGEND_LINE_GAP
                }
            }
            val midY = y + lineHeight / 2f
            val s = size * swatch
            if (isPace) {
                val box = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    this.color = withAlpha(PACE_ARGB, 200)
                    applyShadow(this, color)
                }
                canvas.drawRoundRect(x, midY - s / 2f, x + s, midY + s / 2f, s * 0.2f, s * 0.2f, box)
            } else {
                // Short line running through the zone colours, low to high.
                val line = strokePaint(color, 8f).apply {
                    shader = LinearGradient(
                        x, 0f, x + s, 0f,
                        intArrayOf(HeartZones.colorAt(130.0), HeartZones.colorAt(160.0), HeartZones.colorAt(HeartZones.RED_FROM)),
                        null, Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawLine(x, midY, x + s, midY, line)
            }
            x += size * (swatch + gap)
            canvas.drawText(text, x, y - fm.ascent, paint)
            x += paint.measureText(text)
        }
        return if (oneLine) lineHeight else y - top + lineHeight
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

    // ------------------------------------------------------------------ card look

    /**
     * Activity name centred on a wide transparent strip, so the text size stays the same
     * whatever the name's length (long names shrink a little, then get "…").
     */
    fun title(text: String, color: StickerColor, width: Int = 1200): Bitmap {
        val pad = 18f
        val paint = textPaint(color, 54f, CAPTION_FACE, alpha = 255).apply { textAlign = Paint.Align.CENTER }
        val maxWidth = width - pad * 2
        while (paint.textSize > 36f && paint.measureText(text) > maxWidth) paint.textSize -= 2f
        val shown = ellipsize(text, paint, maxWidth)
        val fm = paint.fontMetrics
        val bitmap = Bitmap.createBitmap(width, ceil(pad * 2 + fm.descent - fm.ascent).toInt(), Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawText(shown, width / 2f, pad - fm.ascent, paint)
        return bitmap
    }

    /** Two right-aligned lines (sport type, date); the text ends at the sticker's right edge. */
    fun info(primary: String, secondary: String?, color: StickerColor, width: Int = 800): Bitmap {
        val pad = 18f
        val first = textPaint(color, 45f, CAPTION_FACE, alpha = 255).apply { textAlign = Paint.Align.RIGHT }
        val second = textPaint(color, 42f, LABEL_FACE, alpha = 235).apply { textAlign = Paint.Align.RIGHT }
        val maxWidth = width - pad * 2
        val line1 = ellipsize(primary, first, maxWidth)
        val line2 = secondary?.let { ellipsize(it, second, maxWidth) }
        val f1 = first.fontMetrics
        val f2 = second.fontMetrics
        val h1 = f1.descent - f1.ascent
        val gap = 12f
        val h2 = if (line2 != null) gap + f2.descent - f2.ascent else 0f
        val bitmap = Bitmap.createBitmap(width, ceil(pad * 2 + h1 + h2).toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val right = width - pad
        canvas.drawText(line1, right, pad - f1.ascent, first)
        if (line2 != null) canvas.drawText(line2, right, pad + h1 + gap - f2.ascent, second)
        return bitmap
    }

    /**
     * Wide graph in the card look: area fading downwards, a scale with ticks on the right,
     * "[name] [topLabel]" above it and [bottomLabel] below it. [series] is in display
     * orientation (larger = higher) and is drawn within [yRange].
     */
    fun axisGraph(
        series: Series,
        name: String,
        topLabel: String,
        bottomLabel: String,
        yRange: ClosedFloatingPointRange<Double>,
        color: StickerColor,
        width: Int = 1400,
        height: Int = 400,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val pad = 12f
        val nameText = textPaint(color, 34f, CAPTION_FACE, alpha = 255).apply { textAlign = Paint.Align.RIGHT }
        val valueText = textPaint(color, 34f, LABEL_FACE, alpha = 235).apply { textAlign = Paint.Align.RIGHT }
        val fm = valueText.fontMetrics
        val labelHeight = fm.descent - fm.ascent
        val axisX = width - pad - 2f
        val top = pad + labelHeight + 14f
        val bottom = height - pad - labelHeight - 14f

        canvas.drawText(topLabel, axisX, pad - fm.ascent, valueText)
        canvas.drawText(name, axisX - valueText.measureText(topLabel) - 14f, pad - fm.ascent, nameText)
        canvas.drawText(bottomLabel, axisX, bottom + 14f - fm.ascent, valueText)

        // Scale on the right with four ticks.
        val scale = strokePaint(color, 3f)
        canvas.drawLine(axisX, top, axisX, bottom, scale)
        for (i in 0..3) {
            val y = top + (bottom - top) * i / 3f
            canvas.drawLine(axisX - 16f, y, axisX, y, scale)
        }

        val areaRight = axisX - 40f
        val pts = GraphMath.toPoints(series.xs, series.ys, pad, top, areaRight - pad, bottom - top, yRange = yRange)
        if (pts.size < 4) return bitmap
        // Values outside the scale (e.g. a long stop) stay on the frame.
        clampY(pts, top, bottom)
        val outline = polyline(pts)
        val area = Path(outline).apply {
            lineTo(pts[pts.size - 2], bottom)
            lineTo(pts[0], bottom)
            close()
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(
                0f, top, 0f, bottom,
                withAlpha(color.argb, 235), withAlpha(color.argb, 25),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawPath(area, fill)
        canvas.drawPath(outline, strokePaint(color, 3f))
        return bitmap
    }

    /**
     * Full-width stats row in the card look: big value with a smaller unit, label below.
     * The first column is left-aligned, the last right-aligned, the others centred.
     */
    fun statsRow(items: List<StatValue>, color: StickerColor, width: Int = 1400, scale: Float = 1f): Bitmap {
        require(items.isNotEmpty()) { "no stats" }
        val pad = 14f * scale
        val value = textPaint(color, 52f * scale, CAPTION_FACE, alpha = 255)
        val unit = textPaint(color, 36f * scale, LABEL_FACE, alpha = 235)
        val label = textPaint(color, 36f * scale, LABEL_FACE, alpha = 225)
        val unitGap = 10f * scale
        val minGap = 48f * scale
        val inner = width - pad * 2
        fun valueWidth(s: StatValue): Float =
            value.measureText(s.value) + if (s.unit.isEmpty()) 0f else unitGap + unit.measureText(s.unit)
        fun needed(): Float = items.map { max(valueWidth(it), label.measureText(it.label)) }.sum() + minGap * (items.size - 1)
        // Shrink everything together if the columns would touch.
        while (value.textSize > 12f && needed() > inner) {
            value.textSize *= 0.94f
            unit.textSize *= 0.94f
            label.textSize *= 0.94f
        }
        val vf = value.fontMetrics
        val lf = label.fontMetrics
        val valueHeight = vf.descent - vf.ascent
        val gap = 4f * scale
        val height = ceil(pad * 2 + valueHeight + gap + lf.descent - lf.ascent).toInt()
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val valueBaseline = pad - vf.ascent
        val labelBaseline = pad + valueHeight + gap - lf.ascent
        val n = items.size
        items.forEachIndexed { i, s ->
            // 0 = block starts at x, 0.5 = centred on x, 1 = ends at x.
            val anchor = when {
                n == 1 -> 0.5f
                i == 0 -> 0f
                i == n - 1 -> 1f
                else -> 0.5f
            }
            val x = pad + if (n == 1) inner / 2f else inner * i / (n - 1)
            val vx = x - valueWidth(s) * anchor
            canvas.drawText(s.value, vx, valueBaseline, value)
            if (s.unit.isNotEmpty()) {
                canvas.drawText(s.unit, vx + value.measureText(s.value) + unitGap, valueBaseline, unit)
            }
            canvas.drawText(s.label, x - label.measureText(s.label) * anchor, labelBaseline, label)
        }
        return bitmap
    }

    private fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        val dots = "…"
        val dotsWidth = paint.measureText(dots)
        var end = text.length
        while (end > 1 && paint.measureText(text, 0, end) + dotsWidth > maxWidth) end--
        if (end > 1 && Character.isHighSurrogate(text[end - 1])) end--
        return text.substring(0, end).trimEnd() + dots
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
