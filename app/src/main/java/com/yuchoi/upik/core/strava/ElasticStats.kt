package com.yuchoi.upik.core.strava

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * What a stats sticker shows, kept so it can be laid out again when resized.
 * [width] is the width it was last drawn for, as a fraction of the visible area's width.
 */
data class StatsContent(
    /** Card row (left / centre / right) instead of the classic block. */
    val card: Boolean,
    val items: List<StatValue>,
    val color: StickerColor,
    val width: Float,
)

/**
 * Stats stickers resize like a row: the text grows slower than the sticker and the gaps
 * between the items take the rest, so a bigger sticker spreads the items further apart
 * (and a smaller one pulls them together before the text shrinks much).
 */
object ElasticStats {

    /** Text scale = (width / base width) ^ GROWTH. Below 1: gaps change faster than text. */
    const val GROWTH = 0.6

    private const val MIN_CANVAS = 160
    private const val MAX_CANVAS = 4800

    /** Width (fraction of the visible width) at which the text has its normal size. */
    fun baseWidth(card: Boolean): Float = if (card) 0.98f else 0.86f

    /** Bitmap pixels per visible-width unit (the card row is 1400 px at its base width). */
    private fun density(card: Boolean): Float = if (card) 1400f / 0.98f else 1300f

    fun textScale(card: Boolean, width: Float): Float =
        (width.coerceAtLeast(0.01f) / baseWidth(card)).toDouble().pow(GROWTH).toFloat().coerceAtMost(3f)

    fun canvasWidth(card: Boolean, width: Float): Int =
        (density(card) * width).roundToInt().coerceIn(MIN_CANVAS, MAX_CANVAS)

    fun isStats(kind: StravaStickerKind): Boolean =
        kind == StravaStickerKind.STATS || kind == StravaStickerKind.STATS_CARD

    /** Content of a stats sticker at its base width; null for other kinds. */
    fun contentFor(kind: StravaStickerKind, activity: StravaActivity, color: StickerColor): StatsContent? =
        when (kind) {
            StravaStickerKind.STATS ->
                StatsContent(false, StravaFormat.statsValues(activity), color, baseWidth(false))
            StravaStickerKind.STATS_CARD ->
                StatsContent(true, StravaFormat.cardStats(activity), color, baseWidth(true))
            else -> null
        }
}
