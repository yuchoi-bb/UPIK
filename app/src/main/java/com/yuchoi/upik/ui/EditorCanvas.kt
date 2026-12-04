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
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.yuchoi.upik.editor.PlacedSticker
import com.yuchoi.upik.editor.StickerGeometry
import kotlin.math.min
import kotlin.math.roundToInt

private val CanvasBackground = Color(0xFF09090B)

/**
 * Shows the photo (fitted to the available space) with stickers drawn live on top.
 * In sticker mode: tap selects, drag moves, two-finger pinch/twist scales and rotates.
 */
@Composable
fun EditorCanvas(
    preview: Bitmap?,
    original: Bitmap?,
    showOriginal: Boolean,
    stickers: List<PlacedSticker>,
    selectedStickerId: Long?,
    stickerEditing: Boolean,
    onSelectSticker: (Long?) -> Unit,
    onTransformSticker: (id: Long, dx: Float, dy: Float, zoom: Float, rotation: Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shown = if (showOriginal) original else preview
    val image = remember(shown) { shown?.asImageBitmap() }
    val currentStickers by rememberUpdatedState(stickers)
    val currentImageSize by rememberUpdatedState(image?.let { IntSize(it.width, it.height) })
    val currentOnSelect by rememberUpdatedState(onSelectSticker)
    val currentOnTransform by rememberUpdatedState(onTransformSticker)

    Canvas(
        modifier = modifier
            .background(CanvasBackground)
            .pointerInput(stickerEditing) {
                if (!stickerEditing) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val imageSize = currentImageSize ?: return@awaitEachGesture
                    val box = fitRect(Size(size.width.toFloat(), size.height.toFloat()), imageSize)
                    if (box.width <= 0f || box.height <= 0f) return@awaitEachGesture
                    val padding = 16.dp.toPx()
                    val hit = currentStickers.lastOrNull { s ->
                        StickerGeometry.contains(
                            s.transform, s.aspect,
                            box.left, box.top, box.width, box.height,
                            down.position.x, down.position.y, padding,
                        )
                    }
                    currentOnSelect(hit?.id)
                    if (hit == null) return@awaitEachGesture
                    do {
                        val event = awaitPointerEvent()
                        val canceled = event.changes.any { it.isConsumed }
                        if (!canceled) {
                            val zoom = event.calculateZoom()
                            val rotation = event.calculateRotation()
                            val pan = event.calculatePan()
                            if (zoom != 1f || rotation != 0f || pan != Offset.Zero) {
                                currentOnTransform(hit.id, pan.x / box.width, pan.y / box.height, zoom, rotation)
                            }
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (!canceled && event.changes.any { it.pressed })
                }
            },
    ) {
        val img = image ?: return@Canvas
        val box = fitRect(size, IntSize(img.width, img.height))
        if (box.width <= 0f || box.height <= 0f) return@Canvas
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

/** Rectangle occupied by an image of [image] size fitted (centred, aspect kept) in [container]. */
internal fun fitRect(container: Size, image: IntSize): Rect {
    if (image.width <= 0 || image.height <= 0 || container.width <= 0f || container.height <= 0f) {
        return Rect.Zero
    }
    val scale = min(container.width / image.width, container.height / image.height)
    val w = image.width * scale
    val h = image.height * scale
    val left = (container.width - w) / 2f
    val top = (container.height - h) / 2f
    return Rect(left, top, left + w, top + h)
}
