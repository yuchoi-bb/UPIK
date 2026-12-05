package com.yuchoi.upik.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.yuchoi.upik.core.crop.CropRect
import com.yuchoi.upik.core.erase.BrushStroke
import com.yuchoi.upik.core.erase.EraseMath
import com.yuchoi.upik.core.strava.GraphLayout
import com.yuchoi.upik.editor.PlacedSticker
import com.yuchoi.upik.editor.ResizeHandle
import com.yuchoi.upik.editor.StickerGeometry
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private val CanvasBackground = Color(0xFF09090B)

/**
 * Where the photo sits on screen.
 * @property imageBox the whole image (may extend past the screen when cropped).
 * @property visible the part of the screen that shows the image (the crop area).
 */
private class CanvasLayout(val imageBox: Rect, val visible: Rect)

/**
 * Shows the photo with stickers drawn live on top.
 * - Sticker mode: tap selects, drag moves, two-finger pinch/twist scales and rotates.
 *   The selected sticker has eight handles (corners and edge middles); dragging one resizes
 *   it while the opposite side stays put. Graph stickers stretch freely (width and height
 *   apart), the others keep their shape.
 * - Crop mode: the whole photo with the crop frame; drag moves it, pinch resizes it.
 * - Erase mode: one finger paints (red) over what should be removed.
 * - Otherwise a cropped photo is shown cropped.
 */
@Composable
fun EditorCanvas(
    preview: Bitmap?,
    original: Bitmap?,
    showOriginal: Boolean,
    stickers: List<PlacedSticker>,
    selectedStickerId: Long?,
    stickerEditing: Boolean,
    crop: CropRect?,
    cropEditing: Boolean,
    onSelectSticker: (Long?) -> Unit,
    onTransformSticker: (id: Long, dx: Float, dy: Float, zoom: Float, rotation: Float) -> Unit,
    onResizeSticker: (id: Long, cx: Float, cy: Float, widthFrac: Float, aspect: Float?) -> Unit,
    onTransformCrop: (dx: Float, dy: Float, zoom: Float) -> Unit,
    modifier: Modifier = Modifier,
    eraseEditing: Boolean = false,
    eraseStrokes: List<BrushStroke> = emptyList(),
    eraseBrushDp: Float = 28f,
    onAddEraseStroke: (BrushStroke) -> Unit = {},
) {
    val shown = if (showOriginal) original else preview
    val image = remember(shown) { shown?.asImageBitmap() }
    // In crop mode the whole photo is shown so the frame can be placed.
    val viewCrop = if (cropEditing) null else crop
    val currentStickers by rememberUpdatedState(stickers)
    val currentSelectedId by rememberUpdatedState(selectedStickerId)
    val currentImageSize by rememberUpdatedState(image?.let { IntSize(it.width, it.height) })
    val currentViewCrop by rememberUpdatedState(viewCrop)
    val currentOnSelect by rememberUpdatedState(onSelectSticker)
    val currentOnTransform by rememberUpdatedState(onTransformSticker)
    val currentOnResize by rememberUpdatedState(onResizeSticker)
    val currentOnCrop by rememberUpdatedState(onTransformCrop)
    val currentBrushDp by rememberUpdatedState(eraseBrushDp)
    val currentOnAddStroke by rememberUpdatedState(onAddEraseStroke)
    // Stroke being painted right now, in image fractions.
    val livePoints = remember { mutableStateListOf<Pair<Float, Float>>() }

    Canvas(
        modifier = modifier
            .background(CanvasBackground)
            .pointerInput(eraseEditing) {
                if (!eraseEditing) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val imageSize = currentImageSize ?: return@awaitEachGesture
                    val container = Size(size.width.toFloat(), size.height.toFloat())
                    val box = layoutFor(container, imageSize, currentViewCrop).imageBox
                    if (box.width <= 0f || box.height <= 0f) return@awaitEachGesture
                    fun frac(p: Offset) = ((p.x - box.left) / box.width) to ((p.y - box.top) / box.height)
                    val radius = EraseMath.radiusFraction(currentBrushDp.dp.toPx(), box.width)
                    livePoints.clear()
                    livePoints.add(frac(down.position))
                    down.consume()
                    var multi = false
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.count { it.pressed } > 1) multi = true
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        if (change.positionChanged()) {
                            livePoints.add(frac(change.position))
                            change.consume()
                        }
                    }
                    // A second finger cancels the stroke (e.g. an accidental touch).
                    if (!multi && livePoints.isNotEmpty()) currentOnAddStroke(BrushStroke(livePoints.toList(), radius))
                    livePoints.clear()
                }
            }
            .pointerInput(stickerEditing, cropEditing) {
                if (!stickerEditing && !cropEditing) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val imageSize = currentImageSize ?: return@awaitEachGesture
                    val container = Size(size.width.toFloat(), size.height.toFloat())
                    val box = layoutFor(container, imageSize, currentViewCrop).imageBox
                    if (box.width <= 0f || box.height <= 0f) return@awaitEachGesture

                    var stickerId: Long? = null
                    if (!cropEditing) {
                        // One-finger resize: drag one of the selected sticker's eight handles.
                        val selected = currentStickers.firstOrNull { it.id == currentSelectedId }
                        val handle = selected?.let {
                            hitHandle(it, box, down.position, HandleTouchRadius.toPx(), MinEdgeHandleSide.toPx())
                        }
                        if (selected != null && handle != null) {
                            val t0 = selected.transform
                            val w0 = t0.widthFrac * box.width
                            val h0 = w0 * selected.aspect
                            val cx0 = box.left + t0.cx * box.width
                            val cy0 = box.top + t0.cy * box.height
                            val (hx0, hy0) = StickerGeometry.handlePosition(
                                t0, selected.aspect, box.left, box.top, box.width, box.height, handle,
                            )
                            // Keep the finger's offset from the handle centre so nothing jumps.
                            val offX = down.position.x - hx0
                            val offY = down.position.y - hy0
                            val graph = selected.graph
                            val visibleWidth = (currentViewCrop?.width ?: 1f) * box.width
                            var minW = StickerGeometry.MIN_WIDTH * box.width
                            var minH = 0f
                            if (graph != null) {
                                minW = max(minW, GraphLayout.minVisibleFraction(graph.minWidthPx, graph.pxPerWidth) * visibleWidth)
                                minH = GraphLayout.minVisibleFraction(graph.minHeightPx, graph.pxPerWidth) * visibleWidth
                            }
                            down.consume()
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                if (change.positionChanged()) {
                                    val r = StickerGeometry.resizeFromHandle(
                                        cx0, cy0, w0, h0, t0.rotation, handle,
                                        change.position.x - offX, change.position.y - offY,
                                        free = graph != null, minWidth = minW, minHeight = minH,
                                    )
                                    currentOnResize(
                                        selected.id,
                                        (r.centerX - box.left) / box.width,
                                        (r.centerY - box.top) / box.height,
                                        r.width / box.width,
                                        if (graph != null) r.height / r.width else null,
                                    )
                                    change.consume()
                                }
                            }
                            return@awaitEachGesture
                        }
                        val padding = 16.dp.toPx()
                        stickerId = currentStickers.lastOrNull { s ->
                            StickerGeometry.contains(
                                s.transform, s.aspect,
                                box.left, box.top, box.width, box.height,
                                down.position.x, down.position.y, padding,
                            )
                        }?.id
                        currentOnSelect(stickerId)
                        if (stickerId == null) return@awaitEachGesture
                    }
                    do {
                        val event = awaitPointerEvent()
                        val canceled = event.changes.any { it.isConsumed }
                        if (!canceled) {
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            val rotation = if (cropEditing) 0f else event.calculateRotation()
                            if (zoom != 1f || rotation != 0f || pan != Offset.Zero) {
                                val dx = pan.x / box.width
                                val dy = pan.y / box.height
                                val id = stickerId
                                if (id != null) {
                                    currentOnTransform(id, dx, dy, zoom, rotation)
                                } else {
                                    currentOnCrop(dx, dy, zoom)
                                }
                            }
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (!canceled && event.changes.any { it.pressed })
                }
            },
    ) {
        val img = image ?: return@Canvas
        val layout = layoutFor(size, IntSize(img.width, img.height), viewCrop)
        val box = layout.imageBox
        if (box.width <= 0f || box.height <= 0f) return@Canvas
        clipRect(layout.visible.left, layout.visible.top, layout.visible.right, layout.visible.bottom) {
            drawImage(
                image = img,
                dstOffset = IntOffset(box.left.roundToInt(), box.top.roundToInt()),
                dstSize = IntSize(box.width.roundToInt(), box.height.roundToInt()),
                filterQuality = FilterQuality.Medium,
            )
            if (eraseEditing && !showOriginal) {
                drawEraseStrokes(eraseStrokes, livePoints, currentBrushDp.dp.toPx() / box.width, box)
            } else if (!showOriginal) {
                val stroke = 1.5.dp.toPx()
                for (s in stickers) {
                    drawSticker(s, box, selected = stickerEditing && s.id == selectedStickerId, strokeWidth = stroke)
                }
            }
        }
        if (cropEditing && crop != null) drawCropFrame(box, crop)
        // Drawn outside the crop clip so it stays reachable at the edges.
        if (stickerEditing && !showOriginal) {
            stickers.firstOrNull { it.id == selectedStickerId }?.let { drawResizeHandles(it, box) }
        }
    }
}

private val HandleTouchRadius = 24.dp

private val EraseColor = Color(0xFFFF3B30)

/** Painted strokes as one half-transparent red layer (overlaps don't get darker). */
private fun DrawScope.drawEraseStrokes(
    strokes: List<BrushStroke>,
    live: List<Pair<Float, Float>>,
    liveRadius: Float,
    box: Rect,
) {
    if (strokes.isEmpty() && live.isEmpty()) return
    drawIntoCanvas { canvas ->
        canvas.saveLayer(box, Paint().apply { alpha = 0.5f })
        fun drawStroke(points: List<Pair<Float, Float>>, radius: Float) {
            if (points.isEmpty()) return
            val r = radius * box.width
            val pts = points.map { (x, y) -> Offset(box.left + x * box.width, box.top + y * box.height) }
            if (pts.size == 1) {
                drawCircle(EraseColor, r, pts[0])
            } else {
                val path = Path().apply {
                    moveTo(pts[0].x, pts[0].y)
                    for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
                }
                drawPath(path, EraseColor, style = Stroke(width = 2 * r, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        for (st in strokes) drawStroke(st.points, st.radius)
        drawStroke(live, liveRadius)
        canvas.restore()
    }
}

/** Edge handles are left out when that side is shorter than this (corners stay usable). */
private val MinEdgeHandleSide = 64.dp

/** Handles shown for [s]: corners always, edge middles only on sides long enough. */
private fun visibleHandles(s: PlacedSticker, box: Rect, minSide: Float): List<ResizeHandle> {
    val w = s.transform.widthFrac * box.width
    val h = w * s.aspect
    return ResizeHandle.entries.filter { handle ->
        when {
            handle.isCorner -> true
            handle.hy == 0 -> h >= minSide // left / right sit on the vertical sides
            else -> w >= minSide
        }
    }
}

/** The handle under [p] (the nearest one within [radius]), if any. */
private fun hitHandle(s: PlacedSticker, box: Rect, p: Offset, radius: Float, minSide: Float): ResizeHandle? =
    visibleHandles(s, box, minSide)
        .map { h ->
            val (x, y) = StickerGeometry.handlePosition(s.transform, s.aspect, box.left, box.top, box.width, box.height, h)
            h to hypot(p.x - x, p.y - y)
        }
        .filter { it.second <= radius }
        .minByOrNull { it.second }
        ?.first

/** Round handles with a double arrow pointing the way each one resizes. */
private fun DrawScope.drawResizeHandles(s: PlacedSticker, box: Rect) {
    val dark = Color(0xFF18181B)
    val rad = Math.toRadians(s.transform.rotation.toDouble())
    val c = cos(rad).toFloat()
    val sn = sin(rad).toFloat()
    for (handle in visibleHandles(s, box, MinEdgeHandleSide.toPx())) {
        val (x, y) = StickerGeometry.handlePosition(s.transform, s.aspect, box.left, box.top, box.width, box.height, handle)
        val center = Offset(x, y)
        val r = (if (handle.isCorner) 10.dp else 8.dp).toPx()
        drawCircle(Color.Black.copy(alpha = 0.35f), radius = r + 1.5.dp.toPx(), center = center)
        drawCircle(Color.White, radius = r, center = center)
        // Arrow along the handle's direction, turned with the sticker.
        val len = hypot(handle.hx.toFloat(), handle.hy.toFloat())
        val lx = handle.hx / len
        val ly = handle.hy / len
        val dir = Offset(lx * c - ly * sn, lx * sn + ly * c)
        val a = r * 0.5f
        val head = r * 0.32f
        val w = 1.5.dp.toPx()
        val p1 = center - dir * a
        val p2 = center + dir * a
        drawLine(dark, p1, p2, strokeWidth = w)
        for ((tip, back) in listOf(p2 to -dir, p1 to dir)) {
            // Two short strokes at ±45° from the shaft.
            val l = Offset((back.x - back.y) * 0.7071f, (back.x + back.y) * 0.7071f)
            val rgt = Offset((back.x + back.y) * 0.7071f, (back.y - back.x) * 0.7071f)
            drawLine(dark, tip, tip + l * head, strokeWidth = w)
            drawLine(dark, tip, tip + rgt * head, strokeWidth = w)
        }
    }
}

private fun layoutFor(container: Size, image: IntSize, crop: CropRect?): CanvasLayout {
    if (crop == null) {
        val box = fitRect(container, image.width.toFloat(), image.height.toFloat())
        return CanvasLayout(box, box)
    }
    val cropW = crop.width * image.width
    val cropH = crop.height * image.height
    val visible = fitRect(container, cropW, cropH)
    if (visible.width <= 0f) return CanvasLayout(Rect.Zero, Rect.Zero)
    val scale = visible.width / cropW
    val left = visible.left - crop.left * image.width * scale
    val top = visible.top - crop.top * image.height * scale
    return CanvasLayout(Rect(left, top, left + image.width * scale, top + image.height * scale), visible)
}

/** Dims everything outside the crop frame and draws the frame with rule-of-thirds lines. */
private fun DrawScope.drawCropFrame(box: Rect, crop: CropRect) {
    val frame = Rect(
        box.left + crop.left * box.width,
        box.top + crop.top * box.height,
        box.left + crop.right * box.width,
        box.top + crop.bottom * box.height,
    )
    val dim = Color.Black.copy(alpha = 0.6f)
    drawRect(dim, Offset(box.left, box.top), Size(box.width, frame.top - box.top))
    drawRect(dim, Offset(box.left, frame.bottom), Size(box.width, box.bottom - frame.bottom))
    drawRect(dim, Offset(box.left, frame.top), Size(frame.left - box.left, frame.height))
    drawRect(dim, Offset(frame.right, frame.top), Size(box.right - frame.right, frame.height))
    val guide = Color.White.copy(alpha = 0.45f)
    val thin = 1.dp.toPx()
    for (i in 1..2) {
        val x = frame.left + frame.width * i / 3f
        val y = frame.top + frame.height * i / 3f
        drawLine(guide, Offset(x, frame.top), Offset(x, frame.bottom), strokeWidth = thin)
        drawLine(guide, Offset(frame.left, y), Offset(frame.right, y), strokeWidth = thin)
    }
    drawRect(Color.White, frame.topLeft, frame.size, style = Stroke(width = 2.dp.toPx()))
}

private fun DrawScope.drawSticker(s: PlacedSticker, box: Rect, selected: Boolean, strokeWidth: Float) {
    val t = s.transform
    val w = t.widthFrac * box.width
    val h = w * s.aspect
    withTransform({
        translate(box.left + t.cx * box.width, box.top + t.cy * box.height)
        rotate(t.rotation, pivot = Offset.Zero)
        if (t.flipped) scale(-1f, 1f, pivot = Offset.Zero)
    }) {
        drawImage(
            image = s.imageBitmap,
            dstOffset = IntOffset((-w / 2f).roundToInt(), (-h / 2f).roundToInt()),
            dstSize = IntSize(w.roundToInt().coerceAtLeast(1), h.roundToInt().coerceAtLeast(1)),
            filterQuality = FilterQuality.Medium,
        )
        if (selected) {
            val topLeft = Offset(-w / 2f, -h / 2f)
            drawRect(Color.Black.copy(alpha = 0.35f), topLeft, Size(w, h), style = Stroke(width = strokeWidth * 3f))
            drawRect(Color.White, topLeft, Size(w, h), style = Stroke(width = strokeWidth))
        }
    }
}

/** Rectangle occupied by content of [contentW]×[contentH] fitted (centred) in [container]. */
internal fun fitRect(container: Size, contentW: Float, contentH: Float): Rect {
    if (contentW <= 0f || contentH <= 0f || container.width <= 0f || container.height <= 0f) {
        return Rect.Zero
    }
    val scale = min(container.width / contentW, container.height / contentH)
    val w = contentW * scale
    val h = contentH * scale
    val left = (container.width - w) / 2f
    val top = (container.height - h) / 2f
    return Rect(left, top, left + w, top + h)
}
