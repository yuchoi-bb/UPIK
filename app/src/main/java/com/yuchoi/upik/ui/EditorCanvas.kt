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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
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
import com.yuchoi.upik.editor.PlacedSticker
import com.yuchoi.upik.editor.StickerGeometry
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

private val CanvasBackground = Color(0xFF09090B)

/**
 * Where the photo sits on screen.
 * @property imageBox the whole image (may extend past the screen when cropped).
 * @property visible the part of the screen that shows the image (the crop area).
 */
private class CanvasLayout(val imageBox: Rect, val visible: Rect)

/**
 * Shows the photo with stickers drawn live on top.
 * - Sticker mode: tap selects, drag moves, two-finger pinch/twist scales and rotates,
 *   and dragging the round handle at the selected sticker's corner resizes it with one finger.
 * - Crop mode: the whole photo with the crop frame; drag moves it, pinch resizes it.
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
    onTransformCrop: (dx: Float, dy: Float, zoom: Float) -> Unit,
    modifier: Modifier = Modifier,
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
    val currentOnCrop by rememberUpdatedState(onTransformCrop)

    Canvas(
        modifier = modifier
            .background(CanvasBackground)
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
                        // One-finger resize: drag the selected sticker's corner handle.
                        val selected = currentStickers.firstOrNull { it.id == currentSelectedId }
                        if (selected != null) {
                            val (hx, hy) = StickerGeometry.handlePosition(
                                selected.transform, selected.aspect, box.left, box.top, box.width, box.height,
                            )
                            if (hypot(down.position.x - hx, down.position.y - hy) <= HandleTouchRadius.toPx()) {
                                val cx = box.left + selected.transform.cx * box.width
                                val cy = box.top + selected.transform.cy * box.height
                                down.consume()
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) break
                                    if (change.positionChanged()) {
                                        val zoom = StickerGeometry.handleZoom(
                                            cx, cy,
                                            change.previousPosition.x, change.previousPosition.y,
                                            change.position.x, change.position.y,
                                        )
                                        if (zoom != 1f) currentOnTransform(selected.id, 0f, 0f, zoom, 0f)
                                        change.consume()
                                    }
                                }
                                return@awaitEachGesture
                            }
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
            if (!showOriginal) {
                val stroke = 1.5.dp.toPx()
                for (s in stickers) {
                    drawSticker(s, box, selected = stickerEditing && s.id == selectedStickerId, strokeWidth = stroke)
                }
            }
        }
        if (cropEditing && crop != null) drawCropFrame(box, crop)
        // Drawn outside the crop clip so it stays reachable at the edges.
        if (stickerEditing && !showOriginal) {
            stickers.firstOrNull { it.id == selectedStickerId }?.let { drawResizeHandle(it, box) }
        }
    }
}

private val HandleTouchRadius = 26.dp

/** Round handle with a diagonal double arrow at the sticker's bottom-right corner. */
private fun DrawScope.drawResizeHandle(s: PlacedSticker, box: Rect) {
    val (x, y) = StickerGeometry.handlePosition(s.transform, s.aspect, box.left, box.top, box.width, box.height)
    val c = Offset(x, y)
    val r = 11.dp.toPx()
    drawCircle(Color.Black.copy(alpha = 0.35f), radius = r + 1.5.dp.toPx(), center = c)
    drawCircle(Color.White, radius = r, center = c)
    val dark = Color(0xFF18181B)
    val a = 4.dp.toPx()
    val head = 2.6.dp.toPx()
    val w = 1.6.dp.toPx()
    withTransform({ rotate(s.transform.rotation, pivot = c) }) {
        val p1 = Offset(x - a, y - a)
        val p2 = Offset(x + a, y + a)
        drawLine(dark, p1, p2, strokeWidth = w)
        drawLine(dark, p2, Offset(p2.x - head, p2.y), strokeWidth = w)
        drawLine(dark, p2, Offset(p2.x, p2.y - head), strokeWidth = w)
        drawLine(dark, p1, Offset(p1.x + head, p1.y), strokeWidth = w)
        drawLine(dark, p1, Offset(p1.x, p1.y + head), strokeWidth = w)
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
