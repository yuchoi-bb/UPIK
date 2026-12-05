package com.yuchoi.upik.editor

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.yuchoi.upik.BuildConfig
import com.yuchoi.upik.core.color.Adjustments
import com.yuchoi.upik.core.color.ColorPipeline
import com.yuchoi.upik.core.color.FilterItem
import com.yuchoi.upik.core.color.FilterPresets
import com.yuchoi.upik.core.color.Lut3D
import com.yuchoi.upik.core.crop.CropAspect
import com.yuchoi.upik.core.crop.CropMath
import com.yuchoi.upik.core.crop.CropRect
import com.yuchoi.upik.core.crop.MarginFill
import com.yuchoi.upik.core.image.BitmapIO
import com.yuchoi.upik.core.image.BitmapOps
import com.yuchoi.upik.core.image.ExportFormat
import com.yuchoi.upik.core.image.ImageRenderer
import com.yuchoi.upik.core.resize.ResizeSpec
import com.yuchoi.upik.core.strava.ActivityMatcher
import com.yuchoi.upik.core.strava.ActivityPaging
import com.yuchoi.upik.core.strava.ElasticStats
import com.yuchoi.upik.core.strava.GraphLayout
import com.yuchoi.upik.core.strava.StatsContent
import com.yuchoi.upik.core.strava.StickerColor
import com.yuchoi.upik.core.strava.StravaStickerKind
import com.yuchoi.upik.core.strava.render.GraphContent
import com.yuchoi.upik.core.strava.render.StravaStickerBuilder
import com.yuchoi.upik.core.strava.render.StravaStickerRenderer
import com.yuchoi.upik.core.update.UpdateMath
import com.yuchoi.upik.core.upscale.OnnxUpscaler
import com.yuchoi.upik.core.erase.ErasePatch
import com.yuchoi.upik.core.erase.OnnxEraser
import com.yuchoi.upik.core.erase.BrushStroke
import com.yuchoi.upik.data.LutRepository
import com.yuchoi.upik.data.StickerAsset
import com.yuchoi.upik.data.StickerRepository
import com.yuchoi.upik.data.strava.StravaRepository
import com.yuchoi.upik.data.strava.TemplateRepository
import com.yuchoi.upik.data.update.UpdateRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt
import java.util.concurrent.atomic.AtomicLong

@OptIn(FlowPreview::class)
class EditorViewModel(application: Application) : AndroidViewModel(application) {

    private val stickerRepo = StickerRepository(application)
    private val lutRepo = LutRepository(application)
    private val updateRepo = UpdateRepository(application, BuildConfig.UPDATE_REPO)
    private val stravaRepo = StravaRepository(application)
    private val templateRepo = TemplateRepository(application)

    @Volatile
    private var lastUpdateCheck = 0L
    private var updateCheckJob: Job? = null
    private var downloadJob: Job? = null

    private val _state = MutableStateFlow(EditorState())
    val state: StateFlow<EditorState> = _state.asStateFlow()

    private var previewJob: Job? = null
    private var thumbsJob: Job? = null
    private val previewVersion = AtomicLong(0)
    private var thumbBase: Bitmap? = null
    private var nextStickerId = 1L

    private var upscaler: OnnxUpscaler? = null
    private var upscaleJob: Job? = null
    /** Source before the first upscale, for "되돌리기". */
    private var preUpscaleSource: Bitmap? = null

    /** The photo itself (and its preview/thumbnail base) while margins are added around it. */
    private var marginBase: Bitmap? = null
    private var marginBasePreview: Bitmap? = null
    private var marginBaseThumb: Bitmap? = null
    private var marginJob: Job? = null

    private var eraser: OnnxEraser? = null
    private var eraseJob: Job? = null
    /** Original pixels of each erase, newest last, for "지우기 되돌리기". */
    private val eraseHistory = ArrayDeque<ErasePatch>()

    /** Edit history for "이전" / "이후": [current] is what is on screen now. */
    private val undoStack = ArrayDeque<EditSnapshot>()
    private val redoStack = ArrayDeque<EditSnapshot>()
    private var current: EditSnapshot? = null

    init {
        // Every edit that stays put for a moment becomes a step (a slider drag or a pinch
        // counts once, not for every frame). Changes made by "이전" / "이후" match [current]
        // and are skipped.
        viewModelScope.launch {
            _state
                .map { s -> if (s.hasImage && !s.isBusyForHistory) EditKey.of(s) else null }
                .distinctUntilChanged()
                .debounce(HISTORY_SETTLE_MS)
                .collect { key -> if (key != null) recordStep(key) }
        }
    }

    private fun recordStep(key: EditKey) {
        val now = current
        if (now != null && now.key == key) return
        val snapshot = EditSnapshot(
            key = key,
            previewSource = _state.value.previewSource,
            thumbBase = thumbBase,
            marginBase = marginBase,
            marginBasePreview = marginBasePreview,
            marginBaseThumb = marginBaseThumb,
            preUpscaleSource = preUpscaleSource,
            upscale = _state.value.upscale.copy(running = false, progress = 0f, error = null),
        )
        if (now != null) {
            undoStack.addLast(now)
            while (undoStack.size > MAX_HISTORY) undoStack.removeFirst()
            redoStack.clear()
        }
        current = snapshot
        publishHistory()
    }

    /** "이전": goes back one edit. */
    fun undo() {
        if (_state.value.isBusyForHistory) return
        val target = undoStack.removeLastOrNull() ?: return
        current?.let { redoStack.addLast(it) }
        restore(target)
    }

    /** "이후": does again what "이전" took back. */
    fun redo() {
        if (_state.value.isBusyForHistory) return
        val target = redoStack.removeLastOrNull() ?: return
        current?.let { undoStack.addLast(it) }
        restore(target)
    }

    private fun restore(target: EditSnapshot) {
        val s = _state.value
        current = target
        marginJob?.cancel()
        resetErase()
        thumbBase = target.thumbBase
        marginBase = target.marginBase
        marginBasePreview = target.marginBasePreview
        marginBaseThumb = target.marginBaseThumb
        preUpscaleSource = target.preUpscaleSource
        val k = target.key
        val sourceChanged = s.source !== k.source
        _state.update {
            it.copy(
                source = k.source,
                previewSource = target.previewSource,
                preview = if (sourceChanged) target.previewSource else it.preview,
                filterThumbs = if (sourceChanged) emptyMap() else it.filterThumbs,
                filterId = k.filterId,
                filterIntensity = k.filterIntensity,
                adjust = k.adjust,
                stickers = k.stickers,
                selectedStickerId = it.selectedStickerId?.takeIf { id -> k.stickers.any { st -> st.id == id } },
                resize = k.resize,
                cropAspect = k.cropAspect,
                crop = k.crop,
                cropFill = k.cropFill,
                margin = k.margin,
                upscale = target.upscale,
                stravaSession = null,
            )
        }
        publishHistory()
        requestPreview()
        if (sourceChanged) buildThumbnails(_state.value.filters)
    }

    private fun clearHistory() {
        undoStack.clear()
        redoStack.clear()
        current = null
        publishHistory()
    }

    private fun publishHistory() {
        _state.update { it.copy(canUndo = undoStack.isNotEmpty(), canRedo = redoStack.isNotEmpty()) }
    }

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val custom = runCatching { lutRepo.list() }.getOrDefault(emptyList())
            val library = runCatching { stickerRepo.list() }.getOrDefault(emptyList())
            val templates = StravaTemplates.builtIns + runCatching { templateRepo.list() }.getOrDefault(emptyList())
            val lastUsed = when (val stored = runCatching { templateRepo.lastUsedId }.getOrNull()) {
                null -> StravaTemplates.DEFAULT_ID
                TemplateRepository.MANUAL -> null
                else -> stored.takeIf { id -> templates.any { it.id == id } } ?: StravaTemplates.DEFAULT_ID
            }
            val color = templates.firstOrNull { it.id == lastUsed }?.color
            _state.update {
                it.copy(
                    filters = FilterPresets.items + custom,
                    stickerLibrary = library,
                    strava = it.strava.copy(
                        templates = templates,
                        templateId = lastUsed,
                        options = if (color != null) it.strava.options.copy(color = color) else it.strava.options,
                    ),
                )
            }
        }
    }

    // ---------------------------------------------------------------- photo

    fun openImage(uri: Uri) {
        previewJob?.cancel()
        thumbsJob?.cancel()
        upscaleJob?.cancel()
        preUpscaleSource = null
        clearMarginBase()
        resetErase()
        clearHistory()
        _state.update { it.copy(isLoading = true) }
        viewModelScope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) { BitmapIO.decodeForEdit(getApplication<Application>(), uri) }
                val preview = withContext(Dispatchers.Default) {
                    BitmapOps.downscaleToLongEdge(loaded.bitmap, BitmapIO.PREVIEW_EDGE)
                }
                thumbBase = withContext(Dispatchers.Default) {
                    BitmapOps.downscaleToLongEdge(preview, THUMB_EDGE)
                }
                _state.update {
                    it.copy(
                        isLoading = false,
                        source = loaded.bitmap,
                        originalWidth = loaded.originalWidth,
                        originalHeight = loaded.originalHeight,
                        captureTime = loaded.captureTime,
                        previewSource = preview,
                        preview = preview,
                        filterThumbs = emptyMap(),
                        filterId = FilterPresets.ORIGINAL_ID,
                        filterIntensity = 1f,
                        adjust = Adjustments(),
                        stickers = emptyList(),
                        selectedStickerId = null,
                        resize = ResizeSpec.Original,
                        cropAspect = CropAspect.ORIGINAL,
                        crop = null,
                        margin = null,
                        marginBusy = false,
                        upscale = UpscaleUiState(),
                        erase = EraseUiState(brushDp = it.erase.brushDp),
                        tool = EditorTool.FILTER,
                        stravaSession = null,
                    )
                }
                buildThumbnails(_state.value.filters)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                _state.update { it.copy(isLoading = false, message = UiMessage(errorText("사진을 열 수 없어요", t))) }
            }
        }
    }

    fun closeImage() {
        previewJob?.cancel()
        thumbsJob?.cancel()
        upscaleJob?.cancel()
        preUpscaleSource = null
        clearMarginBase()
        resetErase()
        clearHistory()
        thumbBase = null
        _state.update {
            it.copy(
                source = null,
                previewSource = null,
                preview = null,
                filterThumbs = emptyMap(),
                stickers = emptyList(),
                selectedStickerId = null,
                stravaSession = null,
                upscale = UpscaleUiState(),
                margin = null,
                marginBusy = false,
                // A skipped update is offered again once editing is finished.
                skippedUpdateVersion = null,
            )
        }
    }

    // ---------------------------------------------------------------- Strava stickers

    fun openStrava() {
        updateStrava { it.copy(visible = true, stage = StravaStage.LOADING, error = null) }
        viewModelScope.launch(Dispatchers.IO) {
            val id = stravaRepo.clientId.orEmpty()
            val secret = stravaRepo.clientSecret.orEmpty()
            updateStrava { it.copy(clientId = id, clientSecret = secret) }
            when {
                !stravaRepo.hasCredentials -> updateStrava { it.copy(stage = StravaStage.SETUP) }
                !stravaRepo.isConnected -> updateStrava { it.copy(stage = StravaStage.LOGIN) }
                else -> loadStravaActivities()
            }
        }
    }

    fun closeStrava() = updateStrava { it.copy(visible = false) }

    fun saveStravaCredentials(clientId: String, clientSecret: String) {
        val id = clientId.trim()
        val secret = clientSecret.trim()
        if (id.isEmpty() || !id.all { it.isDigit() }) {
            updateStrava { it.copy(error = "Client ID는 숫자로 된 값이에요") }
            return
        }
        if (secret.length < 20) {
            updateStrava { it.copy(error = "Client Secret을 다시 확인해 주세요") }
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            stravaRepo.saveCredentials(id, secret)
            updateStrava { it.copy(stage = StravaStage.LOGIN, error = null, clientId = id, clientSecret = secret) }
        }
    }

    fun editStravaCredentials() = updateStrava { it.copy(stage = StravaStage.SETUP, error = null) }

    /** URI to open for Strava login, or null (with an error shown) if it cannot be built. */
    fun stravaAuthorizeUri(): Uri? = try {
        stravaRepo.authorizeUri()
    } catch (e: Exception) {
        updateStrava { it.copy(stage = StravaStage.ERROR, error = e.message, retryStage = StravaStage.SETUP) }
        null
    }

    /** Called with the `upik://localhost?...` redirect after the user approves on Strava. */
    fun handleStravaRedirect(uri: Uri) {
        updateStrava { it.copy(visible = true, stage = StravaStage.LOADING, error = null) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                stravaRepo.completeAuthorization(uri)
                loadStravaActivities()
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                updateStrava {
                    it.copy(stage = StravaStage.ERROR, error = errorText("Strava 로그인 실패", t), retryStage = StravaStage.LOGIN)
                }
            }
        }
    }

    fun retryStrava() {
        when (_state.value.strava.retryStage) {
            StravaStage.SETUP -> updateStrava { it.copy(stage = StravaStage.SETUP, error = null) }
            StravaStage.LOGIN -> updateStrava { it.copy(stage = StravaStage.LOGIN, error = null) }
            else -> {
                updateStrava { it.copy(stage = StravaStage.LOADING, error = null) }
                viewModelScope.launch(Dispatchers.IO) { loadStravaActivities() }
            }
        }
    }

    fun selectStravaActivity(id: Long) = updateStrava { it.copy(selectedId = id) }

    /** null = choose stickers manually. Picking a template also picks its colour (changeable). */
    fun selectStravaTemplate(id: String?) = updateStrava { s ->
        val color = s.templates.firstOrNull { it.id == id }?.color ?: s.options.color
        s.copy(templateId = id, options = s.options.copy(color = color))
    }

    fun deleteStravaTemplate(id: String) {
        if (!id.startsWith(StravaTemplates.USER_PREFIX)) return
        viewModelScope.launch(Dispatchers.IO) {
            templateRepo.delete(id)
            updateStrava { s ->
                s.copy(
                    templates = s.templates.filterNot { it.id == id },
                    templateId = if (s.templateId == id) null else s.templateId,
                )
            }
        }
    }

    /** Saves the Strava stickers on the photo (positions, sizes, colour, crop format) as a template. */
    fun saveStravaTemplate(name: String) {
        val s = _state.value
        val library = s.stickerLibrary.map { it.path }.toSet()
        val placed = s.stickers.mapNotNull { p ->
            val kind = p.stravaKind
            val t = p.transform.copy(widthFrac = StravaTemplates.slotForWidth(kind, p.transform.widthFrac, p.aspect))
            when {
                kind != null -> TemplateItem(kind, t)
                p.path in library -> TemplateItem(null, t, assetPath = p.path)
                else -> null
            }
        }
        if (placed.none { it.kind != null }) {
            _state.update { it.copy(message = UiMessage("저장할 Strava 스티커가 없어요")) }
            return
        }
        val template = StravaTemplates.fromPlaced(
            id = StravaTemplates.USER_PREFIX + System.currentTimeMillis(),
            name = name.trim().ifBlank { "내 템플릿" },
            placed = placed,
            color = s.stickers.firstNotNullOfOrNull { it.stravaColor } ?: StickerColor.WHITE,
            crop = s.crop,
            cropAspect = s.cropAspect,
        )
        viewModelScope.launch(Dispatchers.IO) {
            templateRepo.save(template)
            templateRepo.lastUsedId = template.id
            _state.update {
                it.copy(
                    strava = it.strava.copy(templates = it.strava.templates + template, templateId = template.id),
                    message = UiMessage("템플릿 '${template.name}'을(를) 저장했어요"),
                )
            }
        }
    }

    /** Sets the selected sticker's width as a fraction of the photo width. */
    fun setSelectedStickerSize(widthFrac: Float) {
        _state.update { s ->
            s.copy(
                stickers = s.stickers.map {
                    if (it.id == s.selectedStickerId) {
                        it.copy(
                            transform = it.transform.copy(
                                widthFrac = widthFrac.coerceIn(StickerGeometry.MIN_WIDTH, StickerGeometry.MAX_WIDTH),
                            ),
                        )
                    } else {
                        it
                    }
                },
                stravaSession = s.stravaSession?.touched(s.selectedStickerId),
            )
        }
        _state.value.selectedStickerId?.let { scheduleRelayout(it) }
    }

    fun toggleStravaSticker(kind: StravaStickerKind) = updateStrava { it.copy(options = it.options.toggled(kind)) }

    fun setStravaColor(color: StickerColor) = updateStrava { it.copy(options = it.options.copy(color = color)) }

    fun disconnectStrava() {
        viewModelScope.launch(Dispatchers.IO) {
            stravaRepo.disconnect()
            updateStrava { it.copy(stage = StravaStage.LOGIN, activities = emptyList(), error = null) }
        }
    }

    /** Fetches the selected activity's streams, renders the chosen stickers and places them. */
    fun generateStravaStickers() {
        val s = _state.value
        if (!s.hasImage) return
        val activity = s.strava.activities.firstOrNull { it.id == s.strava.selectedId } ?: return
        val template = s.strava.templates.firstOrNull { it.id == s.strava.templateId }
        val kinds = template?.kinds ?: s.strava.options.kinds()
        val color = s.strava.options.color
        if (kinds.isEmpty()) return
        updateStrava { it.copy(stage = StravaStage.GENERATING, error = null) }
        viewModelScope.launch {
            try {
                val needStreams = kinds.any { it.needsStreams }
                val streams = if (needStreams) withContext(Dispatchers.IO) { stravaRepo.streams(activity.id) } else null
                val result = withContext(Dispatchers.Default) {
                    StravaStickerBuilder.build(activity, streams, kinds, color)
                }
                // PNGs saved in the template (a logo, ...) come from the sticker library.
                val assets: Map<String, Bitmap> = withContext(Dispatchers.IO) {
                    template?.items.orEmpty().mapNotNull { it.assetPath }.distinct().mapNotNull { path ->
                        runCatching { path to stickerRepo.loadFull(path) }.getOrNull()
                    }.toMap()
                }
                val skippedNote = if (result.skipped.isEmpty()) {
                    ""
                } else {
                    " (${result.skipped.joinToString { it.label }} 데이터 없음)"
                }
                val made = result.stickers.toMap()
                val slots: List<StickerSlot> = if (template != null) {
                    template.items.mapNotNull { item ->
                        val kind = item.kind
                        val asset = item.assetPath
                        when {
                            kind != null -> made[kind]?.let {
                                StickerSlot(kind, "strava:${activity.id}:${kind.name}", it, item.transform, graph = result.graphs[kind])
                            }
                            asset != null -> assets[asset]?.let { StickerSlot(null, asset, it, item.transform) }
                            else -> null
                        }
                    }
                } else {
                    val frameAspect = s.source?.let { src ->
                        val c = s.crop
                        (src.height * (c?.height ?: 1f)) / (src.width * (c?.width ?: 1f))
                    } ?: 1f
                    result.stickers.map { (kind, bitmap) ->
                        StickerSlot(
                            kind, "strava:${activity.id}:${kind.name}", bitmap, defaultStravaTransform(kind, frameAspect),
                            graph = result.graphs[kind],
                        )
                    }
                }
                // Stats stickers are laid out for their slot width (wider = items further apart);
                // graphs saved stretched in a template are drawn at that shape.
                val laidOut: List<StickerSlot> = withContext(Dispatchers.Default) {
                    slots.map { slot ->
                        val graph = slot.graph
                        if (graph != null) {
                            val aspect = slot.transform.aspect ?: return@map slot
                            // Default (full-width) graphs get more pixels so the text keeps the
                            // size it had on the old, narrower graphs.
                            val w = if (template == null) {
                                (DEFAULT_GRAPH_PX_PER_WIDTH * slot.transform.widthFrac).roundToInt()
                            } else {
                                slot.bitmap.width
                            }
                            val h = (w * aspect).roundToInt().coerceIn(graph.minHeightPx, GraphLayout.MAX_PX)
                            return@map slot.copy(bitmap = graph.render(w, h))
                        }
                        val content = slot.kind?.let { ElasticStats.contentFor(it, activity, color) }
                        if (content == null) {
                            slot
                        } else {
                            val width = slot.transform.widthFrac
                            val bitmap = if (abs(width - content.width) < 1e-3f) {
                                slot.bitmap
                            } else {
                                StravaStickerRenderer.elasticStats(content.copy(width = width), width)
                            }
                            slot.copy(bitmap = bitmap, content = content.copy(width = width))
                        }
                    }
                }
                if (laidOut.none { it.kind != null }) {
                    updateStrava { it.copy(stage = StravaStage.LIST, error = "만들 수 있는 스티커가 없어요$skippedNote") }
                    return@launch
                }
                val ids = laidOut.map { nextStickerId++ }
                templateRepo.lastUsedId = template?.id ?: TemplateRepository.MANUAL
                _state.update { st ->
                    // A template with a crop format applies it first; positions are relative to it.
                    var crop = st.crop
                    var cropAspect = st.cropAspect
                    var resize = st.resize
                    val wanted = template?.cropAspect
                    val ratio = wanted?.ratio
                    val src = st.source
                    if (wanted != null && ratio != null && wanted != st.cropAspect && src != null) {
                        crop = CropMath.initial(src.width, src.height, ratio)
                        cropAspect = wanted
                        if (resize == ResizeSpec.Original) resize = ResizeSpec.INSTAGRAM
                    }
                    val placed = laidOut.mapIndexed { i, slot ->
                        val aspect = slot.bitmap.height.toFloat() / slot.bitmap.width
                        val width = StravaTemplates.widthForSlot(slot.kind, slot.transform.widthFrac, aspect)
                        // Graphs keep their own box shape (they can be stretched); others follow the image.
                        val t = slot.transform.copy(widthFrac = width, aspect = if (slot.graph != null) aspect else null)
                        PlacedSticker(
                            id = ids[i],
                            path = slot.path,
                            bitmap = slot.bitmap,
                            transform = StickerGeometry.fromCropSpace(t, crop),
                            stravaKind = slot.kind,
                            stravaColor = if (slot.kind != null) color else null,
                            followsFrame = true,
                            content = slot.content,
                            // Bitmap pixels per visible width stay fixed → the text keeps its size.
                            graph = slot.graph?.withDensity(slot.bitmap.width / width),
                        )
                    }
                    st.copy(
                        crop = crop,
                        cropAspect = cropAspect,
                        resize = resize,
                        stickers = keepInFrame(st.stickers, st.crop, crop) + placed,
                        selectedStickerId = placed.last().id,
                        tool = EditorTool.STICKER,
                        stravaSession = StravaSession(
                            stickerIds = placed.map { it.id }.toSet(),
                            templateName = template?.name,
                            cropBefore = st.crop,
                            cropAspectBefore = st.cropAspect,
                            resizeBefore = st.resize,
                        ),
                        strava = st.strava.copy(visible = false, stage = StravaStage.LIST),
                        message = UiMessage(
                            "Strava 스티커 ${placed.count { it.stravaKind != null }}개를 붙였어요" +
                                (template?.let { " · 템플릿 '${it.name}'" } ?: "") + skippedNote,
                        ),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: StravaRepository.NotConnectedException) {
                updateStrava { it.copy(stage = StravaStage.LOGIN, error = e.message) }
            } catch (t: Throwable) {
                updateStrava {
                    it.copy(stage = StravaStage.ERROR, error = errorText("스티커를 만들지 못했어요", t), retryStage = StravaStage.LIST)
                }
            }
        }
    }

    /** A sticker about to be placed: Strava [kind] (null for a PNG), crop-relative slot. */
    private data class StickerSlot(
        val kind: StravaStickerKind?,
        val path: String,
        val bitmap: Bitmap,
        val transform: StickerTransform,
        val content: StatsContent? = null,
        val graph: GraphContent? = null,
    )

    /**
     * Back / 취소 after adding Strava stickers: takes them off again and restores the crop
     * from before, keeping the photo and everything else; the template list opens again.
     */
    fun cancelStravaSession() {
        _state.update { s ->
            val session = s.stravaSession ?: return@update s
            val remaining = s.stickers.filterNot { it.id in session.stickerIds }
            s.copy(
                stickers = keepInFrame(remaining, s.crop, session.cropBefore),
                crop = session.cropBefore,
                cropAspect = session.cropAspectBefore,
                resize = session.resizeBefore,
                selectedStickerId = null,
                stravaSession = null,
                strava = if (s.strava.activities.isNotEmpty()) {
                    s.strava.copy(visible = true, stage = StravaStage.LIST, error = null)
                } else {
                    s.strava
                },
            )
        }
    }

    /** 완료: keeps the added Strava stickers. */
    fun finishStravaSession() {
        _state.update { it.copy(stravaSession = null, selectedStickerId = null) }
    }

    private val relayoutJobs = HashMap<Long, Job>()

    /**
     * Lays a stats sticker out again for its current size: a bigger sticker gets slightly
     * bigger text and much wider gaps. Graph stickers are drawn again at their new size with
     * the same text size, so only the graph grows or stretches. Keeps going while the size
     * changes (pinch, handles).
     */
    private fun scheduleRelayout(id: Long) {
        if (relayoutJobs[id]?.isActive == true) return
        relayoutJobs[id] = viewModelScope.launch {
            while (true) {
                val s = _state.value
                val sticker = s.stickers.firstOrNull { it.id == id } ?: break
                val width = sticker.transform.widthFrac / (s.crop?.width ?: 1f)
                val graph = sticker.graph
                if (graph != null) {
                    val (w, h) = GraphLayout.canvasSize(
                        graph.pxPerWidth, width, sticker.aspect, graph.minWidthPx, graph.minHeightPx,
                    )
                    if (abs(w - sticker.bitmap.width) <= 1 && abs(h - sticker.bitmap.height) <= 1) break
                    val bitmap = withContext(Dispatchers.Default) { graph.render(w, h) }
                    _state.update { st ->
                        st.copy(stickers = st.stickers.map { if (it.id == id) it.withGraphBitmap(bitmap) else it })
                    }
                    continue
                }
                val content = sticker.content ?: break
                if (abs(width - content.width) < 0.002f) break
                val next = content.copy(width = width)
                val bitmap = withContext(Dispatchers.Default) { StravaStickerRenderer.elasticStats(next, width) }
                _state.update { st ->
                    st.copy(stickers = st.stickers.map { if (it.id == id) it.withBitmap(bitmap, next) else it })
                }
            }
            relayoutJobs.remove(id)
        }
    }

    /** Blocking; call on Dispatchers.IO. */
    private fun loadStravaActivities() {
        try {
            val list = stravaRepo.recentActivities(page = 1)
            val suggested = ActivityMatcher.bestMatch(list, _state.value.captureTime)
            updateStrava {
                it.copy(
                    stage = StravaStage.LIST,
                    activities = list,
                    pagesLoaded = 1,
                    loadingMore = false,
                    endReached = ActivityPaging.isLast(list, StravaRepository.PAGE_SIZE),
                    moreError = null,
                    suggestedId = suggested?.id,
                    selectedId = suggested?.id ?: list.firstOrNull()?.id,
                    error = null,
                )
            }
        } catch (e: StravaRepository.NotConnectedException) {
            updateStrava { it.copy(stage = StravaStage.LOGIN, error = e.message) }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            updateStrava {
                it.copy(stage = StravaStage.ERROR, error = errorText("기록을 불러오지 못했어요", t), retryStage = StravaStage.LIST)
            }
        }
    }

    /** Scrolled to the end of the activity list: loads the next (older) page. */
    fun loadMoreStravaActivities() {
        val s = _state.value.strava
        if (s.loadingMore || s.endReached || s.stage != StravaStage.LIST || s.pagesLoaded == 0) return
        val next = s.pagesLoaded + 1
        updateStrava { it.copy(loadingMore = true, moreError = null) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val page = stravaRepo.recentActivities(page = next)
                val photoTime = _state.value.captureTime
                updateStrava { st ->
                    val all = ActivityPaging.merge(st.activities, page)
                    st.copy(
                        activities = all,
                        pagesLoaded = next,
                        loadingMore = false,
                        endReached = ActivityPaging.isLast(page, StravaRepository.PAGE_SIZE),
                        // An older photo may match an activity further back.
                        suggestedId = st.suggestedId ?: ActivityMatcher.bestMatch(all, photoTime)?.id,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: StravaRepository.NotConnectedException) {
                updateStrava { it.copy(loadingMore = false, stage = StravaStage.LOGIN, error = e.message) }
            } catch (t: Throwable) {
                updateStrava { it.copy(loadingMore = false, moreError = errorText("이전 기록을 불러오지 못했어요", t)) }
            }
        }
    }

    private fun updateStrava(transform: (StravaUiState) -> StravaUiState) {
        _state.update { it.copy(strava = transform(it.strava)) }
    }

    /**
     * Default spots: route top-right, graphs mid, numbers at the bottom. Graphs span the whole
     * visible width; their height is a share of the visible height (so a wide photo gets
     * flatter graphs that still don't run into each other). [frameAspect] = visible h / w.
     */
    private fun defaultStravaTransform(kind: StravaStickerKind, frameAspect: Float): StickerTransform {
        // Graph height as a fraction of the visible height.
        fun graph(cy: Float, heightShare: Float) =
            StickerTransform(cx = 0.5f, cy = cy, widthFrac = 1f, aspect = heightShare * frameAspect)
        return when (kind) {
            StravaStickerKind.ELEVATION -> graph(0.56f, 0.15f)
            StravaStickerKind.HEARTRATE -> graph(0.73f, 0.15f)
            StravaStickerKind.PACE -> graph(0.39f, 0.15f)
            StravaStickerKind.COMBINED, StravaStickerKind.PACE_HEART -> graph(0.66f, 0.24f)
            else -> defaultStravaTransform(kind)
        }
    }

    private fun defaultStravaTransform(kind: StravaStickerKind): StickerTransform = when (kind) {
        StravaStickerKind.ROUTE -> StickerTransform(cx = 0.76f, cy = 0.2f, widthFrac = 0.34f)
        StravaStickerKind.ELEVATION -> StickerTransform(cx = 0.5f, cy = 0.56f, widthFrac = 0.62f)
        StravaStickerKind.HEARTRATE -> StickerTransform(cx = 0.5f, cy = 0.73f, widthFrac = 0.62f)
        StravaStickerKind.COMBINED, StravaStickerKind.PACE_HEART -> StickerTransform(cx = 0.5f, cy = 0.66f, widthFrac = 0.8f)
        StravaStickerKind.PACE -> StickerTransform(cx = 0.5f, cy = 0.39f, widthFrac = 0.62f)
        StravaStickerKind.TITLE -> StickerTransform(cx = 0.5f, cy = 0.07f, widthFrac = 0.9f)
        StravaStickerKind.INFO -> StickerTransform(cx = 0.739f, cy = 0.42f, widthFrac = 0.5f)
        StravaStickerKind.PACE_CARD, StravaStickerKind.HEARTRATE_CARD, StravaStickerKind.ELEVATION_CARD ->
            StickerTransform(cx = 0.5f, cy = 0.751f, widthFrac = 0.98f)
        StravaStickerKind.STATS_CARD -> StickerTransform(cx = 0.5f, cy = 0.94f, widthFrac = 0.98f)
        StravaStickerKind.STATS -> StickerTransform(cx = 0.5f, cy = 0.88f, widthFrac = 0.86f)
    }

    // ---------------------------------------------------------------- app updates

    /**
     * Looks for a newer build on GitHub Releases. Called whenever the app comes to the
     * foreground; network checks are throttled to one per [UPDATE_CHECK_INTERVAL_MS].
     */
    fun checkForUpdate(force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (!force && lastUpdateCheck != 0L && now - lastUpdateCheck < UPDATE_CHECK_INTERVAL_MS) return
        if (updateCheckJob?.isActive == true) return
        val phase = _state.value.updatePrompt?.phase
        if (phase == UpdatePhase.DOWNLOADING || phase == UpdatePhase.READY) return
        lastUpdateCheck = now
        updateCheckJob = viewModelScope.launch(Dispatchers.IO) {
            val update = try {
                updateRepo.fetchLatestRelease()?.let { UpdateMath.toUpdate(it, BuildConfig.VERSION_CODE) }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                lastUpdateCheck = 0L // Offline or rate-limited: try again next time.
                return@launch
            }
            if (update == null) {
                updateRepo.clearDownloads()
                _state.update {
                    val p = it.updatePrompt?.phase
                    if (p == UpdatePhase.AVAILABLE || p == UpdatePhase.FAILED) it.copy(updatePrompt = null) else it
                }
            } else {
                _state.update { s ->
                    val current = s.updatePrompt
                    if (current != null && current.update.versionCode == update.versionCode &&
                        current.phase != UpdatePhase.FAILED
                    ) {
                        s
                    } else {
                        s.copy(updatePrompt = UpdatePrompt(update))
                    }
                }
                // Stable builds download the new version right away; the installer opens when
                // it is ready. Preview builds (temporary key) cannot update in place.
                if (BuildConfig.STABLE_SIGNED && _state.value.updatePrompt?.phase == UpdatePhase.AVAILABLE) {
                    startUpdateDownload()
                }
            }
        }
    }

    /** Skipping is allowed while a photo is being edited (and always for preview builds). */
    fun skipUpdate() {
        _state.update { s ->
            val prompt = s.updatePrompt ?: return@update s
            if (s.hasImage || !BuildConfig.STABLE_SIGNED) {
                s.copy(skippedUpdateVersion = prompt.update.versionCode)
            } else {
                s
            }
        }
    }

    fun startUpdateDownload() {
        val prompt = _state.value.updatePrompt ?: return
        if (downloadJob?.isActive == true) return
        _state.update { it.copy(updatePrompt = prompt.copy(phase = UpdatePhase.DOWNLOADING, progress = 0f, error = null)) }
        downloadJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val file = updateRepo.download(prompt.update) { progress ->
                    _state.update { s -> s.copy(updatePrompt = s.updatePrompt?.copy(progress = progress)) }
                }
                _state.update { s ->
                    s.copy(
                        updatePrompt = s.updatePrompt?.copy(
                            phase = UpdatePhase.READY,
                            progress = 1f,
                            apkPath = file.absolutePath,
                        ),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                _state.update { s ->
                    s.copy(
                        updatePrompt = s.updatePrompt?.copy(
                            phase = UpdatePhase.FAILED,
                            error = errorText("업데이트를 받지 못했어요", t),
                        ),
                    )
                }
            }
        }
    }

    /** Closes a failed update; it is offered again on the next foreground check. */
    fun dismissUpdateFailure() {
        lastUpdateCheck = 0L
        _state.update { it.copy(updatePrompt = null) }
    }

    fun selectTool(tool: EditorTool) {
        _state.update {
            it.copy(
                tool = tool,
                selectedStickerId = if (tool == EditorTool.STICKER) it.selectedStickerId else null,
                stravaSession = if (tool == EditorTool.STICKER) it.stravaSession else null,
            )
        }
    }

    // ---------------------------------------------------------------- filters

    fun selectFilter(id: String) {
        _state.update { it.copy(filterId = id, filterIntensity = if (it.filterId == id) it.filterIntensity else 1f) }
        requestPreview()
    }

    fun setFilterIntensity(value: Float) {
        _state.update { it.copy(filterIntensity = value.coerceIn(0f, 1f)) }
        requestPreview()
    }

    fun importCube(uri: Uri) {
        viewModelScope.launch {
            try {
                val item = withContext(Dispatchers.IO) { lutRepo.import(uri) }
                _state.update {
                    it.copy(
                        filters = it.filters + item,
                        filterId = item.id,
                        filterIntensity = 1f,
                        message = UiMessage("'${item.name}' 필터를 추가했어요"),
                    )
                }
                requestPreview()
                buildThumbnails(listOf(item))
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                _state.update { it.copy(message = UiMessage(errorText("필터를 가져올 수 없어요", t))) }
            }
        }
    }

    fun deleteCustomFilter(item: FilterItem) {
        if (!item.isCustom) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { lutRepo.delete(item.id) }
            _state.update {
                it.copy(
                    filters = it.filters.filterNot { f -> f.id == item.id },
                    filterThumbs = it.filterThumbs - item.id,
                    filterId = if (it.filterId == item.id) FilterPresets.ORIGINAL_ID else it.filterId,
                )
            }
            requestPreview()
        }
    }

    // ---------------------------------------------------------------- adjustments

    fun updateAdjust(transform: (Adjustments) -> Adjustments) {
        _state.update { it.copy(adjust = transform(it.adjust)) }
        requestPreview()
    }

    fun resetAdjust() = updateAdjust { Adjustments() }

    // ---------------------------------------------------------------- stickers

    fun importSticker(uri: Uri) {
        viewModelScope.launch {
            try {
                val asset = withContext(Dispatchers.IO) { stickerRepo.import(uri) }
                _state.update { it.copy(stickerLibrary = listOf(asset) + it.stickerLibrary) }
                if (_state.value.hasImage) addSticker(asset)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                _state.update { it.copy(message = UiMessage(errorText("스티커를 가져올 수 없어요", t))) }
            }
        }
    }

    fun deleteStickerAsset(asset: StickerAsset) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { stickerRepo.delete(asset) }
            _state.update { it.copy(stickerLibrary = it.stickerLibrary.filterNot { a -> a.path == asset.path }) }
        }
    }

    fun addSticker(asset: StickerAsset) {
        if (!_state.value.hasImage) return
        viewModelScope.launch {
            try {
                val bitmap = withContext(Dispatchers.IO) { stickerRepo.loadFull(asset.path) }
                val id = nextStickerId++
                _state.update { s ->
                    // Offset consecutive stickers a little so they don't stack exactly.
                    val step = (s.stickers.size % 5) * 0.04f
                    val placed = PlacedSticker(
                        id = id,
                        path = asset.path,
                        bitmap = bitmap,
                        transform = StickerGeometry.fromCropSpace(
                            StickerTransform(cx = 0.5f + step, cy = 0.5f + step),
                            s.crop,
                        ),
                    )
                    s.copy(stickers = s.stickers + placed, selectedStickerId = id, tool = EditorTool.STICKER)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                _state.update { it.copy(message = UiMessage(errorText("스티커를 추가할 수 없어요", t))) }
            }
        }
    }

    /** Selects a sticker (bringing it to the front), or clears the selection with null. */
    fun selectSticker(id: Long?) {
        _state.update { s ->
            val target = s.stickers.firstOrNull { it.id == id }
            if (target == null) {
                s.copy(selectedStickerId = null)
            } else {
                s.copy(stickers = s.stickers.filter { it.id != target.id } + target, selectedStickerId = target.id)
            }
        }
    }

    /** [dx]/[dy] are fractions of the image size; [zoom] is a factor; [rotation] in degrees. */
    fun transformSticker(id: Long, dx: Float, dy: Float, zoom: Float, rotation: Float) {
        _state.update { s ->
            s.copy(
                stickers = s.stickers.map {
                    if (it.id == id) {
                        it.copy(transform = StickerGeometry.applyGesture(it.transform, dx, dy, zoom, rotation))
                    } else {
                        it
                    }
                },
                stravaSession = s.stravaSession?.touched(id),
            )
        }
        if (zoom != 1f) scheduleRelayout(id)
    }

    /**
     * Result of dragging one of the eight handles: new centre ([cx], [cy] as fractions of the
     * image), width (fraction of the image width) and, for graphs, the new box [aspect].
     */
    fun resizeSticker(id: Long, cx: Float, cy: Float, widthFrac: Float, aspect: Float?) {
        _state.update { s ->
            s.copy(
                stickers = s.stickers.map {
                    if (it.id == id) {
                        it.copy(
                            transform = it.transform.copy(
                                cx = cx.coerceIn(-0.25f, 1.25f),
                                cy = cy.coerceIn(-0.25f, 1.25f),
                                widthFrac = widthFrac.coerceIn(StickerGeometry.MIN_WIDTH, StickerGeometry.MAX_WIDTH),
                                aspect = if (it.graph != null && aspect != null) aspect else it.transform.aspect,
                            ),
                        )
                    } else {
                        it
                    }
                },
                stravaSession = s.stravaSession?.touched(id),
            )
        }
        scheduleRelayout(id)
    }

    fun flipSelectedSticker() {
        _state.update { s ->
            s.copy(
                stickers = s.stickers.map {
                    if (it.id == s.selectedStickerId) it.copy(transform = it.transform.copy(flipped = !it.transform.flipped)) else it
                },
                stravaSession = s.stravaSession?.touched(s.selectedStickerId),
            )
        }
    }

    fun deleteSelectedSticker() {
        _state.update { s ->
            s.copy(
                stickers = s.stickers.filterNot { it.id == s.selectedStickerId },
                selectedStickerId = null,
                stravaSession = s.stravaSession?.touched(s.selectedStickerId),
            )
        }
    }

    // ---------------------------------------------------------------- AI upscale

    /** Upscales the photo ×[factor] on the device. Filters, stickers and crop are kept. */
    fun startUpscale(factor: Int) {
        val s = _state.value
        // With margins the photo itself is upscaled and the margins made again afterwards.
        val source = marginBase ?: s.source ?: return
        if (s.upscale.running || s.marginBusy || s.erase.running) return
        updateUpscale { it.copy(running = true, progress = 0f, factor = factor, error = null) }
        upscaleJob = viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.Default) {
                    val engine = upscaler ?: OnnxUpscaler(getApplication<Application>()).also { upscaler = it }
                    engine.upscale(source, factor) { p -> updateUpscale { it.copy(progress = p) } }
                }
                val shown = withContext(Dispatchers.Default) { withMargins(result, _state.value.margin) }
                val preview = withContext(Dispatchers.Default) {
                    BitmapOps.downscaleToLongEdge(shown.first, BitmapIO.PREVIEW_EDGE)
                }
                thumbBase = withContext(Dispatchers.Default) { BitmapOps.downscaleToLongEdge(preview, THUMB_EDGE) }
                if (preUpscaleSource == null && s.upscale.canUndo) preUpscaleSource = source
                resetErase()
                _state.update {
                    it.copy(
                        source = shown.first,
                        previewSource = preview,
                        preview = preview,
                        margin = shown.second,
                        filterThumbs = emptyMap(),
                        upscale = UpscaleUiState(
                            appliedFactor = (it.upscale.appliedFactor ?: 1) * factor,
                            canUndo = preUpscaleSource != null,
                        ),
                        message = UiMessage("화질 개선 완료 · ${result.width} × ${result.height}"),
                    )
                }
                requestPreview()
                buildThumbnails(_state.value.filters)
            } catch (e: CancellationException) {
                updateUpscale { it.copy(running = false, progress = 0f) }
                throw e
            } catch (t: Throwable) {
                updateUpscale { it.copy(running = false, error = errorText("화질 개선에 실패했어요", t)) }
            }
        }
    }

    fun cancelUpscale() {
        upscaleJob?.cancel()
    }

    /** Restores the photo from before the first upscale. */
    fun undoUpscale() {
        val original = preUpscaleSource ?: return
        if (_state.value.upscale.running || _state.value.marginBusy || _state.value.erase.running) return
        preUpscaleSource = null
        resetErase()
        viewModelScope.launch {
            val shown = withContext(Dispatchers.Default) { withMargins(original, _state.value.margin) }
            val preview = withContext(Dispatchers.Default) {
                BitmapOps.downscaleToLongEdge(shown.first, BitmapIO.PREVIEW_EDGE)
            }
            thumbBase = withContext(Dispatchers.Default) { BitmapOps.downscaleToLongEdge(preview, THUMB_EDGE) }
            _state.update {
                it.copy(
                    source = shown.first,
                    previewSource = preview,
                    preview = preview,
                    margin = shown.second,
                    filterThumbs = emptyMap(),
                    upscale = UpscaleUiState(),
                )
            }
            requestPreview()
            buildThumbnails(_state.value.filters)
        }
    }

    private fun updateUpscale(transform: (UpscaleUiState) -> UpscaleUiState) {
        _state.update { it.copy(upscale = transform(it.upscale)) }
    }

    // ---------------------------------------------------------------- AI eraser

    fun addEraseStroke(stroke: BrushStroke) {
        if (_state.value.erase.running) return
        updateErase { it.copy(strokes = it.strokes + stroke, error = null) }
    }

    fun undoEraseStroke() = updateErase { it.copy(strokes = it.strokes.dropLast(1)) }

    fun clearEraseStrokes() = updateErase { it.copy(strokes = emptyList()) }

    fun setEraseBrush(dp: Float) = updateErase { it.copy(brushDp = dp) }

    /** Removes what is painted, filling it in from its surroundings with the on-device model. */
    fun applyErase() {
        val s = _state.value
        val source = s.source ?: return
        val strokes = s.erase.strokes
        if (strokes.isEmpty() || s.erase.running || s.upscale.running || s.marginBusy) return
        updateErase { it.copy(running = true, error = null) }
        eraseJob = viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.Default) {
                    val engine = eraser ?: OnnxEraser(getApplication<Application>()).also { eraser = it }
                    engine.erase(source, strokes)
                }
                if (result == null) {
                    updateErase { it.copy(running = false, strokes = emptyList()) }
                    return@launch
                }
                eraseHistory.addLast(result.second)
                while (eraseHistory.size > MAX_ERASE_UNDO) eraseHistory.removeFirst()
                showErased(result.first)
                updateErase { it.copy(running = false, strokes = emptyList(), undoCount = eraseHistory.size) }
            } catch (e: CancellationException) {
                updateErase { it.copy(running = false) }
                throw e
            } catch (t: Throwable) {
                updateErase { it.copy(running = false, error = errorText("지우지 못했어요", t)) }
            }
        }
    }

    /** Puts back what the last erase removed. */
    fun undoErase() {
        val s = _state.value
        val source = s.source ?: return
        if (s.erase.running || eraseHistory.isEmpty()) return
        val patch = eraseHistory.removeLast()
        updateErase { it.copy(running = true) }
        eraseJob = viewModelScope.launch {
            try {
                val restored = withContext(Dispatchers.Default) { OnnxEraser.applyPatch(source, patch) }
                showErased(restored)
            } finally {
                updateErase { it.copy(running = false, undoCount = eraseHistory.size) }
            }
        }
    }

    /** Makes [bitmap] (same size as the source) the photo, keeping everything else. */
    private suspend fun showErased(bitmap: Bitmap) {
        val margin = _state.value.margin
        withContext(Dispatchers.Default) {
            if (margin != null && marginBase != null) {
                val p = margin.padding
                val base = marginBase!!
                val photo = Bitmap.createBitmap(bitmap, p.left, p.top, base.width, base.height)
                marginBase = photo
                val basePreview = BitmapOps.downscaleToLongEdge(photo, BitmapIO.PREVIEW_EDGE)
                marginBasePreview = basePreview
                marginBaseThumb = BitmapOps.downscaleToLongEdge(basePreview, THUMB_EDGE)
            }
        }
        val preview = withContext(Dispatchers.Default) { BitmapOps.downscaleToLongEdge(bitmap, BitmapIO.PREVIEW_EDGE) }
        thumbBase = withContext(Dispatchers.Default) { BitmapOps.downscaleToLongEdge(preview, THUMB_EDGE) }
        // The photo before the upscale no longer matches: don't offer to undo the upscale.
        preUpscaleSource = null
        _state.update {
            it.copy(
                source = bitmap,
                previewSource = preview,
                preview = preview,
                filterThumbs = emptyMap(),
                upscale = it.upscale.copy(canUndo = false),
            )
        }
        refreshAfterSourceChange()
    }

    /** Forgets painted strokes and erase history (the photo's size or content changed). */
    private fun resetErase() {
        eraseJob?.cancel()
        eraseHistory.clear()
        _state.update { it.copy(erase = it.erase.copy(strokes = emptyList(), undoCount = 0, running = false, error = null)) }
    }

    private fun updateErase(transform: (EraseUiState) -> EraseUiState) {
        _state.update { it.copy(erase = transform(it.erase)) }
    }

    // ---------------------------------------------------------------- crop

    /**
     * Picks a format. With "여백 채우기" ([EditorState.cropFill]) the whole photo is kept and the
     * missing space (top and bottom for a wide photo made 1:1) is filled with its colours;
     * otherwise the photo is cut to the format. Instagram formats also switch the save size to
     * 1080px wide (unless the user already chose a size); "원본" undoes that.
     */
    fun setCropAspect(aspect: CropAspect) {
        val s = _state.value
        val current = s.source ?: return
        if (s.upscale.running || s.erase.running) return
        val base = marginBase ?: current
        val ratio = aspect.ratio
        val fill = ratio != null && s.cropFill && !MarginFill.padding(base.width, base.height, ratio).isZero
        marginJob?.cancel()
        if (!fill) {
            val hadMargin = s.margin != null
            if (hadMargin) resetErase()
            _state.update { st -> applyFormat(removeMargin(st), aspect).copy(marginBusy = false) }
            if (hadMargin) {
                clearMarginBase()
                refreshAfterSourceChange()
            }
            return
        }
        if (s.margin?.ratio == ratio && s.cropAspect == aspect && s.crop == null) return
        resetErase()
        _state.update { it.copy(marginBusy = true) }
        marginJob = viewModelScope.launch {
            try {
                val (extended, pad) = withContext(Dispatchers.Default) { BitmapOps.extendToRatio(base, ratio!!) }
                val basePreview = marginBasePreview ?: _state.value.previewSource
                val baseThumb = marginBaseThumb ?: thumbBase
                val preview = withContext(Dispatchers.Default) {
                    BitmapOps.downscaleToLongEdge(extended, BitmapIO.PREVIEW_EDGE)
                }
                val thumb = withContext(Dispatchers.Default) { BitmapOps.downscaleToLongEdge(preview, THUMB_EDGE) }
                _state.update { st ->
                    val photo = removeMargin(st)
                    st.copy(
                        source = extended,
                        previewSource = preview,
                        preview = preview,
                        filterThumbs = emptyMap(),
                        margin = MarginInfo(ratio!!, pad),
                        marginBusy = false,
                        cropAspect = aspect,
                        crop = null,
                        resize = if (st.resize == ResizeSpec.Original) ResizeSpec.INSTAGRAM else st.resize,
                        stickers = moveStickers(
                            photo.stickers, base.width, base.height, null, photo.crop,
                            extended.width, extended.height, pad, null,
                        ),
                        stravaSession = st.stravaSession?.changed(),
                    )
                }
                marginBase = base
                marginBasePreview = basePreview
                marginBaseThumb = baseThumb
                thumbBase = thumb
                refreshAfterSourceChange()
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                _state.update { it.copy(marginBusy = false, message = UiMessage(errorText("여백을 만들지 못했어요", t))) }
            }
        }
    }

    /** "여백 채우기" ↔ "자르기"; the current format is applied again the new way. */
    fun setCropFill(fill: Boolean) {
        val s = _state.value
        if (s.cropFill == fill) return
        _state.update { it.copy(cropFill = fill) }
        if (s.cropAspect.ratio != null) setCropAspect(s.cropAspect)
    }

    /** Crop (or no crop) for [aspect] on a state without margins. */
    private fun applyFormat(s: EditorState, aspect: CropAspect): EditorState {
        val src = s.source ?: return s
        val ratio = aspect.ratio
        return if (ratio == null) {
            s.copy(
                cropAspect = aspect,
                crop = null,
                resize = if (s.resize == ResizeSpec.INSTAGRAM) ResizeSpec.Original else s.resize,
                stickers = keepInFrame(s.stickers, s.crop, null),
                stravaSession = s.stravaSession?.changed(),
            )
        } else {
            val crop = CropMath.initial(src.width, src.height, ratio)
            s.copy(
                cropAspect = aspect,
                crop = crop,
                resize = if (s.resize == ResizeSpec.Original) ResizeSpec.INSTAGRAM else s.resize,
                stickers = keepInFrame(s.stickers, s.crop, crop),
                stravaSession = s.stravaSession?.changed(),
            )
        }
    }

    /** [s] with the margins taken off again: the photo itself, stickers on the same spots. */
    private fun removeMargin(s: EditorState): EditorState {
        val margin = s.margin ?: return s
        val base = marginBase ?: return s
        val extended = s.source ?: return s
        val preview = marginBasePreview ?: return s
        return s.copy(
            source = base,
            previewSource = preview,
            preview = preview,
            filterThumbs = emptyMap(),
            margin = null,
            crop = null,
            stickers = moveStickers(
                s.stickers, extended.width, extended.height, margin.padding, s.crop,
                base.width, base.height, null, null,
            ),
        )
    }

    /**
     * Moves stickers to a source of another size. Frame-anchored ones keep their place in the
     * visible frame ([fromCrop] → [toCrop]); the others stay on the same spot of the photo,
     * which sits inside the margins [fromPad] / [toPad] (null = no margins).
     */
    private fun moveStickers(
        stickers: List<PlacedSticker>,
        fromW: Int,
        fromH: Int,
        fromPad: MarginFill.Padding?,
        fromCrop: CropRect?,
        toW: Int,
        toH: Int,
        toPad: MarginFill.Padding?,
        toCrop: CropRect?,
    ): List<PlacedSticker> = stickers.map {
        val t = if (it.followsFrame) {
            StickerGeometry.fromCropSpace(StickerGeometry.toCropSpace(it.transform, fromCrop), toCrop)
        } else {
            StickerGeometry.reproject(
                it.transform, fromW, fromH, fromPad?.left ?: 0, fromPad?.top ?: 0,
                toW, toH, toPad?.left ?: 0, toPad?.top ?: 0,
            )
        }
        it.copy(transform = t)
    }

    /** [photo] with the current margins made again (after an upscale or its undo). */
    private fun withMargins(photo: Bitmap, margin: MarginInfo?): Pair<Bitmap, MarginInfo?> {
        if (margin == null) return photo to null
        val (extended, pad) = BitmapOps.extendToRatio(photo, margin.ratio)
        marginBase = photo
        val preview = BitmapOps.downscaleToLongEdge(photo, BitmapIO.PREVIEW_EDGE)
        marginBasePreview = preview
        marginBaseThumb = BitmapOps.downscaleToLongEdge(preview, THUMB_EDGE)
        return extended to margin.copy(padding = pad)
    }

    private fun clearMarginBase() {
        marginJob?.cancel()
        marginBaseThumb?.let { thumbBase = it }
        marginBase = null
        marginBasePreview = null
        marginBaseThumb = null
    }

    private fun refreshAfterSourceChange() {
        requestPreview()
        buildThumbnails(_state.value.filters)
    }

    /** Moves ([dx]/[dy] as fractions of the image) and scales ([zoom]) the crop frame. */
    fun transformCrop(dx: Float, dy: Float, zoom: Float) {
        _state.update { s ->
            val crop = s.crop ?: return@update s
            val ratio = s.cropAspect.ratio ?: return@update s
            val src = s.source ?: return@update s
            var next = CropMath.move(crop, dx, dy)
            if (zoom != 1f) next = CropMath.scale(next, zoom, src.width, src.height, ratio)
            s.copy(crop = next, stickers = keepInFrame(s.stickers, crop, next), stravaSession = s.stravaSession?.changed())
        }
    }

    /** Moves frame-anchored stickers so they keep their place relative to the crop frame. */
    private fun keepInFrame(stickers: List<PlacedSticker>, from: CropRect?, to: CropRect?): List<PlacedSticker> =
        if (from == to) {
            stickers
        } else {
            stickers.map {
                if (it.followsFrame) {
                    it.copy(transform = StickerGeometry.fromCropSpace(StickerGeometry.toCropSpace(it.transform, from), to))
                } else {
                    it
                }
            }
        }

    // ---------------------------------------------------------------- resize & export

    fun setResize(spec: ResizeSpec) {
        _state.update { it.copy(resize = spec) }
    }

    fun setExportOptions(format: ExportFormat, quality: Int) {
        _state.update { it.copy(exportFormat = format, exportQuality = quality.coerceIn(50, 100)) }
    }

    fun save() {
        val s = _state.value
        val source = s.source ?: return
        if (s.isSaving || s.upscale.running) return
        _state.update { it.copy(isSaving = true, stravaSession = null) }
        viewModelScope.launch {
            try {
                val uri = withContext(Dispatchers.Default) {
                    val lut = ColorPipeline.bake(resolveLut(s.filterId), s.filterIntensity, s.adjust)
                    val rendered = ImageRenderer.renderExport(
                        source, lut, s.adjust.vignette, s.stickers, s.crop, s.cropAspect.ratio, s.resize,
                    )
                    withContext(Dispatchers.IO) {
                        BitmapIO.saveToGallery(getApplication<Application>(), rendered, s.exportFormat, s.exportQuality)
                    }
                }
                _state.update { it.copy(isSaving = false, message = UiMessage("저장했어요 · 갤러리 Pictures/UPIK", savedUri = uri)) }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                _state.update { it.copy(isSaving = false, message = UiMessage(errorText("저장하지 못했어요", t))) }
            }
        }
    }

    fun consumeMessage(id: Long) {
        _state.update { if (it.message?.id == id) it.copy(message = null) else it }
    }

    // ---------------------------------------------------------------- internals

    private fun resolveLut(id: String): Lut3D? = FilterPresets.lut(id) ?: lutRepo.load(id)

    private fun requestPreview() {
        val s = _state.value
        val src = s.previewSource ?: return
        val version = previewVersion.incrementAndGet()
        previewJob?.cancel()
        previewJob = viewModelScope.launch(Dispatchers.Default) {
            try {
                val lut = ColorPipeline.bake(resolveLut(s.filterId), s.filterIntensity, s.adjust)
                val rendered = ImageRenderer.applyColor(src, lut, s.adjust.vignette)
                ensureActive()
                if (previewVersion.get() == version) _state.update { it.copy(preview = rendered) }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                _state.update { it.copy(message = UiMessage(errorText("미리보기를 만들 수 없어요", t))) }
            }
        }
    }

    private fun buildThumbnails(items: List<FilterItem>) {
        val base = thumbBase ?: return
        val previous = thumbsJob
        thumbsJob = viewModelScope.launch(Dispatchers.Default) {
            previous?.join()
            for (item in items) {
                ensureActive()
                val thumb = try {
                    ImageRenderer.applyColor(base, ColorPipeline.bake(resolveLut(item.id), 1f, Adjustments()), 0f)
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    continue
                }
                ensureActive()
                _state.update { it.copy(filterThumbs = it.filterThumbs + (item.id to thumb)) }
            }
        }
    }

    private fun errorText(prefix: String, t: Throwable): String = when (t) {
        is OutOfMemoryError -> "$prefix: 메모리가 부족해요"
        else -> "$prefix: ${t.message ?: t.javaClass.simpleName}"
    }

    override fun onCleared() {
        upscaler?.close()
        upscaler = null
        eraser?.close()
        eraser = null
        super.onCleared()
    }

    private companion object {
        const val THUMB_EDGE = 200
        const val MAX_ERASE_UNDO = 10
        const val MAX_HISTORY = 30
        const val HISTORY_SETTLE_MS = 400L

        /** Graph bitmap pixels per visible width for default placements (≈ 1200 px over 62 %). */
        const val DEFAULT_GRAPH_PX_PER_WIDTH = 1900f
        const val UPDATE_CHECK_INTERVAL_MS = 10 * 60 * 1000L
    }
}
