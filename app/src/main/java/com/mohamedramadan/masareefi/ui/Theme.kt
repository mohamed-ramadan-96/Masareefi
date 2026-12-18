package com.mohamedramadan.masareefi.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Green = Color(0xFF0E7C5B)
private val GreenDark = Color(0xFF0A5C44)
private val Gold = Color(0xFFF2C14E)

private val LightColors = lightColorScheme(
    primary = Green,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD9F0E6),
    onPrimaryContainer = GreenDark,
    secondary = Color(0xFF8A6D1F),
    secondaryContainer = Color(0xFFF7E8BE),
    background = Color(0xFFF7F8F7),
    surface = Color.White
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF4CC9A3),
    onPrimary = Color(0xFF00382A),
    primaryContainer = Color(0xFF0A5C44),
    onPrimaryContainer = Color(0xFFD9F0E6),
    secondary = Gold,
    secondaryContainer = Color(0xFF5A4A14),
    background = Color(0xFF101413),
    surface = Color(0xFF1A1F1D)
)

@Composable
fun MasareefiTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        content = content
    )
}
