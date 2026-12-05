package com.yuchoi.upik.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.yuchoi.upik.core.strava.StickerColor
import com.yuchoi.upik.core.strava.StravaActivity
import com.yuchoi.upik.core.strava.StravaFormat
import com.yuchoi.upik.core.strava.StravaStickerKind
import com.yuchoi.upik.data.strava.StravaRepository
import com.yuchoi.upik.editor.StravaStage
import com.yuchoi.upik.editor.StravaUiState

@Composable
fun StravaDialog(
    state: StravaUiState,
    onDismiss: () -> Unit,
    onSaveCredentials: (clientId: String, clientSecret: String) -> Unit,
    onEditCredentials: () -> Unit,
    onLogin: () -> Unit,
    onRetry: () -> Unit,
    onSelect: (Long) -> Unit,
    onLoadMore: () -> Unit,
    onToggle: (StravaStickerKind) -> Unit,
    onColor: (StickerColor) -> Unit,
    onTemplate: (String?) -> Unit,
    onDeleteTemplate: (String) -> Unit,
    onGenerate: () -> Unit,
    onDisconnect: () -> Unit,
) {
    val busy = state.stage == StravaStage.LOADING || state.stage == StravaStage.GENERATING
    Dialog(onDismissRequest = { if (!busy) onDismiss() }) {
        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface) {
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
            ) {
                Text("Strava 기록 스티커", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(12.dp))
                when (state.stage) {
                    StravaStage.SETUP -> SetupContent(state, onDismiss, onSaveCredentials)
                    StravaStage.LOGIN -> LoginContent(state, onDismiss, onLogin, onEditCredentials)
                    StravaStage.LOADING -> BusyContent("Strava에서 기록을 불러오는 중…")
                    StravaStage.GENERATING -> BusyContent("스티커를 만드는 중…")
                    StravaStage.LIST -> ListContent(
                        state, onDismiss, onSelect, onLoadMore, onToggle, onColor, onTemplate, onDeleteTemplate,
                        onGenerate, onDisconnect,
                    )
                    StravaStage.ERROR -> ErrorContent(state, onDismiss, onRetry)
                }
            }
        }
    }
}

@Composable
private fun SetupContent(
    state: StravaUiState,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
) {
    val context = LocalContext.current
    var clientId by rememberSaveable { mutableStateOf(state.clientId) }
    // Not saveable on purpose: the secret should not end up in saved instance state.
    var clientSecret by remember { mutableStateOf(state.clientSecret) }
    var showSecret by remember { mutableStateOf(false) }
    Column {
        Text("처음 한 번만 설정하면 돼요.", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))
        Text(
            "1. 아래 버튼으로 Strava API 설정을 열어 앱을 만드세요\n" +
                "2. Authorization Callback Domain에 localhost 입력\n" +
                "3. 만든 앱의 Client ID와 Client Secret을 아래에 입력",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = { openUrl(context, StravaRepository.SETTINGS_URL) }) {
            Text("Strava API 설정 열기")
        }
        OutlinedTextField(
            value = clientId,
            onValueChange = { value -> clientId = value.filter { it.isDigit() } },
            label = { Text("Client ID") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = clientSecret,
            onValueChange = { clientSecret = it.trim() },
            label = { Text("Client Secret") },
            singleLine = true,
            visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = {
                IconButton(onClick = { showSecret = !showSecret }) {
                    Icon(
                        if (showSecret) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = if (showSecret) "숨기기" else "보기",
                    )
                }
            },
            supportingText = {
                Text("${clientSecret.length}자 · Strava Secret은 보통 40자예요")
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "입력값은 이 폰에만 암호화해서 저장돼요.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
        ErrorLine(state.error)
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss) { Text("닫기") }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = { onSave(clientId, clientSecret) },
                enabled = clientId.isNotBlank() && clientSecret.isNotBlank(),
            ) { Text("저장") }
        }
    }
}

@Composable
private fun LoginContent(
    state: StravaUiState,
    onDismiss: () -> Unit,
    onLogin: () -> Unit,
    onEditCredentials: () -> Unit,
) {
    var showSecret by remember { mutableStateOf(false) }
    Column {
        Text(
            "Strava에 로그인해서 '활동 보기' 권한을 허용해 주세요.\n" +
                "Strava 앱이 있으면 앱에서 바로 승인돼요.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "저장된 Client ID: ${state.clientId.ifEmpty { "없음" }}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "저장된 Secret: " + if (showSecret) state.clientSecret else maskSecret(state.clientSecret),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { showSecret = !showSecret }) { Text(if (showSecret) "숨기기" else "보기") }
        }
        ErrorLine(state.error)
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onEditCredentials) { Text("API 설정") }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onDismiss) { Text("닫기") }
            Spacer(Modifier.width(4.dp))
            Button(onClick = onLogin) { Text("로그인") }
        }
    }
}

@Composable
private fun BusyContent(text: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
        Spacer(Modifier.width(16.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ListContent(
    state: StravaUiState,
    onDismiss: () -> Unit,
    onSelect: (Long) -> Unit,
    onLoadMore: () -> Unit,
    onToggle: (StravaStickerKind) -> Unit,
    onColor: (StickerColor) -> Unit,
    onTemplate: (String?) -> Unit,
    onDeleteTemplate: (String) -> Unit,
    onGenerate: () -> Unit,
    onDisconnect: () -> Unit,
) {
    val template = state.templates.firstOrNull { it.id == state.templateId }
    // Scrolling to the end of the list loads older activities.
    val listScroll = rememberScrollState()
    val nearEnd by remember {
        derivedStateOf {
            listScroll.maxValue in 1 until Int.MAX_VALUE && listScroll.value >= listScroll.maxValue - 120
        }
    }
    LaunchedEffect(nearEnd, state.activities.size) {
        if (nearEnd) onLoadMore()
    }
    Column {
        Text("활동", style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(4.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 260.dp)
                .verticalScroll(listScroll),
        ) {
            if (state.activities.isEmpty()) {
                Text(
                    "최근 활동이 없어요",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            }
            state.activities.forEach { activity ->
                ActivityRow(
                    activity = activity,
                    selected = activity.id == state.selectedId,
                    suggested = activity.id == state.suggestedId,
                    onClick = { onSelect(activity.id) },
                )
            }
            if (state.activities.isNotEmpty()) MoreFooter(state, onLoadMore)
        }
        Spacer(Modifier.height(12.dp))
        Text("템플릿", style = MaterialTheme.typography.labelLarge)
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = template == null,
                onClick = { onTemplate(null) },
                label = { Text("직접 선택") },
            )
            state.templates.forEach { t ->
                FilterChip(
                    selected = t.id == state.templateId,
                    onClick = { onTemplate(t.id) },
                    label = { Text(t.name) },
                )
            }
        }
        if (template != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    template.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (!template.builtIn) {
                    TextButton(onClick = { onDeleteTemplate(template.id) }) { Text("삭제") }
                }
            }
        } else {
            Spacer(Modifier.height(4.dp))
            Text("스티커", style = MaterialTheme.typography.labelLarge)
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StravaStickerKind.selectable.forEach { kind ->
                    FilterChip(
                        selected = state.options.isOn(kind),
                        onClick = { onToggle(kind) },
                        label = { Text(kind.label) },
                    )
                }
                val o = state.options
                if (o.heartrate && (o.pace || o.elevation)) {
                    FilterChip(
                        selected = o.combineGraphs,
                        onClick = { onToggle(StravaStickerKind.COMBINED) },
                        label = { Text(if (o.pace) "페이스+심박 겹쳐 보기" else "고도+심박 겹쳐 보기") },
                    )
                }
            }
        }
        Text(
            "글자·그래프 색 (경로선은 Strava 주황색 그대로)",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StickerColor.entries.forEach { color ->
                FilterChip(
                    selected = state.options.color == color,
                    onClick = { onColor(color) },
                    label = { Text(color.label) },
                )
            }
        }
        ErrorLine(state.error)
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onDisconnect) { Text("로그아웃") }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onDismiss) { Text("닫기") }
            Spacer(Modifier.width(4.dp))
            Button(
                onClick = onGenerate,
                enabled = state.selectedId != null && (template != null || state.options.any),
            ) { Text("만들기") }
        }
    }
}

/** End of the activity list: loading, retry, "no more", or a manual "더 보기". */
@Composable
private fun MoreFooter(state: StravaUiState, onLoadMore: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            state.loadingMore -> {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("이전 기록 불러오는 중…", style = MaterialTheme.typography.bodySmall, color = muted)
            }
            state.moreError != null -> {
                Text(
                    state.moreError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onLoadMore) { Text("다시 시도") }
            }
            state.endReached -> Text("마지막 기록이에요", style = MaterialTheme.typography.bodySmall, color = muted)
            else -> TextButton(onClick = onLoadMore) { Text("이전 기록 더 보기") }
        }
    }
}

@Composable
private fun ActivityRow(activity: StravaActivity, selected: Boolean, suggested: Boolean, onClick: () -> Unit) {
    val highlight = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else Color.Transparent
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(highlight)
            .clickable(onClick = onClick)
            .padding(end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    activity.name.ifBlank { activity.sportType },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (suggested) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "사진 시간",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier
                            .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Text(
                StravaFormat.listLine(activity),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ErrorContent(state: StravaUiState, onDismiss: () -> Unit, onRetry: () -> Unit) {
    Column {
        Text(
            state.error ?: "문제가 생겼어요",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CopyErrorButton(state.error)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onDismiss) { Text("닫기") }
            Spacer(Modifier.width(8.dp))
            Button(onClick = onRetry) { Text("다시 시도") }
        }
    }
}

@Composable
private fun ErrorLine(error: String?) {
    if (error != null) {
        Text(
            error,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(top = 8.dp),
        )
        CopyErrorButton(error)
    }
}

/** Copies the full error (with HTTP status and Strava's details) so it can be shared. */
@Composable
private fun CopyErrorButton(error: String?) {
    if (error == null) return
    val clipboard = LocalClipboardManager.current
    TextButton(onClick = { clipboard.setText(AnnotatedString(error)) }) { Text("오류 복사") }
}

/** "abcd…wxyz (40자)" style mask: enough to compare with the Strava settings page. */
private fun maskSecret(secret: String): String = when {
    secret.isEmpty() -> "없음"
    secret.length <= 8 -> "•".repeat(secret.length) + " (${secret.length}자)"
    else -> secret.take(4) + "•".repeat(6) + secret.takeLast(4) + " (${secret.length}자)"
}

private fun openUrl(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: ActivityNotFoundException) {
        // No browser available.
    }
}
