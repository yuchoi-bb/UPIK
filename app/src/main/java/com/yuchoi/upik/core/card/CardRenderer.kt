package com.yuchoi.upik.core.card

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.yuchoi.upik.core.strava.ActivityStreams
import com.yuchoi.upik.core.strava.GraphMath
import com.yuchoi.upik.core.strava.SportKind
import com.yuchoi.upik.core.strava.StickerColor
import com.yuchoi.upik.core.strava.StravaActivity
import com.yuchoi.upik.core.strava.StravaFormat
import com.yuchoi.upik.core.strava.render.StravaStickerBuilder
import com.yuchoi.upik.core.strava.render.StravaStickerRenderer
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/** Output size: Instagram feed (4:5) or story (9:16). */
enum class CardFormat(val label: String, val width: Int, val height: Int) {
    FEED("피드 4:5", 1080, 1350),
    STORY("스토리 9:16", 1080, 1920),
}

enum class CardTheme(val label: String, val background: Int, val text: Int, val sub: Int, val line: Int) {
    DARK("다크", 0xFF0F0F11.toInt(), 0xFFFFFFFF.toInt(), 0xFFA1A1AA.toInt(), 0x1FFFFFFF),
    LIGHT("라이트", 0xFFF7F7F8.toInt(), 0xFF111111.toInt(), 0xFF5B5B63.toInt(), 0x14000000),
}

enum class CardPageKind { MAP, PHOTO, GRAPH, LAPS, DAY }

class CardPage(val kind: CardPageKind, val title: String, val bitmap: Bitmap)

/** Everything one set of cards is made from. */
class CardInput(
    val activity: StravaActivity,
    val streams: ActivityStreams?,
    val laps: List<Lap>,
    val lapTypes: List<LapType>,
    val photos: List<Bitmap>,
    val format: CardFormat,
    val theme: CardTheme,
    /** UPIK logos (black text / white text), drawn small as a watermark. */
    val logoBlack: Bitmap?,
    val logoWhite: Bitmap?,
    val showGraph: Boolean = true,
    val showLaps: Boolean = true,
    val showMap: Boolean = true,
    /** Map tiles for the map card (blocking); null = plain dark background. */
    val tiles: ((TileKey) -> Bitmap?)? = null,
    /** Credit line for the map tiles. */
    val mapAttribution: String? = null,
    /** "오늘 하루 운동": the day's activities (oldest first); [activity] is then the first one. */
    val day: List<StravaActivity>? = null,
)

/**
 * Draws the share cards for one activity: a page per photo (with a short summary), a pace +
 * heart-rate page and interval table pages. All pages share the format and theme.
 */
object CardRenderer {

    private val BOLD: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
    private val MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val VALUE: Typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)

    const val ACCENT = 0xFFE5202A.toInt()
    private const val MARGIN = 64f

    fun typeColor(type: LapType): Int = when (type) {
        LapType.WARMUP -> 0xFF4C6EF5.toInt()
        LapType.FAST -> ACCENT
        LapType.RECOVERY -> 0xFF2F9E44.toInt()
        LapType.COOLDOWN -> 0xFF868E96.toInt()
        LapType.RUN -> 0xFF495057.toInt()
    }

    fun render(input: CardInput): List<CardPage> = buildList {
        val day = input.day
        if (day != null) {
            input.photos.forEachIndexed { i, photo -> add(CardPage(CardPageKind.PHOTO, "사진 ${i + 1}", photoPage(input, photo))) }
            val pages = dayPages(input, day)
            pages.forEachIndexed { i, b ->
                add(CardPage(CardPageKind.DAY, if (pages.size > 1) "오늘 하루 운동 ${i + 1}/${pages.size}" else "오늘 하루 운동", b))
            }
            return@buildList
        }
        if (input.showMap) mapPage(input)?.let { add(CardPage(CardPageKind.MAP, "지도", it)) }
        input.photos.forEachIndexed { i, photo -> add(CardPage(CardPageKind.PHOTO, "사진 ${i + 1}", photoPage(input, photo))) }
        if (input.showGraph) graphPage(input)?.let { add(CardPage(CardPageKind.GRAPH, "페이스 · 심박", it)) }
        if (input.showLaps && input.laps.isNotEmpty()) {
            val pages = lapPages(input)
            pages.forEachIndexed { i, b ->
                add(CardPage(CardPageKind.LAPS, if (pages.size > 1) "랩 ${i + 1}/${pages.size}" else "랩", b))
            }
        }
    }

    // ------------------------------------------------------------------ photo

    private fun photoPage(input: CardInput, photo: Bitmap): Bitmap {
        val w = input.format.width
        val h = input.format.height
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(0xFF000000.toInt())
        // Fill the page, cropping the photo's overflow equally on both sides.
        val scale = max(w / photo.width.toFloat(), h / photo.height.toFloat())
        val m = Matrix().apply {
            postScale(scale, scale)
            postTranslate((w - photo.width * scale) / 2f, (h - photo.height * scale) / 2f)
        }
        c.drawBitmap(photo, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))

        val story = input.format == CardFormat.STORY
        // Stories keep clear of Instagram's own header and reply bar.
        val top = MARGIN + if (story) 120f else 0f
        val bottom = h - MARGIN - if (story) 200f else 0f
        val shade = Paint().apply {
            shader = LinearGradient(0f, h * 0.5f, 0f, h.toFloat(), 0x00000000, 0xD9000000.toInt(), Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, h * 0.5f, w.toFloat(), h.toFloat(), shade)
        input.logoWhite?.let { drawLogo(c, it, MARGIN, top, 200f, shadow = true) }

        val a = input.activity
        val day = input.day
        val white = 0xFFFFFFFF.toInt()
        val value = text(white, 80f, VALUE).apply { setShadowLayer(10f, 0f, 2f, 0x66000000) }
        val label = text(0xFFD4D4D8.toInt(), 30f, MEDIUM)
        val stats = if (day != null) dayStats(day) else summaryStats(a).take(3)
        val colW = (w - 2 * MARGIN) / stats.size
        val vf = value.fontMetrics
        val lf = label.fontMetrics
        val labelBase = bottom - lf.descent
        val valueBase = labelBase - (lf.descent - lf.ascent) - 6f - vf.descent
        stats.forEachIndexed { i, (l, v) ->
            val x = MARGIN + colW * i
            fitText(value, v, colW - 16f, 80f)
            c.drawText(v, x, valueBase, value)
            c.drawText(l, x, labelBase, label)
        }
        var y = valueBase + vf.ascent - 24f
        val sub = text(0xFFE4E4E7.toInt(), 32f, MEDIUM)
        val subText = if (day != null) daySubtitle(a) else subtitle(a)
        subText?.let {
            c.drawText(ellipsize(it, sub, w - 2 * MARGIN), MARGIN, y - sub.fontMetrics.descent, sub)
            y -= (sub.fontMetrics.descent - sub.fontMetrics.ascent) + 6f
        }
        val name = text(white, 50f, BOLD).apply { setShadowLayer(10f, 0f, 2f, 0x66000000) }
        val nameText = if (day != null) "오늘 하루 운동" else a.name
        if (nameText.isNotBlank()) c.drawText(ellipsize(nameText, name, w - 2 * MARGIN), MARGIN, y - name.fontMetrics.descent, name)
        return out
    }

    // ------------------------------------------------------------------ day

    private val DAY_DATE: java.time.format.DateTimeFormatter =
        java.time.format.DateTimeFormatter.ofPattern("yyyy/MM/dd (E)", Locale.KOREA)

    private fun daySubtitle(a: StravaActivity): String? = a.startLocal?.let { DAY_DATE.format(it) }

    /** Count, total time and total distance of the day. */
    private fun dayStats(day: List<StravaActivity>): List<Pair<String, String>> {
        val sec = day.sumOf { if (it.movingTimeSec > 0) it.movingTimeSec else it.elapsedTimeSec }
        val meters = day.filter { it.distanceMeters >= 10.0 }.sumOf { it.distanceMeters }
        return listOfNotNull(
            "운동" to "${day.size}개",
            "총 시간" to StravaFormat.duration(sec),
            if (meters > 0) "총 거리" to String.format(Locale.US, "%.1f km", meters / 1000.0) else null,
        )
    }

    private fun sportColor(sportType: String): Int = when (StravaFormat.kindOf(sportType)) {
        SportKind.FOOT -> com.yuchoi.upik.core.strava.StravaOrange.ARGB
        SportKind.RIDE -> 0xFF4C6EF5.toInt()
        SportKind.SWIM -> 0xFF15AABF.toInt()
        SportKind.OTHER -> 0xFF7950F2.toInt()
    }

    /**
     * "오늘 하루 운동": one block per activity — sport and name, then distance, time and the
     * measure that fits the sport (pace, speed, pace per 100 m) — with the day's totals.
     */
    private fun dayPages(input: CardInput, day: List<StravaActivity>): List<Bitmap> {
        val w = input.format.width
        val h = input.format.height
        val t = input.theme
        val story = input.format == CardFormat.STORY
        val top = MARGIN + if (story) 120f else 0f
        val bottom = h - MARGIN - if (story) 200f else 0f
        val blockH = if (story) 230f else 196f
        val footerH = 100f
        val title = "오늘 하루 운동"
        val sub = listOfNotNull(daySubtitle(input.activity), DaySummary.totals(day)).joinToString(" · ")
        val scratch = Canvas(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888))
        val listTop = header(scratch, input, top, title, sub, draw = false) + 40f
        val perPage = TablePages.rowsFitting(bottom - footerH - listTop, blockH)
        val ranges = TablePages.split(day.size, perPage)
        val inner = w - 2 * MARGIN
        val colW = inner / 3f

        return ranges.mapIndexed { pageIndex, range ->
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            c.drawColor(t.background)
            val pageSub = if (ranges.size > 1) "$sub · ${pageIndex + 1}/${ranges.size}" else sub
            var y = header(c, input, top, title, pageSub) + 40f
            val pill = text(0xFFFFFFFF.toInt(), 30f, BOLD)
            val name = text(t.sub, 32f, MEDIUM)
            val label = text(t.sub, 26f, MEDIUM)
            val value = text(t.text, 58f, VALUE)
            for (i in range) {
                val a = day[i]
                val row = DaySummary.row(a)
                // Divider above every block but the first.
                if (i != range.first) c.drawRect(MARGIN, y - 1f, w - MARGIN, y + 1f, Paint().apply { color = t.line or (0x30 shl 24) })
                val y0 = y + 22f
                // Sport pill + activity name.
                val pf = pill.fontMetrics
                val ph = (pf.descent - pf.ascent) + 14f
                val pw = pill.measureText(row.sport) + 36f
                c.drawRoundRect(RectF(MARGIN, y0, MARGIN + pw, y0 + ph), ph / 2f, ph / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = sportColor(a.sportType) })
                c.drawText(row.sport, MARGIN + 18f, y0 + ph / 2f + textMid(pill), pill)
                if (row.name.isNotBlank() && row.name != row.sport) {
                    val nx = MARGIN + pw + 20f
                    c.drawText(ellipsize(row.name, name, w - MARGIN - nx), nx, y0 + ph / 2f + textMid(name), name)
                }
                // Distance · time · pace (or speed).
                val ly = y0 + ph + 18f
                val cells = listOf("거리" to row.distance, "시간" to row.time, row.rateLabel to row.rate)
                cells.forEachIndexed { col, (l, v) ->
                    val x = MARGIN + colW * col
                    c.drawText(l, x, ly - label.fontMetrics.ascent, label)
                    fitText(value, v, colW - 16f, 58f)
                    c.drawText(v, x, ly + (label.fontMetrics.descent - label.fontMetrics.ascent) + 2f - value.fontMetrics.ascent, value)
                }
                y += blockH
            }
            if (pageIndex == ranges.lastIndex && day.size > 1) {
                val s = text(t.text, 32f, BOLD)
                c.drawRect(MARGIN, y + 8f, w - MARGIN, y + 10f, Paint().apply { color = t.line or (0x40 shl 24) })
                c.drawText(ellipsize(DaySummary.bySport(day), s, inner), MARGIN, y + 34f - s.fontMetrics.ascent, s)
            }
            out
        }
    }

    // ------------------------------------------------------------------ map

    private const val PACE_LINE = 0xFFB388FF.toInt()
    private val MAP_DATE: java.time.format.DateTimeFormatter =
        java.time.format.DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm", Locale.US)

    /**
     * Route in orange over a dark map, sport and date on the right, elevation (area) with heart
     * rate and pace (lines) along the bottom, and duration / distance / ascent below.
     */
    private fun mapPage(input: CardInput): Bitmap? {
        val a = input.activity
        val route = GraphMath.routePoints(input.streams, a.summaryPolyline) ?: return null
        val pts = GraphMath.simplify(route, 4000)
        val w = input.format.width
        val h = input.format.height
        val story = input.format == CardFormat.STORY
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(0xFF1B1B1E.toInt())

        val safeTop = if (story) 140f else 0f
        val safeBottom = if (story) 200f else 0f
        val frameTop = h * 0.06f + safeTop
        val frameBottom = h * 0.80f - safeBottom
        val view = MapMath.fit(pts, w * 0.1, frameTop.toDouble(), w * 0.8, (frameBottom - frameTop).toDouble())
            ?: return null

        // Map tiles, then a veil so the route and text stand out.
        val source = input.tiles
        if (source != null) {
            val n = 1 shl view.tileZoom
            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            for ((tx, ty) in MapMath.tileGrid(view, w, h)) {
                val tile = source(TileKey(view.tileZoom, Math.floorMod(tx, n), ty)) ?: continue
                val r = MapMath.tileRect(view, tx, ty)
                // A hair of overlap hides seams between scaled tiles.
                c.drawBitmap(tile, null, RectF(r[0].toFloat(), r[1].toFloat(), (r[0] + r[2]).toFloat() + 0.6f, (r[1] + r[2]).toFloat() + 0.6f), paint)
            }
        }
        c.drawColor(0x33000000)
        val shade = Paint().apply {
            shader = LinearGradient(0f, h * 0.5f, 0f, h.toFloat(), 0x00000000, 0xE6000000.toInt(), Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, h * 0.5f, w.toFloat(), h.toFloat(), shade)

        // Route: orange line with a soft glow, start (play) and finish marks.
        val path = android.graphics.Path()
        pts.forEachIndexed { i, p -> if (i == 0) path.moveTo(view.x(p), view.y(p)) else path.lineTo(view.x(p), view.y(p)) }
        val orange = com.yuchoi.upik.core.strava.StravaOrange.ARGB
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        c.drawPath(path, line.apply { strokeWidth = 16f; color = (orange and 0x00FFFFFF) or (0x55 shl 24) })
        c.drawPath(path, line.apply { strokeWidth = 7f; color = orange })
        val start = pts.first()
        val end = pts.last()
        val sx = view.x(start)
        val sy = view.y(start)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawCircle(view.x(end), view.y(end), 16f, fill.apply { color = 0xFFFFFFFF.toInt() })
        c.drawCircle(view.x(end), view.y(end), 10f, fill.apply { color = orange })
        c.drawCircle(sx, sy, 34f, fill.apply { color = 0xFFFFFFFF.toInt() })
        c.drawCircle(sx, sy, 28f, fill.apply { color = orange })
        val play = android.graphics.Path().apply {
            moveTo(sx - 9f, sy - 14f)
            lineTo(sx + 15f, sy)
            lineTo(sx - 9f, sy + 14f)
            close()
        }
        c.drawPath(play, fill.apply { color = 0xFFFFFFFF.toInt() })

        // Graph area along the bottom, scale on the right.
        val axisX = w - MARGIN
        val gLeft = 40f
        val gRight = axisX - 24f
        val gTop = h * 0.655f - safeBottom * 0.6f
        val gBottom = h * 0.835f - safeBottom * 0.6f
        val white = 0xFFFFFFFF.toInt()
        val streams = input.streams
        val elev = streams?.let { GraphMath.elevationSeries(it) }
        val hr = streams?.let { GraphMath.heartrateSeries(it) }
        val pace = StravaStickerBuilder.paceView(a, streams)
        val all = listOfNotNull(elev, hr, pace?.series)
        val small = text(white, 42f, MEDIUM).apply { textAlign = Paint.Align.RIGHT }
        val bold = text(white, 42f, BOLD).apply { textAlign = Paint.Align.RIGHT }

        // Sport and date, right-aligned above the graph.
        val sport = text(white, 60f, BOLD).apply { textAlign = Paint.Align.RIGHT; setShadowLayer(8f, 0f, 2f, 0x99000000.toInt()) }
        val date = text(white, 50f, MEDIUM).apply { textAlign = Paint.Align.RIGHT; setShadowLayer(8f, 0f, 2f, 0x99000000.toInt()) }
        var ty = gTop - 92f
        a.startLocal?.let {
            c.drawText(MAP_DATE.format(it), axisX, ty, date)
            ty -= (date.fontMetrics.descent - date.fontMetrics.ascent) + 18f
        }
        c.drawText(StravaFormat.sportLabel(a.sportType), axisX, ty, sport)

        if (all.isNotEmpty()) {
            val lo = all.minOf { it.xs.min() }
            val hi = all.maxOf { it.xs.max() }
            val xr = lo..hi
            val gw = gRight - gLeft
            val gh = gBottom - gTop
            var legendRight = axisX
            if (elev != null) {
                val eLo = elev.ys.min()
                val eHi = elev.ys.max()
                val range = GraphMath.elevationRange(elev)
                val top = "${eHi.roundToInt()} m"
                c.drawText(top, axisX, gTop - 22f, small)
                val labelW = small.measureText(top) + 10f
                c.drawText("고도", axisX - labelW, gTop - 22f, bold)
                legendRight = axisX - labelW - bold.measureText("고도") - 30f
                c.drawText("${eLo.roundToInt()} m", axisX, gBottom + 22f - small.fontMetrics.ascent, small)
                val scale = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99FFFFFF.toInt(); strokeWidth = 2f }
                c.drawLine(axisX, gTop, axisX, gBottom, scale)
                for (i in 0..3) {
                    val y = gTop + gh * i / 3f
                    c.drawLine(axisX - 14f, y, axisX, y, scale)
                }
                val ep = GraphMath.toPoints(elev.xs, elev.ys, gLeft, gTop, gw, gh, xRange = xr, yRange = range)
                if (ep.size >= 4) {
                    val outline = android.graphics.Path()
                    var i = 0
                    while (i < ep.size) {
                        if (i == 0) outline.moveTo(ep[0], ep[1]) else outline.lineTo(ep[i], ep[i + 1])
                        i += 2
                    }
                    val area = android.graphics.Path(outline).apply {
                        lineTo(ep[ep.size - 2], gBottom)
                        lineTo(ep[0], gBottom)
                        close()
                    }
                    c.drawPath(area, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        shader = LinearGradient(0f, gTop, 0f, gBottom, 0xE6FFFFFF.toInt(), 0x14FFFFFF, Shader.TileMode.CLAMP)
                    })
                    c.drawPath(outline, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = 2.5f
                        color = 0xCCFFFFFF.toInt()
                    })
                }
            }
            fun drawLine(series: com.yuchoi.upik.core.strava.Series, yRange: ClosedFloatingPointRange<Double>, paint: Paint) {
                val p = GraphMath.toPoints(series.xs, series.ys, gLeft, gTop, gw, gh, xRange = xr, yRange = yRange)
                if (p.size < 4) return
                val path2 = android.graphics.Path()
                var i = 0
                while (i < p.size) {
                    val y = p[i + 1].coerceIn(gTop, gBottom)
                    if (i == 0) path2.moveTo(p[0], y) else path2.lineTo(p[i], y)
                    i += 2
                }
                c.drawPath(path2, paint)
            }
            val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 4f
                strokeJoin = Paint.Join.ROUND
                strokeCap = Paint.Cap.ROUND
            }
            if (pace != null) drawLine(pace.series, pace.range, Paint(stroke).apply { color = PACE_LINE })
            if (hr != null) {
                val hrRange = com.yuchoi.upik.core.strava.HeartZones.range(hr.ys)
                val (colors, positions) = com.yuchoi.upik.core.strava.HeartZones.gradient(hrRange.start, hrRange.endInclusive)
                drawLine(hr, hrRange, Paint(stroke).apply {
                    shader = LinearGradient(0f, gTop, 0f, gBottom, colors, positions, Shader.TileMode.CLAMP)
                })
            }

            // Legend on the left of the elevation label, shrunk to fit so nothing overlaps.
            val entries = listOfNotNull(
                hr?.let { Triple(StravaStickerBuilder.heartrateCaption(a, it), true, 0) },
                pace?.let { Triple(it.caption, false, 0) },
            ).filter { it.first != null }
            if (entries.isNotEmpty()) {
                val lp = text(white, 32f, MEDIUM)
                val sw = 34f
                fun width() = entries.sumOf { (lp.measureText(it.first!!) + sw + 12f).toDouble() }.toFloat() + 28f * (entries.size - 1)
                while (lp.textSize > 18f && width() > legendRight - MARGIN) lp.textSize -= 1f
                var x = MARGIN
                val base = gTop - 22f
                val mid = base + (lp.fontMetrics.ascent + lp.fontMetrics.descent) / 2f
                entries.forEach { (label, isHr, _) ->
                    val lpaint = Paint(stroke).apply {
                        strokeWidth = 6f
                        if (isHr) {
                            shader = LinearGradient(
                                x, 0f, x + sw, 0f,
                                intArrayOf(
                                    com.yuchoi.upik.core.strava.HeartZones.colorAt(130.0),
                                    com.yuchoi.upik.core.strava.HeartZones.colorAt(160.0),
                                    com.yuchoi.upik.core.strava.HeartZones.colorAt(175.0),
                                ),
                                null, Shader.TileMode.CLAMP,
                            )
                        } else {
                            color = PACE_LINE
                        }
                    }
                    c.drawLine(x, mid, x + sw, mid, lpaint)
                    x += sw + 12f
                    c.drawText(label!!, x, base, lp)
                    x += lp.measureText(label) + 28f
                }
            }
        }

        // Duration, distance, ascent.
        val value = text(white, 84f, VALUE)
        val unit = text(white, 46f, MEDIUM)
        val label = text(0xFFE4E4E7.toInt(), 42f, MEDIUM)
        val bottom = h - MARGIN - safeBottom
        val labelBase = bottom - label.fontMetrics.descent
        val valueBase = labelBase - (label.fontMetrics.descent - label.fontMetrics.ascent) - 4f - value.fontMetrics.descent
        val stats = listOf(
            Triple(StravaFormat.cardDuration(if (a.elapsedTimeSec > 0) a.elapsedTimeSec else a.movingTimeSec), "", "지속 시간"),
            Triple(String.format(Locale.US, "%.1f", a.distanceMeters / 1000.0), "km", "거리"),
            Triple("${a.elevationGainMeters.roundToInt()}", "m", "상승"),
        )
        val colW = (w - 2 * MARGIN) / 3f
        stats.forEachIndexed { i, (v, u, l) ->
            val x = MARGIN + colW * i
            fitText(value, v, colW - unit.measureText(u) - 24f, 84f)
            c.drawText(v, x, valueBase, value)
            if (u.isNotEmpty()) c.drawText(u, x + value.measureText(v) + 10f, valueBase, unit)
            c.drawText(l, x, labelBase, label)
        }
        input.mapAttribution?.let {
            val credit = text(0x99FFFFFF.toInt(), 20f, MEDIUM).apply { textAlign = Paint.Align.RIGHT }
            c.drawText(it, w - 16f, h - 14f, credit)
        }
        return out
    }

    // ------------------------------------------------------------------ pace + heart rate

    private fun graphPage(input: CardInput): Bitmap? {
        val streams = input.streams ?: return null
        val a = input.activity
        val pace = StravaStickerBuilder.paceView(a, streams)
        val hr = GraphMath.heartrateSeries(streams)
        if (pace == null && hr == null) return null
        val w = input.format.width
        val h = input.format.height
        val t = input.theme
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(t.background)
        val story = input.format == CardFormat.STORY
        var y = header(c, input, MARGIN + if (story) 120f else 0f, a.name.ifBlank { StravaFormat.sportLabel(a.sportType) }, subtitle(a))

        // Stats: two rows of three.
        val stats = summaryStats(a) + listOfNotNull(
            a.averageHeartrate?.let { "평균 심박" to "${it.roundToInt()} bpm" },
            a.maxHeartrate?.let { "최고 심박" to "${it.roundToInt()} bpm" },
            if (a.elevationGainMeters >= 1) "상승 고도" to "${a.elevationGainMeters.roundToInt()} m" else null,
        )
        val value = text(t.text, 60f, VALUE)
        val label = text(t.sub, 28f, MEDIUM)
        val colW = (w - 2 * MARGIN) / 3f
        val vf = value.fontMetrics
        val lf = label.fontMetrics
        y += 24f
        stats.take(6).chunked(3).forEach { row ->
            row.forEachIndexed { i, (l, v) ->
                val x = MARGIN + colW * i
                c.drawText(l, x, y - lf.ascent, label)
                fitText(value, v, colW - 16f, 60f)
                c.drawText(v, x, y + (lf.descent - lf.ascent) + 4f - vf.ascent, value)
            }
            y += (lf.descent - lf.ascent) + 4f + (vf.descent - vf.ascent) + 28f
        }

        val graphTop = y + 24f
        val graphBottom = h - MARGIN - if (story) 200f else 0f
        val gw = (w - 2 * MARGIN).roundToInt()
        val gh = (graphBottom - graphTop).roundToInt()
        if (gh < 200) return out
        // Fast laps as soft bands behind the graph (time axis of the streams).
        val time = streams.time
        if (time != null && time.size > 1 && input.laps.isNotEmpty()) {
            val t0 = time.first().toDouble()
            val t1 = time.last().toDouble()
            val band = Paint().apply { color = (ACCENT and 0x00FFFFFF) or (0x26 shl 24) }
            val plotLeft = MARGIN + 20f
            val plotWidth = gw - 40f
            input.laps.forEachIndexed { i, lap ->
                if (input.lapTypes.getOrNull(i) != LapType.FAST || t1 <= t0) return@forEachIndexed
                val s = time.getOrNull(lap.startIndex.coerceIn(0, time.size - 1))?.toDouble() ?: return@forEachIndexed
                val e = time.getOrNull(lap.endIndex.coerceIn(0, time.size - 1))?.toDouble() ?: return@forEachIndexed
                val x0 = plotLeft + ((s - t0) / (t1 - t0) * plotWidth).toFloat()
                val x1 = plotLeft + ((e - t0) / (t1 - t0) * plotWidth).toFloat()
                c.drawRect(x0, graphTop, max(x1, x0 + 2f), graphBottom, band)
            }
        }
        val color = if (t == CardTheme.DARK) StickerColor.WHITE else StickerColor.BLACK
        val hrCaption = StravaStickerBuilder.heartrateCaption(a, hr)
        val graph = when {
            pace != null && hr != null ->
                StravaStickerRenderer.paceHeartGraph(pace.series, pace.range, hr, pace.caption, hrCaption, color, gw, gh)
            pace != null -> StravaStickerRenderer.graph(pace.series, pace.caption, color, gw, gh, pace.range)
            else -> StravaStickerRenderer.graph(hr!!, hrCaption, color, gw, gh, heartZones = true)
        }
        c.drawBitmap(graph, MARGIN, graphTop, null)
        return out
    }

    // ------------------------------------------------------------------ laps

    private fun lapPages(input: CardInput): List<Bitmap> {
        val w = input.format.width
        val h = input.format.height
        val t = input.theme
        val a = input.activity
        val laps = input.laps
        val types = input.lapTypes
        val split = LapClassifier.isAutoSplit(laps)
        val story = input.format == CardFormat.STORY
        val sport = StravaFormat.kindOf(a.sportType)
        val rowH = if (story) 76f else 66f
        val top = MARGIN + if (story) 120f else 0f
        val bottom = h - MARGIN - if (story) 200f else 0f
        val summary = summaryLine(laps, types, split, sport)
        val summaryH = if (summary != null) 110f else 30f

        // Measure the header on a scratch canvas to know where the table starts.
        val scratch = Canvas(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888))
        val tableTop = header(scratch, input, top, title(split), subtitle(a), draw = false) + 36f
        val perPage = TablePages.rowsFitting(bottom - summaryH - tableTop - rowH, rowH)
        val ranges = TablePages.split(laps.size, perPage)
        val fastest = LapClassifier.fastestIndex(laps, types)

        // Columns: share of the inner width.
        val cols = if (split) {
            listOf("#" to 0.10f, "거리" to 0.20f, "시간" to 0.22f, paceHeader(sport) to 0.26f, "심박" to 0.22f)
        } else {
            listOf("#" to 0.07f, "유형" to 0.19f, "거리" to 0.17f, "시간" to 0.17f, paceHeader(sport) to 0.22f, "심박" to 0.18f)
        }
        val inner = w - 2 * MARGIN
        val xs = cols.runningFold(MARGIN) { x, col -> x + col.second * inner }

        return ranges.mapIndexed { pageIndex, range ->
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            c.drawColor(t.background)
            val pageSub = listOfNotNull(subtitle(a), if (ranges.size > 1) "${pageIndex + 1}/${ranges.size}" else null).joinToString(" · ")
            var y = header(c, input, top, title(split), pageSub) + 36f
            val head = text(t.sub, 28f, MEDIUM)
            cols.forEachIndexed { i, (name, _) -> c.drawText(name, xs[i], y + rowH / 2f + textMid(head), head) }
            y += rowH
            c.drawRect(MARGIN, y - 2f, w - MARGIN, y, Paint().apply { color = t.line or (0x40 shl 24) })
            val cell = text(t.text, 36f, VALUE)
            val pill = text(0xFFFFFFFF.toInt(), 28f, BOLD).apply { textAlign = Paint.Align.CENTER }
            for (i in range) {
                val lap = laps[i]
                val type = types.getOrNull(i) ?: LapType.RUN
                if ((i - range.first) % 2 == 1) c.drawRect(MARGIN - 12f, y, w - MARGIN + 12f, y + rowH, Paint().apply { color = t.line })
                val best = i == fastest
                cell.color = if (best) ACCENT else t.text
                val mid = y + rowH / 2f + textMid(cell)
                val values = buildList {
                    add("${i + 1}")
                    if (!split) add("")
                    add(lapDistance(lap.distanceMeters))
                    add(StravaFormat.duration(lap.shownSec))
                    add(lapPace(lap, sport))
                    add(lap.averageHeartrate?.roundToInt()?.toString() ?: "-")
                }
                values.forEachIndexed { col, v ->
                    if (v.isNotEmpty()) c.drawText(v, xs[col], mid, cell)
                }
                if (!split) {
                    val px0 = xs[1]
                    val px1 = xs[2] - 18f
                    val ph = rowH * 0.62f
                    val r = RectF(px0, y + (rowH - ph) / 2f, px1, y + (rowH + ph) / 2f)
                    c.drawRoundRect(r, ph / 2f, ph / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = typeColor(type) })
                    c.drawText(type.label, r.centerX(), r.centerY() + textMid(pill), pill)
                }
                y += rowH
            }
            if (pageIndex == ranges.lastIndex && summary != null) {
                val s = text(t.text, 34f, BOLD)
                c.drawRect(MARGIN, y + 16f, w - MARGIN, y + 18f, Paint().apply { color = t.line or (0x40 shl 24) })
                c.drawText(ellipsize(summary, s, inner), MARGIN, y + 40f - s.fontMetrics.ascent, s)
            }
            out
        }
    }

    private fun title(split: Boolean) = if (split) "구간 기록" else "인터벌"

    private fun paceHeader(sport: SportKind) = when (sport) {
        SportKind.RIDE -> "속도"
        SportKind.SWIM -> "페이스/100m"
        else -> "페이스"
    }

    private fun lapPace(lap: Lap, sport: SportKind): String = when (sport) {
        SportKind.RIDE -> String.format(Locale.US, "%.1f", lap.averageSpeed * 3.6)
        SportKind.SWIM -> lap.pacePer(100.0)?.let { StravaFormat.paceValue(it) } ?: "-"
        else -> lap.pacePer()?.let { StravaFormat.paceValue(it) } ?: "-"
    }

    private fun lapDistance(m: Double): String =
        if (m < 1000.0) "${m.roundToInt()} m" else String.format(Locale.US, "%.2f km", m / 1000.0)

    private fun summaryLine(laps: List<Lap>, types: List<LapType>, split: Boolean, sport: SportKind): String? {
        if (split || sport == SportKind.RIDE) return null
        val fast = types.count { it == LapType.FAST }
        if (fast == 0) return null
        val pace = LapClassifier.averagePace(laps, types, LapType.FAST) ?: return null
        val dist = laps.filterIndexed { i, _ -> types.getOrNull(i) == LapType.FAST }.sumOf { it.distanceMeters }
        return "질주 ${fast}회 · ${lapDistance(dist)} · 평균 ${StravaFormat.paceValue(pace)} /km"
    }

    // ------------------------------------------------------------------ shared

    /** Logo + title + subtitle; returns the y below them. */
    private fun header(c: Canvas, input: CardInput, top: Float, title: String, sub: String?, draw: Boolean = true): Float {
        val t = input.theme
        val w = input.format.width
        val logo = if (t == CardTheme.DARK) input.logoWhite else input.logoBlack
        var y = top
        if (logo != null) {
            val lh = 180f * logo.height / logo.width
            if (draw) drawLogo(c, logo, MARGIN, y, 180f, shadow = false)
            y += lh + 36f
        }
        val tp = text(t.text, 54f, BOLD)
        if (draw) c.drawText(ellipsize(title, tp, w - 2 * MARGIN), MARGIN, y - tp.fontMetrics.ascent, tp)
        y += tp.fontMetrics.descent - tp.fontMetrics.ascent
        if (sub != null) {
            val sp = text(t.sub, 32f, MEDIUM)
            y += 6f
            if (draw) c.drawText(ellipsize(sub, sp, w - 2 * MARGIN), MARGIN, y - sp.fontMetrics.ascent, sp)
            y += sp.fontMetrics.descent - sp.fontMetrics.ascent
        }
        return y
    }

    private fun drawLogo(c: Canvas, logo: Bitmap, x: Float, y: Float, width: Float, shadow: Boolean) {
        val h = width * logo.height / logo.width
        val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        if (shadow) p.setShadowLayer(8f, 0f, 2f, 0x59000000)
        c.drawBitmap(logo, null, RectF(x, y, x + width, y + h), p)
    }

    /** Distance, time and pace (speed for rides). */
    private fun summaryStats(a: StravaActivity): List<Pair<String, String>> {
        val sport = StravaFormat.kindOf(a.sportType)
        return buildList {
            if (a.distanceMeters > 0) add("거리" to StravaFormat.distance(a.distanceMeters))
            add("시간" to StravaFormat.duration(a.movingTimeSec))
            when (sport) {
                SportKind.RIDE -> StravaFormat.speed(a.distanceMeters, a.movingTimeSec)?.let { add("평균 속도" to it) }
                SportKind.SWIM -> StravaFormat.pace(a.distanceMeters, a.movingTimeSec, 100)?.let { add("평균 페이스" to it) }
                else -> StravaFormat.pace(a.distanceMeters, a.movingTimeSec)?.let { add("평균 페이스" to it) }
            }
        }
    }

    private fun subtitle(a: StravaActivity): String? =
        listOfNotNull(a.startLocal?.let { StravaFormat.dateTime(it) }, StravaFormat.sportLabel(a.sportType))
            .joinToString(" · ").ifBlank { null }

    private fun text(color: Int, size: Float, face: Typeface) =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.color = color
            textSize = size
            typeface = face
        }

    /** Offset from a row's centre line to the baseline that centres the text vertically. */
    private fun textMid(p: Paint): Float = -(p.fontMetrics.ascent + p.fontMetrics.descent) / 2f

    private fun fitText(p: Paint, text: String, maxWidth: Float, size: Float) {
        p.textSize = size
        while (p.textSize > 20f && p.measureText(text) > maxWidth) p.textSize -= 2f
    }

    private fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text, 0, end) + paint.measureText("…") > maxWidth) end--
        return text.substring(0, end).trimEnd() + "…"
    }
}
