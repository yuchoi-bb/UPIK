package com.yuchoi.upik.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.yuchoi.upik.editor.UpdatePhase
import com.yuchoi.upik.editor.UpdatePrompt
import java.io.File
import kotlin.math.roundToInt

/**
 * Asks the user to install a newer build.
 * - Not editing: the update cannot be skipped (only a failed download can be closed).
 * - Editing a photo: "건너뛰기" postpones it until the photo is closed.
 * - Preview builds (temporary signing key) cannot update in place, so the APK is
 *   downloaded through the browser for a one-time reinstall.
 */
@Composable
fun UpdateDialog(
    prompt: UpdatePrompt,
    editing: Boolean,
    stableSigned: Boolean,
    onDownload: () -> Unit,
    onSkip: () -> Unit,
    onCloseFailure: () -> Unit,
) {
    val context = LocalContext.current
    val update = prompt.update
    val canSkip = editing || !stableSigned
    val failed = prompt.phase == UpdatePhase.FAILED
    val busy = prompt.phase == UpdatePhase.DOWNLOADING
    val dismissible = failed || (canSkip && !busy)

    // Downloaded and not editing: open the system installer straight away (once per file).
    val apkPath = prompt.apkPath
    if (prompt.phase == UpdatePhase.READY && apkPath != null && !editing && stableSigned) {
        LaunchedEffect(apkPath) {
            if (context.packageManager.canRequestPackageInstalls()) installApk(context, apkPath)
        }
    }

    AlertDialog(
        onDismissRequest = {
            when {
                failed -> onCloseFailure()
                canSkip && !busy -> onSkip()
                else -> Unit
            }
        },
        properties = DialogProperties(dismissOnBackPress = dismissible, dismissOnClickOutside = false),
        title = { Text("새 버전 ${update.versionName}") },
        text = {
            Column {
                if (update.notes.isNotBlank()) {
                    Text(update.notes, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(12.dp))
                }
                when (prompt.phase) {
                    UpdatePhase.AVAILABLE -> when {
                        !stableSigned -> Text(
                            "지금 앱은 임시 서명 버전이라 바로 업데이트할 수 없어요.\n" +
                                "① APK 받기 → ② 지금 앱 삭제 → ③ 받은 APK 설치 (처음 한 번만)",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        editing -> Text(
                            "편집 중인 사진이 있어요. 지금 업데이트하면 저장하지 않은 편집 내용이 사라져요.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        else -> Text("새 버전을 받는 중이에요.", style = MaterialTheme.typography.bodySmall)
                    }
                    UpdatePhase.DOWNLOADING -> {
                        Text("다운로드 중… ${(prompt.progress * 100).roundToInt()}%")
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { prompt.progress },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    UpdatePhase.READY -> Text(
                        if (editing) {
                            "새 버전을 받아 두었어요. 지금 설치하면 저장하지 않은 편집 내용이 사라져요."
                        } else {
                            "다운로드 완료. 설치 화면에서 '설치'를 누르세요.\n" +
                                "처음 한 번은 'UPIK의 앱 설치 허용'을 켜야 해요."
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    UpdatePhase.FAILED -> Text(
                        prompt.error ?: "업데이트에 실패했어요",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            when (prompt.phase) {
                UpdatePhase.AVAILABLE ->
                    if (stableSigned) {
                        TextButton(onClick = onDownload) { Text("업데이트") }
                    } else {
                        TextButton(onClick = { openUrl(context, update.apkUrl) }) { Text("APK 받기") }
                    }
                UpdatePhase.DOWNLOADING -> Unit
                UpdatePhase.READY -> TextButton(onClick = { prompt.apkPath?.let { installApk(context, it) } }) {
                    Text("설치")
                }
                UpdatePhase.FAILED -> TextButton(onClick = onDownload) { Text("다시 시도") }
            }
        },
        dismissButton = {
            when {
                failed -> TextButton(onClick = onCloseFailure) { Text("닫기") }
                busy -> Unit
                canSkip -> TextButton(onClick = onSkip) { Text(if (editing) "건너뛰기" else "나중에") }
                else -> Unit
            }
        },
    )
}

private fun openUrl(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: ActivityNotFoundException) {
        // No browser available; nothing else to do.
    }
}

/** Hands the downloaded APK to the system installer (asking for install permission first). */
private fun installApk(context: Context, path: String) {
    try {
        if (!context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")),
            )
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(path))
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        // Installer unavailable (should not happen on phones).
    }
}
