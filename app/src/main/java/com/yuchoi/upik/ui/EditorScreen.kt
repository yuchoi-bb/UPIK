package com.yuchoi.upik.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Healing
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.DirectionsRun
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.PhotoFilter
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PhotoSizeSelectLarge
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuchoi.upik.BuildConfig
import com.yuchoi.upik.editor.EditorTool
import com.yuchoi.upik.card.CardViewModel
import com.yuchoi.upik.editor.EditorViewModel
import com.yuchoi.upik.editor.StravaStage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(vm: EditorViewModel, cardVm: CardViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val cards by cardVm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHost = remember { SnackbarHostState() }

    // Photos come from the phone's gallery app; the system photo picker is the fallback.
    val pickFromGallery = rememberLauncherForActivityResult(PickImageFromGallery()) { uri ->
        if (uri != null) vm.openImage(uri)
    }
    val pickWithPhotoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.openImage(uri)
    }
    val pickSticker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importSticker(uri)
    }
    val pickCube = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importCube(uri)
    }
    val launchPhotoPicker: () -> Unit = {
        pickWithPhotoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    val launchImagePicker: () -> Unit = {
        try {
            pickFromGallery.launch(Unit)
        } catch (e: ActivityNotFoundException) {
            launchPhotoPicker()
        }
    }
    val launchStravaLogin: () -> Unit = {
        vm.stravaAuthorizeUri()?.let { uri ->
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, uri))
            } catch (e: ActivityNotFoundException) {
                // Neither the Strava app nor a browser is available.
            }
        }
    }

    var showOriginal by remember { mutableStateOf(false) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var showCloseDialog by remember { mutableStateOf(false) }
    var confirmCancelTemplate by remember { mutableStateOf(false) }
    var showLicenses by remember { mutableStateOf(false) }

    // Back / 취소 after adding Strava stickers takes them off again (asks first if they were
    // already adjusted); the photo stays.
    val cancelTemplate: () -> Unit = {
        if (state.stravaSession?.modified == true) {
            confirmCancelTemplate = true
        } else {
            vm.cancelStravaSession()
        }
    }

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        // A photo refined for the share cards: hand the saved result back and return there.
        val saved = message.savedUri
        if (saved != null && cards.refineIndex != null) {
            vm.consumeMessage(message.id)
            cardVm.replaceRefined(saved)
            vm.closeImage()
            return@LaunchedEffect
        }
        val result = snackbarHost.showSnackbar(
            message = message.text,
            actionLabel = if (message.savedUri != null) "공유" else null,
            withDismissAction = message.savedUri == null,
            duration = SnackbarDuration.Short,
        )
        if (result == SnackbarResult.ActionPerformed) {
            message.savedUri?.let { shareImage(context, it) }
        }
        vm.consumeMessage(message.id)
    }

    // Back steps back one level: added Strava stickers → sticker selection → close the photo.
    BackHandler(enabled = state.hasImage) {
        when {
            state.stravaSession != null -> cancelTemplate()
            state.selectedStickerId != null -> vm.selectSticker(null)
            else -> showCloseDialog = true
        }
    }

    // Wide landscape screens (tablets) put the tools beside the photo instead of below it.
    val configuration = LocalConfiguration.current
    val sideLayout = configuration.screenWidthDp > configuration.screenHeightDp && configuration.screenWidthDp >= 600

    if (!state.hasImage && cards.open) {
        CardScreen(cardVm = cardVm, editorVm = vm)
    } else Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                // While editing on a phone the room goes to the buttons.
                title = { if (!state.hasImage || sideLayout) Text("UPIK") },
                navigationIcon = {
                    if (state.hasImage) {
                        IconButton(onClick = { showCloseDialog = true }) {
                            Icon(Icons.Filled.Close, contentDescription = "편집 닫기")
                        }
                    }
                },
                actions = {
                    if (state.hasImage) {
                        TextButton(
                            onClick = vm::undo,
                            enabled = state.canUndo,
                            contentPadding = PaddingValues(horizontal = 10.dp),
                        ) { Text("이전") }
                        TextButton(
                            onClick = vm::redo,
                            enabled = state.canRedo,
                            contentPadding = PaddingValues(horizontal = 10.dp),
                        ) { Text("이후") }
                        HoldToCompareButton(onHoldChange = { showOriginal = it })
                        IconButton(onClick = launchImagePicker) {
                            Icon(Icons.Filled.AddPhotoAlternate, contentDescription = "다른 사진 열기")
                        }
                        IconButton(
                            onClick = { showSaveDialog = true },
                            enabled = !state.isSaving && !state.upscale.running,
                        ) {
                            Icon(Icons.Filled.Save, contentDescription = "저장")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        bottomBar = {
            if (state.hasImage && !sideLayout) ToolBar(selected = state.tool, onSelect = vm::selectTool)
        },
        snackbarHost = { SnackbarHost(snackbarHost) },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            if (!state.hasImage) {
                EmptyState(
                    loading = state.isLoading,
                    onCards = {
                        cardVm.open()
                        vm.openStrava()
                    },
                    onPick = launchImagePicker,
                    onPickAlternative = launchPhotoPicker,
                    onLicenses = { showLicenses = true },
                )
            } else {
                val editorCanvas: @Composable (Modifier) -> Unit = { canvasModifier ->
                    EditorCanvas(
                        preview = state.preview,
                        original = state.previewSource,
                        showOriginal = showOriginal,
                        stickers = state.stickers,
                        selectedStickerId = state.selectedStickerId,
                        stickerEditing = state.tool == EditorTool.STICKER,
                        crop = state.crop,
                        cropEditing = state.tool == EditorTool.CROP,
                        onSelectSticker = vm::selectSticker,
                        onTransformSticker = vm::transformSticker,
                        onResizeSticker = vm::resizeSticker,
                        onTransformCrop = vm::transformCrop,
                        eraseEditing = state.tool == EditorTool.ERASE,
                        eraseStrokes = state.erase.strokes,
                        eraseBrushDp = state.erase.brushDp,
                        onAddEraseStroke = vm::addEraseStroke,
                        modifier = canvasModifier,
                    )
                }
                val toolPanel: @Composable () -> Unit = {
                    ToolPanel(
                        state = state,
                        vm = vm,
                        onImportSticker = { pickSticker.launch(arrayOf("image/png", "image/webp")) },
                        onImportCube = { pickCube.launch(arrayOf("*/*")) },
                        onStrava = vm::openStrava,
                        onCancelTemplate = cancelTemplate,
                    )
                }
                if (sideLayout) {
                    // Landscape (tablet): photo on the left, tools in a wide column on the right.
                    Row(Modifier.fillMaxSize()) {
                        editorCanvas(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                        Column(
                            Modifier
                                .width(SidePanelWidth)
                                .fillMaxHeight()
                                .background(MaterialTheme.colorScheme.surface),
                        ) {
                            Box(
                                Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState()),
                            ) {
                                toolPanel()
                            }
                            ToolBar(selected = state.tool, onSelect = vm::selectTool)
                        }
                    }
                } else {
                    Column(Modifier.fillMaxSize()) {
                        editorCanvas(
                            Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                        )
                        toolPanel()
                    }
                }
            }
            if (state.isSaving || (state.isLoading && state.hasImage)) {
                BusyOverlay(if (state.isSaving) "저장 중…" else "불러오는 중…")
            }
        }
    }

    if (showSaveDialog) {
        SaveDialog(
            outputSize = state.outputSize,
            format = state.exportFormat,
            quality = state.exportQuality,
            onOptionsChange = vm::setExportOptions,
            onDismiss = { showSaveDialog = false },
            onConfirm = {
                showSaveDialog = false
                vm.save()
            },
        )
    }

    // In the share cards the activity list is part of the screen; the dialog only logs in.
    if (state.strava.visible && !(cards.open && !state.hasImage && state.strava.stage == StravaStage.LIST)) {
        StravaDialog(
            state = state.strava,
            onDismiss = vm::closeStrava,
            onSaveCredentials = vm::saveStravaCredentials,
            onEditCredentials = vm::editStravaCredentials,
            onLogin = launchStravaLogin,
            onRetry = vm::retryStrava,
            onSelect = vm::selectStravaActivity,
            onLoadMore = vm::loadMoreStravaActivities,
            onToggle = vm::toggleStravaSticker,
            onColor = vm::setStravaColor,
            onTemplate = vm::selectStravaTemplate,
            onDeleteTemplate = vm::deleteStravaTemplate,
            onGenerate = vm::generateStravaStickers,
            onDisconnect = vm::disconnectStrava,
        )
    }

    val updatePrompt = state.updatePrompt
    if (updatePrompt != null && state.showUpdatePrompt) {
        UpdateDialog(
            prompt = updatePrompt,
            editing = state.hasImage,
            stableSigned = BuildConfig.STABLE_SIGNED,
            onDownload = vm::startUpdateDownload,
            onSkip = vm::skipUpdate,
            onCloseFailure = vm::dismissUpdateFailure,
        )
    }

    if (showLicenses) LicensesDialog(onDismiss = { showLicenses = false })

    if (confirmCancelTemplate) {
        AlertDialog(
            onDismissRequest = { confirmCancelTemplate = false },
            title = { Text("템플릿을 취소할까요?") },
            text = { Text("붙인 Strava 스티커를 떼고 자르기도 적용 전으로 돌려요. 사진은 그대로예요.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmCancelTemplate = false
                    vm.cancelStravaSession()
                }) { Text("템플릿 취소") }
            },
            dismissButton = {
                TextButton(onClick = { confirmCancelTemplate = false }) { Text("계속 편집") }
            },
        )
    }

    if (showCloseDialog) {
        AlertDialog(
            onDismissRequest = { showCloseDialog = false },
            title = { Text("사진을 닫을까요?") },
            text = { Text("저장하지 않은 편집 내용은 사라져요.") },
            confirmButton = {
                TextButton(onClick = {
                    showCloseDialog = false
                    vm.closeImage()
                }) { Text("사진 닫기", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showCloseDialog = false }) { Text("계속 편집") }
            },
        )
    }
}

private val SidePanelWidth = 400.dp

@Composable
private fun ToolBar(selected: EditorTool, onSelect: (EditorTool) -> Unit) {
    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
        EditorTool.entries.forEach { tool ->
            NavigationBarItem(
                selected = tool == selected,
                onClick = { onSelect(tool) },
                icon = { Icon(tool.icon, contentDescription = null) },
                label = { Text(tool.label) },
            )
        }
    }
}

private val EditorTool.label: String
    get() = when (this) {
        EditorTool.FILTER -> "필터"
        EditorTool.ADJUST -> "조정"
        EditorTool.UPSCALE -> "화질"
        EditorTool.ERASE -> "지우기"
        EditorTool.STICKER -> "스티커"
        EditorTool.CROP -> "자르기"
        EditorTool.RESIZE -> "크기"
    }

private val EditorTool.icon: ImageVector
    get() = when (this) {
        EditorTool.FILTER -> Icons.Filled.PhotoFilter
        EditorTool.ADJUST -> Icons.Filled.Tune
        EditorTool.UPSCALE -> Icons.Filled.AutoFixHigh
        EditorTool.ERASE -> Icons.Filled.Healing
        EditorTool.STICKER -> Icons.Filled.EmojiEmotions
        EditorTool.CROP -> Icons.Filled.Crop
        EditorTool.RESIZE -> Icons.Filled.PhotoSizeSelectLarge
    }

/** Shows the unedited photo while pressed. */
@Composable
private fun HoldToCompareButton(onHoldChange: (Boolean) -> Unit) {
    val currentOnHoldChange by rememberUpdatedState(onHoldChange)
    Box(
        modifier = Modifier
            .size(48.dp)
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    currentOnHoldChange(true)
                    try {
                        awaitRelease()
                    } finally {
                        currentOnHoldChange(false)
                    }
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Filled.Compare, contentDescription = "길게 눌러 원본 보기")
    }
}

@Composable
private fun EmptyState(
    loading: Boolean,
    onCards: () -> Unit,
    onPick: () -> Unit,
    onPickAlternative: () -> Unit,
    onLicenses: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.Filled.AutoAwesome,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(56.dp),
        )
        Spacer(Modifier.height(16.dp))
        Text("UPIK", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(8.dp))
        Text(
            "훈련 기록을 사진 · 페이스·심박 · 인터벌 카드로",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(32.dp))
        if (loading) {
            CircularProgressIndicator()
        } else {
            Button(onClick = onCards) {
                Icon(Icons.Filled.DirectionsRun, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("기록 카드 만들기")
            }
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onPick) {
                Icon(Icons.Filled.PhotoLibrary, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("사진 편집")
            }
            TextButton(onClick = onPickAlternative) { Text("포토 피커에서 선택") }
        }
        Spacer(Modifier.height(24.dp))
        Text(
            "v${BuildConfig.VERSION_NAME}" +
                if (BuildConfig.STABLE_SIGNED) " · 자동 업데이트" else " · 임시 서명 (자동 업데이트 안 됨)",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = onLicenses) {
            Text("오픈소스 라이선스", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun LicensesDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val text = remember {
        runCatching {
            context.assets.open("licenses/third_party.txt").bufferedReader().use { it.readText() }
        }.getOrDefault("")
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("오픈소스 라이선스") },
        text = {
            Text(
                text,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("닫기") } },
    )
}

@Composable
private fun BusyOverlay(text: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.5f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Spacer(Modifier.height(12.dp))
            Text(text, color = Color.White)
        }
    }
}

private fun shareImage(context: Context, uri: Uri) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "image/*"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, "공유"))
}
