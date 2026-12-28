package com.kalilauncher.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val KaliDarkColorScheme = darkColorScheme(
    primary = Color(0xFF367BF0),
    onPrimary = Color.White,
    secondary = Color(0xFF00D4AA),
    onSecondary = Color(0xFF00201A),
    background = Color(0xFF0D1117),
    onBackground = Color(0xFFE6EDF3),
    surface = Color(0xFF161B22),
    onSurface = Color(0xFFE6EDF3),
    surfaceVariant = Color(0xFF21262D),
    onSurfaceVariant = Color(0xFF8B949E),
    error = Color(0xFFF85149)
)

@Composable
fun KaliLauncherTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = KaliDarkColorScheme,
        content = content
    )
}
