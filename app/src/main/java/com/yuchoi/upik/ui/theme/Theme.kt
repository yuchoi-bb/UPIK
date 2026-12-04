package com.yuchoi.upik.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Dark theme: photos read best against a near-black UI. */
private val UpikColors = darkColorScheme(
    primary = Color(0xFFB69CFF),
    onPrimary = Color(0xFF1C1238),
    secondary = Color(0xFFFF9EC4),
    onSecondary = Color(0xFF3A0F24),
    background = Color(0xFF0E0E10),
    onBackground = Color(0xFFECEAF2),
    surface = Color(0xFF16161A),
    onSurface = Color(0xFFECEAF2),
    surfaceVariant = Color(0xFF26252D),
    onSurfaceVariant = Color(0xFFC9C5D3),
    outline = Color(0xFF55525E),
)

@Composable
fun UpikTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = UpikColors, content = content)
}
