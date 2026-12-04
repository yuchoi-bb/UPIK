package com.yuchoi.upik.editor

import com.yuchoi.upik.core.crop.CropAspect
import com.yuchoi.upik.core.crop.CropRect
import com.yuchoi.upik.core.strava.StickerColor
import com.yuchoi.upik.core.strava.StravaStickerKind
import kotlin.math.max

/**
 * One slot in a template, placed relative to the visible area (crop frame): a Strava
 * sticker ([kind]) or a PNG from the sticker library ([assetPath], e.g. a logo).
 * For the route, [transform]'s width is the size of its longer side, so tall and wide
 * routes both fit the same box.
 */
data class TemplateItem(
    val kind: StravaStickerKind?,
    val transform: StickerTransform,
    val assetPath: String? = null,
)

/**
 * A saved arrangement of stickers: which Strava stickers (and PNGs), where, how big, which
 * colour and (optionally) which crop format. Contains no Strava data, only the layout.
 */
data class StravaTemplate(
    val id: String,
    val name: String,
    val color: StickerColor,
    val items: List<TemplateItem>,
    val cropAspect: CropAspect? = null,
    val builtIn: Boolean = false,
) {
    /** Strava stickers to make, in the template's order. */
    val kinds: List<StravaStickerKind> get() = items.mapNotNull { it.kind }.distinct()

    /** e.g. "종류·날짜 · 페이스 그래프 · 기록 한 줄 · PNG / 흰색 / 1:1" */
    val summary: String
        get() = buildList {
            add(items.joinToString(" · ") { it.kind?.label ?: "PNG" })
            add(color.label)
            cropAspect?.let { add(it.label) }
        }.joinToString(" / ")

    fun placementOf(kind: StravaStickerKind): StickerTransform? = items.firstOrNull { it.kind == kind }?.transform
}

object StravaTemplates {

    const val USER_PREFIX = "user:"

    /** Pre-selected until the user picks something else. */
    const val DEFAULT_ID = "builtin:card-pace"

    private fun at(cx: Float, cy: Float, width: Float) = StickerTransform(cx = cx, cy = cy, widthFrac = width)

    // Card layouts follow the user's reference shares (1:1): title high in the middle,
    // sport and date at the right, a full-width graph with a scale, stats along the bottom.
    private val TITLE_SLOT = at(0.5f, 0.218f, 0.9f)
    private val INFO_SLOT = at(0.739f, 0.458f, 0.5f) // text ends at 98.9 % of the width
    private val GRAPH_SLOT = at(0.5f, 0.751f, 0.98f)
    private val STATS_SLOT = at(0.5f, 0.94f, 0.98f)

    val builtIns: List<StravaTemplate> = listOf(
        StravaTemplate(
            id = DEFAULT_ID,
            name = "카드 · 페이스",
            color = StickerColor.WHITE,
            items = listOf(
                TemplateItem(StravaStickerKind.INFO, INFO_SLOT),
                TemplateItem(StravaStickerKind.PACE_CARD, GRAPH_SLOT),
                TemplateItem(StravaStickerKind.STATS_CARD, STATS_SLOT),
            ),
            cropAspect = CropAspect.SQUARE,
            builtIn = true,
        ),
        StravaTemplate(
            id = "builtin:card-route",
            name = "카드 · 경로",
            color = StickerColor.WHITE,
            items = listOf(
                TemplateItem(StravaStickerKind.TITLE, TITLE_SLOT),
                TemplateItem(StravaStickerKind.ROUTE, at(0.5f, 0.54f, 0.5f)),
                TemplateItem(StravaStickerKind.STATS_CARD, STATS_SLOT),
            ),
            cropAspect = CropAspect.SQUARE,
            builtIn = true,
        ),
        StravaTemplate(
            id = "builtin:card-hr",
            name = "카드 · 심박",
            color = StickerColor.WHITE,
            items = listOf(
                TemplateItem(StravaStickerKind.TITLE, TITLE_SLOT),
                TemplateItem(StravaStickerKind.INFO, INFO_SLOT),
                TemplateItem(StravaStickerKind.HEARTRATE_CARD, GRAPH_SLOT),
                TemplateItem(StravaStickerKind.STATS_CARD, STATS_SLOT),
            ),
            cropAspect = CropAspect.SQUARE,
            builtIn = true,
        ),
        StravaTemplate(
            id = "builtin:basic",
            name = "기본",
            color = StickerColor.WHITE,
            items = listOf(
                TemplateItem(StravaStickerKind.ROUTE, at(0.78f, 0.18f, 0.34f)),
                TemplateItem(StravaStickerKind.COMBINED, at(0.5f, 0.68f, 0.8f)),
                TemplateItem(StravaStickerKind.STATS, at(0.5f, 0.88f, 0.86f)),
            ),
            builtIn = true,
        ),
        StravaTemplate(
            id = "builtin:story",
            name = "스토리 9:16",
            color = StickerColor.WHITE,
            items = listOf(
                TemplateItem(StravaStickerKind.ROUTE, at(0.5f, 0.3f, 0.6f)),
                TemplateItem(StravaStickerKind.STATS, at(0.5f, 0.62f, 0.86f)),
                TemplateItem(StravaStickerKind.COMBINED, at(0.5f, 0.8f, 0.8f)),
            ),
            cropAspect = CropAspect.STORY_9_16,
            builtIn = true,
        ),
        StravaTemplate(
            id = "builtin:stats",
            name = "기록만",
            color = StickerColor.WHITE,
            items = listOf(TemplateItem(StravaStickerKind.STATS, at(0.5f, 0.9f, 0.86f))),
            builtIn = true,
        ),
    )

    /** Slot size → sticker width. The route's slot is its longer side ([aspect] = height / width). */
    fun widthForSlot(kind: StravaStickerKind?, slotWidth: Float, aspect: Float): Float =
        if (kind == StravaStickerKind.ROUTE) slotWidth / max(1f, aspect) else slotWidth

    /** Inverse of [widthForSlot], used when saving a layout. */
    fun slotForWidth(kind: StravaStickerKind?, width: Float, aspect: Float): Float =
        if (kind == StravaStickerKind.ROUTE) width * max(1f, aspect) else width

    /**
     * Template from the stickers on the photo ([placed]: image-space placements, bottom to
     * top). Positions are stored relative to the visible crop so the layout carries over to
     * other photos and crop formats. One slot per Strava kind (the latest placement wins).
     */
    fun fromPlaced(
        id: String,
        name: String,
        placed: List<TemplateItem>,
        color: StickerColor,
        crop: CropRect?,
        cropAspect: CropAspect?,
    ): StravaTemplate {
        val items = ArrayList<TemplateItem>()
        for (item in placed) {
            val relative = item.copy(transform = StickerGeometry.toCropSpace(item.transform, crop))
            val kind = item.kind
            val existing = if (kind == null) -1 else items.indexOfFirst { it.kind == kind }
            if (existing >= 0) items[existing] = relative else items += relative
        }
        return StravaTemplate(
            id = id,
            name = name,
            color = color,
            items = items,
            cropAspect = cropAspect?.takeIf { it.ratio != null },
        )
    }
}
