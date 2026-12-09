package com.yuchoi.upik.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuchoi.upik.card.CardUiState
import com.yuchoi.upik.card.CardViewModel
import com.yuchoi.upik.core.card.CardFormat
import com.yuchoi.upik.core.card.CardRenderer
import com.yuchoi.upik.core.card.CardTheme
import com.yuchoi.upik.core.card.DaySummary
import java.time.LocalDate
import com.yuchoi.upik.core.strava.StravaFormat
import com.yuchoi.upik.editor.EditorViewModel
import com.yuchoi.upik.editor.StravaStage
import com.yuchoi.upik.editor.StravaUiState
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * "기록 카드": pick a Strava activity (a Garmin run synced to Strava), add up to two photos,
 * and get ready-to-post images: photos, pace + heart rate, and the laps table.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardScreen(cardVm: CardViewModel, editorVm: EditorViewModel) {
    val cards by cardVm.state.collectAsStateWithLifecycle()
    val editor by editorVm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }

    // Back here from the editor without saving: nothing to replace.
    LaunchedEffect(Unit) { cardVm.cancelRefine() }

    val closeCards: () -> Unit = {
        cardVm.close()
        editorVm.closeStrava()
    }
    BackHandler {
        if (cards.activity != null) cardVm.backToList() else closeCards()
    }

    LaunchedEffect(cards.message) {
        val m = cards.message ?: return@LaunchedEffect
        snackbar.showSnackbar(m.text)
        cardVm.consumeMessage(m.id)
    }
    LaunchedEffect(cards.shareUris) {
        val uris = cards.shareUris ?: return@LaunchedEffect
        cardVm.consumeShare()
        val send = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/jpeg"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList<Uri>(uris))
            clipData = ClipData.newRawUri(null, uris.first()).also { clip ->
                uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            context.startActivity(Intent.createChooser(send, "기록 카드 공유"))
        } catch (e: ActivityNotFoundException) {
            // No app can receive images.
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (cards.day != null) "오늘 하루 운동" else cards.activity?.name?.ifBlank { null } ?: "기록 카드",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { if (cards.activity != null) cardVm.backToList() else closeCards() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "뒤로")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = {
            if (cards.activity != null && cards.pages.isNotEmpty()) {
                Surface(color = MaterialTheme.colorScheme.surface) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedButton(
                            onClick = cardVm::saveAll,
                            enabled = !cards.saving,
                            modifier = Modifier.weight(1f),
                        ) { Text("저장 (${cards.pages.size}장)") }
                        Button(
                            onClick = cardVm::share,
                            enabled = !cards.saving,
                            modifier = Modifier.weight(1f),
                        ) { Text("공유") }
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            if (cards.activity == null) {
                ActivityList(editorVm = editorVm, cardVm = cardVm, editor = editor.strava)
            } else {
                CardEditor(cards = cards, cardVm = cardVm, onRefine = { index ->
                    cardVm.startRefine(index)?.let { editorVm.openImage(it) }
                })
            }
        }
    }
}

@Composable
private fun ActivityList(
    editorVm: EditorViewModel,
    cardVm: CardViewModel,
    editor: StravaUiState,
) {
    if (editor.stage != StravaStage.LIST) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (editor.visible && editor.stage == StravaStage.LOADING) {
                CircularProgressIndicator()
            } else {
                Text("Strava에 연결하면 최근 활동이 보여요", style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(6.dp))
                Text(
                    "가민 시계 기록은 가민 커넥트 → Strava 자동 동기화로 들어와요",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = editorVm::openStrava) { Text("Strava 연결") }
            }
        }
        return
    }
    val today = remember(editor.activities) { DaySummary.of(editor.activities, LocalDate.now()) }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            // Everything done today on one card.
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(enabled = today.isNotEmpty()) { cardVm.selectDay(today) },
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text("오늘 하루 운동", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (today.isEmpty()) {
                            "오늘 기록된 운동이 아직 없어요"
                        } else {
                            DaySummary.totals(today) + "\n" +
                                today.joinToString(" · ") { StravaFormat.sportLabel(it.sportType) }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        }
        item {
            Text(
                "카드로 만들 활동을 고르세요",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        itemsIndexed(editor.activities, key = { _, a -> a.id }) { index, a ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .clickable { cardVm.selectActivity(a) }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        a.name.ifBlank { StravaFormat.sportLabel(a.sportType) },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (index == 0) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "최근",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.primary)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                Text(
                    StravaFormat.sportLabel(a.sportType) + " · " + StravaFormat.listLine(a),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            HorizontalDivider()
        }
        item {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    editor.loadingMore -> CircularProgressIndicator()
                    !editor.endReached -> TextButton(onClick = editorVm::loadMoreStravaActivities) { Text("이전 활동 더 보기") }
                }
            }
        }
    }
}

@Composable
private fun CardEditor(cards: CardUiState, cardVm: CardViewModel, onRefine: (Int) -> Unit) {
    if (cards.loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    cards.error?.let { error ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(error, color = MaterialTheme.colorScheme.error)
            Spacer(Modifier.height(12.dp))
            Button(onClick = cardVm::retry) { Text("다시 시도") }
        }
        return
    }
    val pickOne = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) cardVm.addPhotos(listOf(uri))
    }
    val pickTwo = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(2)) { uris ->
        cardVm.addPhotos(uris)
    }
    val imageOnly = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        // Preview: swipe through the pages.
        val pages = cards.pages
        val pagerState = rememberPagerState(pageCount = { pages.size })
        val screenWidth = LocalConfiguration.current.screenWidthDp
        val previewHeight = min(screenWidth * cards.format.height / cards.format.width, 520)
        Box(
            Modifier
                .fillMaxWidth()
                .height(previewHeight.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (pages.isEmpty()) {
                if (cards.rendering) CircularProgressIndicator() else Text("만들 카드가 없어요", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { i ->
                    val page = pages.getOrNull(i)
                    if (page != null) {
                        val image = remember(page) { page.bitmap.asImageBitmap() }
                        Image(
                            bitmap = image,
                            contentDescription = page.title,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }
        if (cards.rendering) LinearProgressIndicator(Modifier.fillMaxWidth()) else Spacer(Modifier.height(4.dp))
        if (pages.isNotEmpty()) {
            val current = pagerState.currentPage.coerceIn(0, pages.size - 1)
            Text(
                "${current + 1} / ${pages.size} · ${pages[current].title}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                textAlign = TextAlign.Center,
            )
        }

        Section("사진 (${cards.photos.size}/${CardViewModel.MAX_PHOTOS})")
        cards.photos.forEachIndexed { i, _ ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("사진 ${i + 1}", modifier = Modifier.weight(1f))
                TextButton(onClick = { onRefine(i) }) { Text("다듬기") }
                TextButton(onClick = { cardVm.removePhoto(i) }) { Text("빼기") }
            }
        }
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val room = CardViewModel.MAX_PHOTOS - cards.photos.size
            if (room > 0) {
                OutlinedButton(onClick = { if (room >= 2) pickTwo.launch(imageOnly) else pickOne.launch(imageOnly) }) {
                    Text(if (cards.photos.isEmpty()) "사진 고르기 (1~2장)" else "사진 추가")
                }
            }
            if (cards.photos.size == 2) TextButton(onClick = cardVm::swapPhotos) { Text("순서 바꾸기") }
        }

        Section("형식")
        ChipRow {
            CardFormat.entries.forEach { f ->
                FilterChip(selected = cards.format == f, onClick = { cardVm.setFormat(f) }, label = { Text(f.label) })
            }
        }
        Section("테마")
        ChipRow {
            CardTheme.entries.forEach { t ->
                FilterChip(selected = cards.theme == t, onClick = { cardVm.setTheme(t) }, label = { Text(t.label) })
            }
        }
        if (cards.day == null) Section("넣을 페이지")
        if (cards.day == null) ChipRow {
            FilterChip(selected = cards.showMap, onClick = cardVm::toggleMap, label = { Text("지도") })
            FilterChip(selected = cards.showGraph, onClick = cardVm::toggleGraph, label = { Text("페이스 · 심박") })
            FilterChip(
                selected = cards.showLaps,
                onClick = cardVm::toggleLaps,
                enabled = cards.laps.isNotEmpty(),
                label = { Text(if (cards.laps.isEmpty()) "랩 없음" else "랩 표 (${cards.laps.size}개)") },
            )
        }

        if (cards.laps.isNotEmpty() && !cards.autoSplit && cards.showLaps) {
            Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "랩 유형 · 눌러서 바꾸기",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = cardVm::resetLapTypes) { Text("자동으로") }
            }
            cards.laps.forEachIndexed { i, lap ->
                val type = cards.lapTypes.getOrNull(i) ?: return@forEachIndexed
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { cardVm.cycleLapType(i) }
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${i + 1}", modifier = Modifier.width(32.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        type.label,
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier
                            .width(64.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(CardRenderer.typeColor(type)))
                            .padding(vertical = 4.dp),
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        listOfNotNull(
                            if (lap.distanceMeters < 1000) "${lap.distanceMeters.roundToInt()} m"
                            else String.format(Locale.US, "%.2f km", lap.distanceMeters / 1000),
                            StravaFormat.duration(lap.shownSec),
                            lap.pacePer()?.let { StravaFormat.paceValue(it) + " /km" },
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(
        Modifier
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}
