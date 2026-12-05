package com.yuchoi.upik.ui

import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DirectionsRun
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.yuchoi.upik.core.color.Adjustments
import com.yuchoi.upik.core.color.FilterItem
import com.yuchoi.upik.core.color.FilterPresets
import com.yuchoi.upik.core.crop.CropAspect
import com.yuchoi.upik.core.image.BitmapIO
import com.yuchoi.upik.core.image.ExportFormat
import com.yuchoi.upik.core.resize.PixelSize
import com.yuchoi.upik.core.resize.ResizeMath
import com.yuchoi.upik.core.resize.ResizeSpec
import com.yuchoi.upik.core.upscale.UpscaleMath
import com.yuchoi.upik.data.StickerAsset
import com.yuchoi.upik.editor.EditorState
import com.yuchoi.upik.editor.EditorTool
import com.yuchoi.upik.editor.EditorViewModel
import com.yuchoi.upik.editor.StravaSession
import com.yuchoi.upik.editor.UpscaleUiState
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

@Composable
fun ToolPanel(
    state: EditorState,
    vm: EditorViewModel,
    onImportSticker: () -> Unit,
    onImportCube: () -> Unit,
    onStrava: () -> Unit,
    onCancelTemplate: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
        Box(Modifier.padding(vertical = 10.dp)) {
            when (state.tool) {
                EditorTool.FILTER -> FilterPanel(
                    filters = state.filters,
                    thumbs = state.filterThumbs,
                    selectedId = state.filterId,
                    intensity = state.filterIntensity,
                    onSelect = vm::selectFilter,
                    onIntensity = vm::setFilterIntensity,
                    onImport = onImportCube,
                    onDelete = vm::deleteCustomFilter,
                )
                EditorTool.ADJUST -> AdjustPanel(
                    adjust = state.adjust,
                    onChange = vm::updateAdjust,
                    onReset = vm::resetAdjust,
                )
                EditorTool.STICKER -> StickerPanel(
                    library = state.stickerLibrary,
                    hasSelection = state.selectedSticker != null,
                    selectedWidth = state.selectedSticker?.transform?.widthFrac,
                    visibleWidth = state.crop?.width ?: 1f,
                    hasStravaStickers = state.stickers.any { it.stravaKind != null },
                    session = state.stravaSession,
                    onCancelSession = onCancelTemplate,
                    onFinishSession = vm::finishStravaSession,
                    onSize = vm::setSelectedStickerSize,
                    onSaveTemplate = vm::saveStravaTemplate,
                    onImport = onImportSticker,
                    onStrava = onStrava,
                    onAdd = vm::addSticker,
                    onDeleteAsset = vm::deleteStickerAsset,
                    onFlip = vm::flipSelectedSticker,
                    onDeleteSelected = vm::deleteSelectedSticker,
                    onDone = { vm.selectSticker(null) },
                )
                EditorTool.UPSCALE -> {
                    val source = state.source
                    if (source != null) {
                        UpscalePanel(
                            width = source.width,
                            height = source.height,
                            state = state.upscale,
                            onStart = vm::startUpscale,
                            onCancel = vm::cancelUpscale,
                            onUndo = vm::undoUpscale,
                        )
                    }
                }
                EditorTool.CROP -> CropPanel(
                    aspect = state.cropAspect,
                    outputSize = state.outputSize,
                    fill = state.cropFill,
                    filled = state.margin != null,
                    busy = state.marginBusy,
                    onAspect = vm::setCropAspect,
                    onFill = vm::setCropFill,
                )
                EditorTool.RESIZE -> {
                    val base = state.baseSize
                    if (base != null) {
                        ResizePanel(
                            sourceWidth = base.width,
                            sourceHeight = base.height,
                            cropped = state.crop != null,
                            filled = state.margin != null,
                            originalWidth = state.originalWidth,
                            originalHeight = state.originalHeight,
                            spec = state.resize,
                            onSpec = vm::setResize,
                        )
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ filters

@Composable
private fun FilterPanel(
    filters: List<FilterItem>,
    thumbs: Map<String, Bitmap>,
    selectedId: String,
    intensity: Float,
    onSelect: (String) -> Unit,
    onIntensity: (Float) -> Unit,
    onImport: () -> Unit,
    onDelete: (FilterItem) -> Unit,
) {
    var pendingDelete by remember { mutableStateOf<FilterItem?>(null) }
    Column(Modifier.fillMaxWidth()) {
        if (selectedId != FilterPresets.ORIGINAL_ID) {
            ValueSlider(
                label = "강도",
                value = intensity,
                range = 0f..1f,
                onChange = onIntensity,
                display = { "${(it * 100).roundToInt()}" },
            )
        } else {
            HintText("필터를 고르세요 · .cube 파일로 내 필터 추가 (길게 누르면 삭제)")
        }
        Spacer(Modifier.height(6.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(filters, key = { it.id }) { item ->
                ThumbTile(
                    label = item.name,
                    bitmap = thumbs[item.id],
                    selected = item.id == selectedId,
                    onClick = { onSelect(item.id) },
                    onLongClick = if (item.isCustom) ({ pendingDelete = item }) else null,
                )
            }
            item(key = "import-cube") {
                ActionTile(label = "내 필터", icon = Icons.Filled.Add, onClick = onImport)
            }
        }
    }
    pendingDelete?.let { item ->
        ConfirmDialog(
            title = "'${item.name}' 필터를 삭제할까요?",
            confirmLabel = "삭제",
            onConfirm = {
                onDelete(item)
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null },
        )
    }
}

// ------------------------------------------------------------------ adjustments

private class AdjustControl(
    val label: String,
    val range: ClosedFloatingPointRange<Float>,
    val get: (Adjustments) -> Float,
    val set: (Adjustments, Float) -> Adjustments,
)

private val adjustControls = listOf(
    AdjustControl("밝기", -1f..1f, { it.brightness }, { a, v -> a.copy(brightness = v) }),
    AdjustControl("대비", -1f..1f, { it.contrast }, { a, v -> a.copy(contrast = v) }),
    AdjustControl("채도", -1f..1f, { it.saturation }, { a, v -> a.copy(saturation = v) }),
    AdjustControl("색온도", -1f..1f, { it.warmth }, { a, v -> a.copy(warmth = v) }),
    AdjustControl("틴트", -1f..1f, { it.tint }, { a, v -> a.copy(tint = v) }),
    AdjustControl("하이라이트", -1f..1f, { it.highlights }, { a, v -> a.copy(highlights = v) }),
    AdjustControl("그림자", -1f..1f, { it.shadows }, { a, v -> a.copy(shadows = v) }),
    AdjustControl("페이드", 0f..1f, { it.fade }, { a, v -> a.copy(fade = v) }),
    AdjustControl("비네팅", -1f..1f, { it.vignette }, { a, v -> a.copy(vignette = v) }),
)

@Composable
private fun AdjustPanel(
    adjust: Adjustments,
    onChange: ((Adjustments) -> Adjustments) -> Unit,
    onReset: () -> Unit,
) {
    var selectedIndex by rememberSaveable { mutableIntStateOf(0) }
    val control = adjustControls[selectedIndex]
    Column(Modifier.fillMaxWidth()) {
        ValueSlider(
            label = control.label,
            value = control.get(adjust),
            range = control.range,
            onChange = { v ->
                // Snap to neutral near zero so it is easy to switch an adjustment off.
                val snapped = if (abs(v) < 0.03f) 0f else v
                onChange { a -> control.set(a, snapped) }
            },
            display = { "${(it * 100).roundToInt()}" },
        )
        Spacer(Modifier.height(6.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(adjustControls) { index, c ->
                FilterChip(
                    selected = index == selectedIndex,
                    onClick = { selectedIndex = index },
                    label = { Text(if (c.get(adjust) != 0f) "${c.label} •" else c.label) },
                )
            }
            item {
                AssistChip(
                    onClick = onReset,
                    label = { Text("초기화") },
                    leadingIcon = { Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp)) },
                )
            }
        }
    }
}

// ------------------------------------------------------------------ stickers

@Composable
private fun StickerPanel(
    library: List<StickerAsset>,
    hasSelection: Boolean,
    selectedWidth: Float?,
    /** Width of the visible (cropped) area as a fraction of the photo; the slider works in it. */
    visibleWidth: Float,
    hasStravaStickers: Boolean,
    session: StravaSession?,
    onCancelSession: () -> Unit,
    onFinishSession: () -> Unit,
    onSize: (Float) -> Unit,
    onSaveTemplate: (String) -> Unit,
    onImport: () -> Unit,
    onStrava: () -> Unit,
    onAdd: (StickerAsset) -> Unit,
    onDeleteAsset: (StickerAsset) -> Unit,
    onFlip: () -> Unit,
    onDeleteSelected: () -> Unit,
    onDone: () -> Unit,
) {
    var pendingDelete by remember { mutableStateOf<StickerAsset?>(null) }
    var namingTemplate by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        if (session != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    session.templateName?.let { "템플릿 '$it' 적용 중" } ?: "Strava 스티커 추가됨",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onCancelSession) { Text("취소") }
                TextButton(onClick = onFinishSession) {
                    Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("완료")
                }
            }
        }
        if (hasSelection && selectedWidth != null && visibleWidth > 0f) {
            ValueSlider(
                label = "크기 (화면 폭 대비)",
                value = (selectedWidth / visibleWidth).coerceIn(0.05f, 1.5f),
                range = 0.05f..1.5f,
                onChange = { onSize(it * visibleWidth) },
                display = { "${(it * 100).roundToInt()}%" },
            )
        }
        if (hasSelection) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onFlip) {
                    Icon(Icons.Filled.Flip, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("좌우 반전")
                }
                TextButton(onClick = onDeleteSelected) {
                    Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("삭제")
                }
                Spacer(Modifier.weight(1f))
                // While Strava stickers are pending, 완료 sits in the row above.
                if (session == null) {
                    TextButton(onClick = onDone) {
                        Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("완료")
                    }
                }
            }
        } else if (session == null) {
            HintText("탭해서 선택 · 드래그로 이동 · 모서리 핸들이나 두 손가락으로 크기 조절")
        }
        Spacer(Modifier.height(6.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "strava") {
                ActionTile(label = "Strava", icon = Icons.Filled.DirectionsRun, onClick = onStrava)
            }
            if (hasStravaStickers) {
                item(key = "save-template") {
                    ActionTile(label = "템플릿 저장", icon = Icons.Filled.Bookmark, onClick = { namingTemplate = true })
                }
            }
            item(key = "import-sticker") {
                ActionTile(label = "PNG 추가", icon = Icons.Filled.Add, onClick = onImport)
            }
            items(library, key = { it.path }) { asset ->
                ThumbTile(
                    label = null,
                    bitmap = asset.thumbnail,
                    selected = false,
                    contentScale = ContentScale.Fit,
                    onClick = { onAdd(asset) },
                    onLongClick = { pendingDelete = asset },
                )
            }
        }
    }
    if (namingTemplate) {
        TemplateNameDialog(
            onSave = { name ->
                onSaveTemplate(name)
                namingTemplate = false
            },
            onDismiss = { namingTemplate = false },
        )
    }
    pendingDelete?.let { asset ->
        ConfirmDialog(
            title = "보관함에서 이 스티커를 삭제할까요?",
            confirmLabel = "삭제",
            onConfirm = {
                onDeleteAsset(asset)
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null },
        )
    }
}

// ------------------------------------------------------------------ resize

// ------------------------------------------------------------------ AI upscale

@Composable
private fun UpscalePanel(
    width: Int,
    height: Int,
    state: UpscaleUiState,
    onStart: (Int) -> Unit,
    onCancel: () -> Unit,
    onUndo: () -> Unit,
) {
    val choices = UpscaleMath.choices(width, height, BitmapIO.MAX_EDIT_EDGE)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        if (state.running) {
            Text(
                "AI 화질 개선 중… ${(state.progress * 100).roundToInt()}%",
                style = MaterialTheme.typography.titleSmall,
            )
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "폰 안에서 처리해요. 사진 크기에 따라 1~3분 걸릴 수 있어요.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onCancel) { Text("취소") }
            }
            return@Column
        }
        Text(
            "흐리거나 작은 사진을 AI로 선명하게 키워요 · 지금 $width × $height",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        if (choices.isEmpty()) {
            Text(
                "이미 충분히 큰 사진이에요 (최대 ${BitmapIO.MAX_EDIT_EDGE}px). 작은 사진에서 효과가 커요.",
                style = MaterialTheme.typography.bodySmall,
            )
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                choices.forEach { c ->
                    Button(onClick = { onStart(c.factor) }) {
                        Text("×${c.factor}  ${c.outWidth}×${c.outHeight}")
                    }
                }
            }
        }
        if (state.appliedFactor != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "×${state.appliedFactor} 적용됨",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onUndo) { Text("되돌리기") }
            }
        }
        state.error?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }
}

// ------------------------------------------------------------------ crop

@Composable
private fun CropPanel(
    aspect: CropAspect,
    outputSize: PixelSize?,
    /** Formats keep the whole photo and fill the missing space (true) or cut it (false). */
    fill: Boolean,
    /** Margins are currently added. */
    filled: Boolean,
    busy: Boolean,
    onAspect: (CropAspect) -> Unit,
    onFill: (Boolean) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        HintText(
            when {
                busy -> "여백을 채우는 중…"
                aspect.ratio == null -> "인스타 비율을 고르세요 · 고르면 저장 크기가 가로 1080으로 맞춰져요"
                filled -> "사진 전체가 들어가도록 빈 곳을 사진 색으로 채웠어요"
                fill -> "사진이 이미 이 비율이에요"
                else -> "드래그로 위치 · 두 손가락으로 크기 조절"
            },
        )
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = fill,
                onClick = { onFill(true) },
                enabled = !busy,
                label = { Text("여백 채우기") },
            )
            FilterChip(
                selected = !fill,
                onClick = { onFill(false) },
                enabled = !busy,
                label = { Text("자르기") },
            )
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(CropAspect.entries, key = { it.name }) { a ->
                FilterChip(
                    selected = a == aspect,
                    onClick = { onAspect(a) },
                    enabled = !busy,
                    label = { Text(if (a.ratio == null) a.label else "${a.label} ${a.description}") },
                )
            }
        }
        if (outputSize != null) {
            Text(
                "저장 크기  ${outputSize.width} × ${outputSize.height}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}

// ------------------------------------------------------------------ resize

// ------------------------------------------------------------------ AI upscale

@Composable
private fun UpscalePanel(
    width: Int,
    height: Int,
    state: UpscaleUiState,
    onStart: (Int) -> Unit,
    onCancel: () -> Unit,
    onUndo: () -> Unit,
) {
    val choices = UpscaleMath.choices(width, height, BitmapIO.MAX_EDIT_EDGE)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        if (state.running) {
            Text(
                "AI 화질 개선 중… ${(state.progress * 100).roundToInt()}%",
                style = MaterialTheme.typography.titleSmall,
            )
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "폰 안에서 처리해요. 사진 크기에 따라 1~3분 걸릴 수 있어요.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onCancel) { Text("취소") }
            }
            return@Column
        }
        Text(
            "흐리거나 작은 사진을 AI로 선명하게 키워요 · 지금 $width × $height",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        if (choices.isEmpty()) {
            Text(
                "이미 충분히 큰 사진이에요 (최대 ${BitmapIO.MAX_EDIT_EDGE}px). 작은 사진에서 효과가 커요.",
                style = MaterialTheme.typography.bodySmall,
            )
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                choices.forEach { c ->
                    Button(onClick = { onStart(c.factor) }) {
                        Text("×${c.factor}  ${c.outWidth}×${c.outHeight}")
                    }
                }
            }
        }
        if (state.appliedFactor != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "×${state.appliedFactor} 적용됨",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onUndo) { Text("되돌리기") }
            }
        }
        state.error?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }
}

// ------------------------------------------------------------------ crop

@Composable
private fun CropPanel(aspect: CropAspect, outputSize: PixelSize?, onAspect: (CropAspect) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        HintText(
            if (aspect.ratio == null) {
                "인스타 비율을 고르세요 · 고르면 저장 크기가 가로 1080으로 맞춰져요"
            } else {
                "드래그로 위치 · 두 손가락으로 크기 조절"
            },
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(CropAspect.entries, key = { it.name }) { a ->
                FilterChip(
                    selected = a == aspect,
                    onClick = { onAspect(a) },
                    label = { Text(if (a.ratio == null) a.label else "${a.label} ${a.description}") },
                )
            }
        }
        if (outputSize != null) {
            Text(
                "저장 크기  ${outputSize.width} × ${outputSize.height}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}

// ------------------------------------------------------------------ resize

private val longEdgePresets = listOf(2048, 1440, 1080, 720)

@Composable
private fun ResizePanel(
    sourceWidth: Int,
    sourceHeight: Int,
    cropped: Boolean,
    /** Margins were added to fit a format. */
    filled: Boolean,
    originalWidth: Int,
    originalHeight: Int,
    spec: ResizeSpec,
    onSpec: (ResizeSpec) -> Unit,
) {
    val output = ResizeMath.target(sourceWidth, sourceHeight, spec)
    val percent = when (spec) {
        ResizeSpec.Original -> 100
        is ResizeSpec.Percent -> spec.percent
        is ResizeSpec.LongEdge, is ResizeSpec.Width -> (output.width * 100f / sourceWidth).roundToInt()
    }
    val capped = !cropped && !filled && originalWidth > 0 &&
        max(originalWidth, originalHeight) > max(sourceWidth, sourceHeight)
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text("저장 크기  ${output.width} × ${output.height}", style = MaterialTheme.typography.titleSmall)
            Text(
                when {
                    cropped -> "자른 크기 $sourceWidth × $sourceHeight"
                    filled -> "여백 포함 $sourceWidth × $sourceHeight"
                    capped -> "원본 $originalWidth × $originalHeight · 편집 해상도 $sourceWidth × $sourceHeight"
                    else -> "원본 $sourceWidth × $sourceHeight"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        ValueSlider(
            label = "비율",
            value = percent.toFloat().coerceIn(5f, 100f),
            range = 5f..100f,
            steps = 18,
            onChange = { v ->
                val p = ((v / 5f).roundToInt() * 5).coerceIn(5, 100)
                onSpec(if (p >= 100) ResizeSpec.Original else ResizeSpec.Percent(p))
            },
            display = { "${it.roundToInt()}%" },
        )
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = spec == ResizeSpec.Original,
                onClick = { onSpec(ResizeSpec.Original) },
                label = { Text("원본") },
            )
            FilterChip(
                selected = spec == ResizeSpec.INSTAGRAM,
                onClick = { onSpec(ResizeSpec.INSTAGRAM) },
                label = { Text("인스타 가로 1080") },
            )
            longEdgePresets.forEach { px ->
                FilterChip(
                    selected = spec == ResizeSpec.LongEdge(px),
                    onClick = { onSpec(ResizeSpec.LongEdge(px)) },
                    label = { Text("긴 변 $px") },
                )
            }
        }
    }
}

// ------------------------------------------------------------------ save

@Composable
fun SaveDialog(
    outputSize: PixelSize?,
    format: ExportFormat,
    quality: Int,
    onOptionsChange: (ExportFormat, Int) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("갤러리에 저장") },
        text = {
            Column {
                if (outputSize != null) {
                    Text("크기  ${outputSize.width} × ${outputSize.height}", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(12.dp))
                }
                Text("형식", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExportFormat.entries.forEach { f ->
                        FilterChip(
                            selected = f == format,
                            onClick = { onOptionsChange(f, quality) },
                            label = { Text(f.label) },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (format.supportsQuality) {
                    Text("품질 $quality", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = quality.toFloat(),
                        onValueChange = { onOptionsChange(format, it.roundToInt()) },
                        valueRange = 50f..100f,
                    )
                } else {
                    Text(
                        "PNG는 무손실이라 파일이 커요",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("저장") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}

// ------------------------------------------------------------------ shared pieces

@Composable
private fun ValueSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    display: (Float) -> String,
    steps: Int = 0,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            modifier = Modifier.width(64.dp),
        )
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            steps = steps,
            modifier = Modifier.weight(1f),
        )
        Text(
            display(value),
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.End,
            modifier = Modifier.width(44.dp),
        )
    }
}

@Composable
private fun HintText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ThumbTile(
    label: String?,
    bitmap: Bitmap?,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    contentScale: ContentScale = ContentScale.Crop,
    tileSize: Dp = 64.dp,
) {
    val image = remember(bitmap) { bitmap?.asImageBitmap() }
    val shape = RoundedCornerShape(10.dp)
    val borderColor = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(tileSize + 4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(tileSize)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(2.dp, borderColor, shape)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick),
            contentAlignment = Alignment.Center,
        ) {
            if (image != null) {
                Image(
                    bitmap = image,
                    contentDescription = label,
                    contentScale = contentScale,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(if (contentScale == ContentScale.Fit) 6.dp else 0.dp),
                )
            } else {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            }
        }
        if (label != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ActionTile(label: String, icon: ImageVector, onClick: () -> Unit, tileSize: Dp = 64.dp) {
    val shape = RoundedCornerShape(10.dp)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(tileSize + 4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(tileSize)
                .clip(shape)
                .border(1.dp, MaterialTheme.colorScheme.outline, shape)
                .combinedClickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = label)
        }
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

@Composable
private fun TemplateNameDialog(onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("템플릿으로 저장") },
        text = {
            Column {
                Text(
                    "지금 사진의 Strava 스티커 종류·위치·크기·색과 자르기 비율을 저장해요. " +
                        "Strava에서 기록을 불러올 때 고르면 같은 배치로 들어가요.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(30) },
                    label = { Text("이름") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name) }) { Text("저장") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}

@Composable
private fun ConfirmDialog(title: String, confirmLabel: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}
