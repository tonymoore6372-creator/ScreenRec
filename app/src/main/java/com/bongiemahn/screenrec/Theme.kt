package com.bongiemahn.screenrec

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val RecRed = Color(0xFFE53935)

private val Scheme = darkColorScheme(
    primary = RecRed,
    onPrimary = Color.White,
    secondary = Color(0xFFFF8A80),
    background = Color(0xFF121218),
    onBackground = Color(0xFFECECF1),
    surface = Color(0xFF1C1C26),
    onSurface = Color(0xFFECECF1),
    surfaceVariant = Color(0xFF262633),
    onSurfaceVariant = Color(0xFFB0B0BC)
)

@Composable
fun ScreenRecTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, content = content)
}
