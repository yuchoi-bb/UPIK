package com.yuchoi.upik.editor

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.yuchoi.upik.core.color.Adjustments
import com.yuchoi.upik.core.color.FilterItem
import com.yuchoi.upik.core.color.FilterPresets
import com.yuchoi.upik.core.crop.CropAspect
import com.yuchoi.upik.core.crop.CropMath
import com.yuchoi.upik.core.crop.MarginFill
import com.yuchoi.upik.core.crop.CropRect
import com.yuchoi.upik.core.erase.BrushStroke
import com.yuchoi.upik.core.image.ExportFormat
import com.yuchoi.upik.core.resize.PixelSize
import com.yuchoi.upik.core.resize.ResizeMath
import com.yuchoi.upik.core.resize.ResizeSpec
import com.yuchoi.upik.core.strava.StickerColor
import com.yuchoi.upik.core.strava.StatsContent
import com.yuchoi.upik.core.strava.StravaActivity
import com.yuchoi.upik.core.strava.StravaStickerKind
import com.yuchoi.upik.core.strava.StravaStickerOptions
import com.yuchoi.upik.core.strava.render.GraphContent
import com.yuchoi.upik.core.update.AppUpdate
import com.yuchoi.upik.data.StickerAsset
import java.time.LocalDateTime

enum class EditorTool { FILTER, ADJUST, UPSCALE, ERASE, STICKER, CROP, RESIZE }

/** A sticker placed on the current photo. */
data class PlacedSticker(
    val id: Long,
    val path: String,
    val bitmap: Bitmap,
    val imageBitmap: ImageBitmap = bitmap.asImageBitmap(),
    val transform: StickerTransform = StickerTransform(),
    /** Set for stickers made from Strava data, so the layout can be saved as a template. */
    val stravaKind: StravaStickerKind? = null,
    val stravaColor: StickerColor? = null,
    /**
     * Overlay stickers (Strava, template PNGs) keep their place in the crop frame when the
     * frame is moved or changed; other stickers stay on the photo.
     */
    val followsFrame: Boolean = false,
    /** For stats stickers: what they show, so they can be laid out again when resized. */
    val content: StatsContent? = null,
    /**
     * For graph stickers: drawn again when resized so the text keeps its size and only the
     * graph grows. Graphs can also be stretched (their box aspect is in [StickerTransform.aspect]).
     */
    val graph: GraphContent? = null,
) {
    /** Height / width of the sticker box (a stretched graph may differ from its bitmap for a moment). */
    val aspect: Float get() = transform.aspect ?: (bitmap.height.toFloat() / bitmap.width.toFloat())

    fun withBitmap(newBitmap: Bitmap, newContent: StatsContent?): PlacedSticker =
        copy(bitmap = newBitmap, imageBitmap = newBitmap.asImageBitmap(), content = newContent)

    fun withGraphBitmap(newBitmap: Bitmap): PlacedSticker =
        copy(bitmap = newBitmap, imageBitmap = newBitmap.asImageBitmap())
}

/**
 * Margins added around the photo to fit a format without cropping ("여백 채우기").
 * [padding] is in pixels of the extended source; [ratio] the format it was made for.
 */
data class MarginInfo(val ratio: Float, val padding: MarginFill.Padding)

/**
 * Strava stickers just added (by a template or picked by hand). Until it is finished
 * (완료, another tool, saving), Back / 취소 takes them off again and restores the crop.
 */
data class StravaSession(
    val stickerIds: Set<Long>,
    val templateName: String?,
    val cropBefore: CropRect?,
    val cropAspectBefore: CropAspect,
    val resizeBefore: ResizeSpec,
    /** The added stickers or the crop were changed since; cancelling asks first. */
    val modified: Boolean = false,
) {
    fun touched(stickerId: Long?): StravaSession =
        if (!modified && stickerId != null && stickerId in stickerIds) copy(modified = true) else this

    fun changed(): StravaSession = if (modified) this else copy(modified = true)
}

data class UiMessage(
    val text: String,
    val savedUri: Uri? = null,
    val id: Long = System.nanoTime(),
)

/** Progress of the AI upscale (화질 개선). */
data class UpscaleUiState(
    val running: Boolean = false,
    val progress: Float = 0f,
    val factor: Int = 0,
    val error: String? = null,
    /** Total factor applied so far (e.g. 4 after ×4), null when not upscaled. */
    val appliedFactor: Int? = null,
    /** False once the photo was changed after the upscale (e.g. erased), so it can't be undone. */
    val canUndo: Boolean = true,
)

/** State of the AI eraser ("지우기"). */
data class EraseUiState(
    /** Painted, not yet erased strokes. */
    val strokes: List<BrushStroke> = emptyList(),
    /** Brush radius on screen, in dp. */
    val brushDp: Float = 28f,
    val running: Boolean = false,
    /** Number of erases that can be undone. */
    val undoCount: Int = 0,
    val error: String? = null,
)

enum class StravaStage { SETUP, LOGIN, LOADING, LIST, GENERATING, ERROR }

/** State of the "Strava 기록 스티커" dialog. Activity data lives only in memory. */
data class StravaUiState(
    val visible: Boolean = false,
    val stage: StravaStage = StravaStage.LOADING,
    val activities: List<StravaActivity> = emptyList(),
    /** Pages of activities loaded so far (newest first); scrolling to the end loads the next. */
    val pagesLoaded: Int = 0,
    val loadingMore: Boolean = false,
    /** Nothing older on Strava. */
    val endReached: Boolean = false,
    val moreError: String? = null,
    /** Activity whose time matches the photo's capture time. */
    val suggestedId: Long? = null,
    val selectedId: Long? = null,
    val options: StravaStickerOptions = StravaStickerOptions(),
    val error: String? = null,
    /** Where "다시 시도" goes from the error screen. */
    val retryStage: StravaStage = StravaStage.LIST,
    val templates: List<StravaTemplate> = StravaTemplates.builtIns,
    /** Selected template; null = pick stickers manually. */
    val templateId: String? = null,
    val clientId: String = "",
    /** Saved secret, kept in memory only so the user can check it (masked by default). */
    val clientSecret: String = "",
)

enum class UpdatePhase { AVAILABLE, DOWNLOADING, READY, FAILED }

/** A newer build was found; tracks its download/install progress. */
data class UpdatePrompt(
    val update: AppUpdate,
    val phase: UpdatePhase = UpdatePhase.AVAILABLE,
    val progress: Float = 0f,
    val apkPath: String? = null,
    val error: String? = null,
)

data class EditorState(
    val isLoading: Boolean = false,
    /** Edit-resolution source (≤ 4096px long edge). Null when no photo is open. */
    val source: Bitmap? = null,
    val originalWidth: Int = 0,
    val originalHeight: Int = 0,
    /** EXIF capture time of the photo (local time), used to suggest a Strava activity. */
    val captureTime: LocalDateTime? = null,
    /** Downscaled copy of [source] that the preview is rendered from. */
    val previewSource: Bitmap? = null,
    /** [previewSource] with the current colour settings applied (stickers are drawn live). */
    val preview: Bitmap? = null,
    val filters: List<FilterItem> = FilterPresets.items,
    val filterThumbs: Map<String, Bitmap> = emptyMap(),
    val filterId: String = FilterPresets.ORIGINAL_ID,
    val filterIntensity: Float = 1f,
    val adjust: Adjustments = Adjustments(),
    val stickerLibrary: List<StickerAsset> = emptyList(),
    val stickers: List<PlacedSticker> = emptyList(),
    val selectedStickerId: Long? = null,
    val resize: ResizeSpec = ResizeSpec.Original,
    val cropAspect: CropAspect = CropAspect.ORIGINAL,
    /** Crop frame relative to the whole image; null = no crop. Applied after stickers. */
    val crop: CropRect? = null,
    /**
     * Formats keep the whole photo and fill the missing space with its colours (true), or
     * cut the photo to the format (false).
     */
    val cropFill: Boolean = true,
    /** Margins currently added around the photo (then [source] is the extended photo). */
    val margin: MarginInfo? = null,
    /** Margins are being made. */
    val marginBusy: Boolean = false,
    val exportFormat: ExportFormat = ExportFormat.JPEG,
    val exportQuality: Int = 95,
    val tool: EditorTool = EditorTool.FILTER,
    val isSaving: Boolean = false,
    val message: UiMessage? = null,
    val strava: StravaUiState = StravaUiState(),
    val stravaSession: StravaSession? = null,
    val upscale: UpscaleUiState = UpscaleUiState(),
    val erase: EraseUiState = EraseUiState(),
    /** "이전" / "이후" (undo / redo of edits) are available. */
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val updatePrompt: UpdatePrompt? = null,
    /** Version the user chose to skip while editing; cleared when the photo is closed. */
    val skippedUpdateVersion: Int? = null,
) {
    val hasImage: Boolean get() = source != null

    val showUpdatePrompt: Boolean
        get() {
            val prompt = updatePrompt ?: return false
            if (prompt.update.versionCode == skippedUpdateVersion) return false
            // While a photo is being edited the download runs quietly; ask only once it is ready.
            if (hasImage && prompt.phase == UpdatePhase.DOWNLOADING) return false
            return true
        }

    /** Size of the (cropped) image before resizing. */
    val baseSize: PixelSize?
        get() = source?.let { src ->
            val c = crop
            if (c == null) {
                PixelSize(src.width, src.height)
            } else {
                val px = CropMath.toPixels(c, src.width, src.height, cropAspect.ratio)
                PixelSize(px.width, px.height)
            }
        }

    val outputSize: PixelSize?
        get() = baseSize?.let { ResizeMath.target(it.width, it.height, resize) }

    val selectedSticker: PlacedSticker?
        get() = stickers.firstOrNull { it.id == selectedStickerId }
}

/**
 * The parts of the editor that "이전" / "이후" bring back. Bitmaps compare by identity, so
 * a step is recorded only when something really changed.
 */
data class EditKey(
    val source: Bitmap?,
    val filterId: String,
    val filterIntensity: Float,
    val adjust: Adjustments,
    val stickers: List<PlacedSticker>,
    val resize: ResizeSpec,
    val cropAspect: CropAspect,
    val crop: CropRect?,
    val cropFill: Boolean,
    val margin: MarginInfo?,
) {
    companion object {
        fun of(s: EditorState) = EditKey(
            s.source, s.filterId, s.filterIntensity, s.adjust, s.stickers, s.resize,
            s.cropAspect, s.crop, s.cropFill, s.margin,
        )
    }
}

/** One step of the edit history: [key] plus what the view model keeps beside the state. */
class EditSnapshot(
    val key: EditKey,
    val previewSource: Bitmap?,
    val thumbBase: Bitmap?,
    val marginBase: Bitmap?,
    val marginBasePreview: Bitmap?,
    val marginBaseThumb: Bitmap?,
    val preUpscaleSource: Bitmap?,
    val upscale: UpscaleUiState,
)

/** Work in progress whose result shouldn't be split into history steps. */
val EditorState.isBusyForHistory: Boolean
    get() = isLoading || isSaving || upscale.running || marginBusy || erase.running
