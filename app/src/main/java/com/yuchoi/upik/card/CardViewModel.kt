package com.yuchoi.upik.card

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.yuchoi.upik.core.card.CardFormat
import com.yuchoi.upik.core.card.CardInput
import com.yuchoi.upik.core.card.CardPage
import com.yuchoi.upik.core.card.CardRenderer
import com.yuchoi.upik.core.card.CardTheme
import com.yuchoi.upik.core.card.Lap
import com.yuchoi.upik.core.card.LapClassifier
import com.yuchoi.upik.core.card.LapType
import com.yuchoi.upik.core.image.BitmapIO
import com.yuchoi.upik.core.image.ExportFormat
import com.yuchoi.upik.core.strava.ActivityStreams
import com.yuchoi.upik.core.strava.StravaActivity
import com.yuchoi.upik.data.map.MapTiles
import com.yuchoi.upik.data.strava.StravaRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

data class CardUiState(
    /** The "기록 카드" screen is shown (over the editor's start screen). */
    val open: Boolean = false,
    val activity: StravaActivity? = null,
    /** "오늘 하루 운동": all of the day's activities (oldest first) on one card. */
    val day: List<StravaActivity>? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val laps: List<Lap> = emptyList(),
    val lapTypes: List<LapType> = emptyList(),
    val autoSplit: Boolean = false,
    /** 0–2 photos, each its own page. */
    val photos: List<Uri> = emptyList(),
    val format: CardFormat = CardFormat.FEED,
    val theme: CardTheme = CardTheme.DARK,
    val showGraph: Boolean = true,
    val showLaps: Boolean = true,
    /** Map card: route over a dark map with elevation, heart rate and pace. */
    val showMap: Boolean = true,
    val pages: List<CardPage> = emptyList(),
    val rendering: Boolean = false,
    val saving: Boolean = false,
    /** Photo being refined in the editor ("사진 다듬기"); replaced by the saved result. */
    val refineIndex: Int? = null,
    val message: CardMessage? = null,
    /** Files ready to hand to the share sheet; the screen launches it and clears this. */
    val shareUris: List<Uri>? = null,
)

data class CardMessage(val text: String, val id: Long = System.nanoTime())

/**
 * Share cards for one Strava activity: photos (optional), pace + heart rate and the laps
 * table, rendered as separate images in the chosen format and theme.
 */
class CardViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = StravaRepository(application)
    private val mapTiles = MapTiles(application)
    private val _state = MutableStateFlow(CardUiState())
    val state: StateFlow<CardUiState> = _state.asStateFlow()

    private var streams: ActivityStreams? = null
    private val photoBitmaps = HashMap<Uri, Bitmap>()
    private var loadJob: Job? = null
    private var renderJob: Job? = null

    fun open() = _state.update { it.copy(open = true) }

    fun close() {
        loadJob?.cancel()
        renderJob?.cancel()
        streams = null
        photoBitmaps.clear()
        _state.update { CardUiState(format = it.format, theme = it.theme) }
    }

    /** Back from an activity's cards to the activity list. */
    fun backToList() {
        loadJob?.cancel()
        renderJob?.cancel()
        streams = null
        _state.update {
            it.copy(activity = null, day = null, pages = emptyList(), laps = emptyList(), lapTypes = emptyList(), error = null)
        }
    }

    /** "오늘 하루 운동": every activity of the day, each with its sport's measures. */
    fun selectDay(activities: List<StravaActivity>) {
        if (activities.isEmpty()) return
        loadJob?.cancel()
        streams = null
        _state.update {
            it.copy(
                activity = activities.first(),
                day = activities,
                loading = false,
                error = null,
                laps = emptyList(),
                lapTypes = emptyList(),
                autoSplit = false,
                pages = emptyList(),
            )
        }
        rerender()
    }

    fun selectActivity(activity: StravaActivity) {
        loadJob?.cancel()
        _state.update { it.copy(activity = activity, day = null, loading = true, error = null, pages = emptyList()) }
        loadJob = viewModelScope.launch {
            try {
                val (s, laps) = withContext(Dispatchers.IO) {
                    val st = async { repo.streams(activity.id) }
                    val lp = async { repo.laps(activity.id) }
                    st.await() to lp.await()
                }
                streams = s
                _state.update {
                    it.copy(
                        loading = false,
                        laps = laps,
                        lapTypes = LapClassifier.classify(laps),
                        autoSplit = LapClassifier.isAutoSplit(laps),
                    )
                }
                rerender()
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                _state.update { it.copy(loading = false, error = "기록을 불러오지 못했어요\n${t.message ?: t.javaClass.simpleName}") }
            }
        }
    }

    fun retry() {
        _state.value.activity?.let { selectActivity(it) }
    }

    fun addPhotos(uris: List<Uri>) {
        val room = MAX_PHOTOS - _state.value.photos.size
        if (room <= 0 || uris.isEmpty()) return
        _state.update { it.copy(photos = it.photos + uris.take(room)) }
        rerender()
    }

    fun removePhoto(index: Int) {
        val uri = _state.value.photos.getOrNull(index) ?: return
        photoBitmaps.remove(uri)
        _state.update { it.copy(photos = it.photos.filterIndexed { i, _ -> i != index }) }
        rerender()
    }

    /** Swaps the two photos (page order). */
    fun swapPhotos() {
        if (_state.value.photos.size < 2) return
        _state.update { it.copy(photos = it.photos.reversed()) }
        rerender()
    }

    /** Starts "사진 다듬기" for photo [index]; returns its uri for the editor. */
    fun startRefine(index: Int): Uri? {
        val uri = _state.value.photos.getOrNull(index) ?: return null
        _state.update { it.copy(refineIndex = index) }
        return uri
    }

    /** The editor saved the refined photo: it takes the original's place. */
    fun replaceRefined(uri: Uri) {
        val index = _state.value.refineIndex ?: return
        _state.update { s ->
            s.copy(
                refineIndex = null,
                photos = s.photos.mapIndexed { i, old -> if (i == index) uri else old },
                message = CardMessage("다듬은 사진으로 바꿨어요"),
            )
        }
        rerender()
    }

    fun cancelRefine() {
        if (_state.value.refineIndex != null) _state.update { it.copy(refineIndex = null) }
    }

    fun setFormat(format: CardFormat) {
        _state.update { it.copy(format = format) }
        rerender()
    }

    fun setTheme(theme: CardTheme) {
        _state.update { it.copy(theme = theme) }
        rerender()
    }

    fun toggleGraph() {
        _state.update { it.copy(showGraph = !it.showGraph) }
        rerender()
    }

    fun toggleMap() {
        _state.update { it.copy(showMap = !it.showMap) }
        rerender()
    }

    fun toggleLaps() {
        _state.update { it.copy(showLaps = !it.showLaps) }
        rerender()
    }

    /** Tapping a lap cycles its type (웜업 → 질주 → 회복 → 쿨다운 → 달리기). */
    fun cycleLapType(index: Int) {
        _state.update { s ->
            s.copy(lapTypes = s.lapTypes.mapIndexed { i, t -> if (i == index) t.next() else t })
        }
        rerender()
    }

    fun resetLapTypes() {
        _state.update { it.copy(lapTypes = LapClassifier.classify(it.laps)) }
        rerender()
    }

    /** Saves every page to the gallery (Pictures/UPIK). */
    fun saveAll() {
        val pages = _state.value.pages
        if (pages.isEmpty() || _state.value.saving) return
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    pages.forEach { BitmapIO.saveToGallery(getApplication(), it.bitmap, ExportFormat.JPEG, 95) }
                }
                _state.update { it.copy(saving = false, message = CardMessage("${pages.size}장을 저장했어요 · 갤러리 Pictures/UPIK")) }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                _state.update { it.copy(saving = false, message = CardMessage("저장하지 못했어요 · ${t.message}")) }
            }
        }
    }

    /** Writes the pages to the app cache and asks the screen to open the share sheet. */
    fun share() {
        val pages = _state.value.pages
        if (pages.isEmpty() || _state.value.saving) return
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                val app = getApplication<Application>()
                val uris = withContext(Dispatchers.IO) {
                    val dir = File(app.cacheDir, SHARE_DIR).apply {
                        deleteRecursively()
                        mkdirs()
                    }
                    pages.mapIndexed { i, page ->
                        val file = File(dir, "upik_${i + 1}.jpg")
                        FileOutputStream(file).use { page.bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
                        FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
                    }
                }
                _state.update { it.copy(saving = false, shareUris = uris) }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                _state.update { it.copy(saving = false, message = CardMessage("공유를 준비하지 못했어요 · ${t.message}")) }
            }
        }
    }

    fun consumeShare() = _state.update { it.copy(shareUris = null) }

    fun consumeMessage(id: Long) = _state.update { if (it.message?.id == id) it.copy(message = null) else it }

    private fun rerender() {
        val s = _state.value
        val activity = s.activity ?: return
        if (s.loading) return
        renderJob?.cancel()
        _state.update { it.copy(rendering = true) }
        renderJob = viewModelScope.launch {
            try {
                val photos = withContext(Dispatchers.IO) {
                    s.photos.mapNotNull { uri ->
                        photoBitmaps[uri] ?: runCatching {
                            BitmapIO.decodeForEdit(getApplication(), uri, PHOTO_EDGE).bitmap
                        }.getOrNull()?.also { photoBitmaps[uri] = it }
                    }
                }
                // Map tiles may be downloaded while drawing: render on the IO pool.
                val pages = withContext(Dispatchers.IO) {
                    CardRenderer.render(
                        CardInput(
                            activity = activity,
                            streams = streams,
                            laps = s.laps,
                            lapTypes = s.lapTypes,
                            photos = photos,
                            format = s.format,
                            theme = s.theme,
                            // No UPIK signature on the cards.
                            logoBlack = null,
                            logoWhite = null,
                            showGraph = s.showGraph,
                            showLaps = s.showLaps,
                            showMap = s.showMap,
                            tiles = mapTiles::get,
                            mapAttribution = MapTiles.ATTRIBUTION,
                            day = s.day,
                        ),
                    )
                }
                _state.update { it.copy(pages = pages, rendering = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                _state.update { it.copy(rendering = false, message = CardMessage("카드를 만들지 못했어요 · ${t.message}")) }
            }
        }
    }

    companion object {
        const val MAX_PHOTOS = 2
        /** Photos are decoded at most this big (enough for a 1080 × 1920 page). */
        const val PHOTO_EDGE = 2400
        private const val SHARE_DIR = "cards"
    }
}
