package com.yuchoi.upik.editor

import com.yuchoi.upik.core.crop.CropAspect
import com.yuchoi.upik.core.crop.CropRect
import com.yuchoi.upik.core.strava.StickerColor
import com.yuchoi.upik.core.strava.StravaStickerKind

/** One sticker slot in a template, placed relative to the visible area (crop frame). */
data class TemplateItem(val kind: StravaStickerKind, val transform: StickerTransform)

/**
 * A saved arrangement of Strava stickers: which stickers, where, how big, which colour and
 * (optionally) which crop format. Contains no Strava data, only the layout.
 */
data class StravaTemplate(
    val id: String,
    val name: String,
    val color: StickerColor,
    val items: List<TemplateItem>,
    val cropAspect: CropAspect? = null,
    val builtIn: Boolean = false,
) {
    /** Stickers to make, in the template's order. */
    val kinds: List<StravaStickerKind> get() = items.map { it.kind }.distinct()

    /** e.g. "경로 · 고도+심박 · 기록 / 흰색 / 9:16" */
    val summary: String
        get() = buildList {
            add(items.joinToString(" · ") { it.kind.label })
            add(color.label)
            cropAspect?.let { add(it.label) }
        }.joinToString(" / ")

    fun placementOf(kind: StravaStickerKind): StickerTransform? = items.firstOrNull { it.kind == kind }?.transform
}

object StravaTemplates {

    const val USER_PREFIX = "user:"

    val builtIns: List<StravaTemplate> = listOf(
        StravaTemplate(
            id = "builtin:basic",
            name = "기본",
            color = StickerColor.WHITE,
            items = listOf(
                TemplateItem(StravaStickerKind.ROUTE, StickerTransform(cx = 0.78f, cy = 0.18f, widthFrac = 0.34f)),
                TemplateItem(StravaStickerKind.COMBINED, StickerTransform(cx = 0.5f, cy = 0.68f, widthFrac = 0.8f)),
                TemplateItem(StravaStickerKind.STATS, StickerTransform(cx = 0.5f, cy = 0.88f, widthFrac = 0.86f)),
            ),
            builtIn = true,
        ),
        StravaTemplate(
            id = "builtin:story",
            name = "스토리 9:16",
            color = StickerColor.WHITE,
            items = listOf(
                TemplateItem(StravaStickerKind.ROUTE, StickerTransform(cx = 0.5f, cy = 0.3f, widthFrac = 0.6f)),
                TemplateItem(StravaStickerKind.STATS, StickerTransform(cx = 0.5f, cy = 0.62f, widthFrac = 0.86f)),
                TemplateItem(StravaStickerKind.COMBINED, StickerTransform(cx = 0.5f, cy = 0.8f, widthFrac = 0.8f)),
            ),
            cropAspect = CropAspect.STORY_9_16,
            builtIn = true,
        ),
        StravaTemplate(
            id = "builtin:stats",
            name = "기록만",
            color = StickerColor.WHITE,
            items = listOf(
                TemplateItem(StravaStickerKind.STATS, StickerTransform(cx = 0.5f, cy = 0.9f, widthFrac = 0.86f)),
            ),
            builtIn = true,
        ),
    )

    /**
     * Template from the Strava stickers on the photo. Positions are stored relative to the
     * visible crop so the layout carries over to other photos and crop formats.
     */
    fun fromPlaced(
        id: String,
        name: String,
        placed: List<Pair<StravaStickerKind, StickerTransform>>,
        color: StickerColor,
        crop: CropRect?,
        cropAspect: CropAspect?,
    ): StravaTemplate = StravaTemplate(
        id = id,
        name = name,
        color = color,
        // One slot per kind; with duplicates the most recently added sticker wins.
        items = placed.associate { it }.map { (kind, t) -> TemplateItem(kind, StickerGeometry.toCropSpace(t, crop)) },
        cropAspect = cropAspect?.takeIf { it.ratio != null },
    )
}
