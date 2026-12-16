package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val AtNetLightColorScheme = lightColorScheme(
    primary = EmeraldPrimary,
    onPrimary = Color.White,
    primaryContainer = EmeraldSoftContainer,
    onPrimaryContainer = EmeraldDeep,
    secondary = EmeraldBright,
    onSecondary = Color.White,
    secondaryContainer = SurfaceSubtle,
    onSecondaryContainer = InkPrimary,
    background = SurfacePage,
    onBackground = InkPrimary,
    surface = SurfaceCard,
    onSurface = InkPrimary,
    surfaceVariant = SurfaceSubtle,
    onSurfaceVariant = InkSecondary,
    outline = EmeraldOutline,
    error = StatusDisconnectedRed,
)

private val AtNetDarkColorScheme = darkColorScheme(
    primary = EmeraldBright,
    onPrimary = Color(0xFF002407),
    primaryContainer = DarkSoftContainer,
    onPrimaryContainer = Color(0xFFA7F3B5),
    secondary = EmeraldPrimary,
    onSecondary = Color.White,
    secondaryContainer = DarkCard,
    onSecondaryContainer = DarkInkPrimary,
    background = DarkPage,
    onBackground = DarkInkPrimary,
    surface = DarkCard,
    onSurface = DarkInkPrimary,
    surfaceVariant = Color(0xFF1D2D23),
    onSurfaceVariant = DarkInkSecondary,
    surfaceContainerLowest = Color(0xFF090F0B),
    surfaceContainerLow = Color(0xFF111914),
    surfaceContainer = Color(0xFF161D18),
    surfaceContainerHigh = Color(0xFF1B241E),
    surfaceContainerHighest = Color(0xFF222E26),
    outline = Color(0xFF334B3C),
    error = Color(0xFFFF6B6B),
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) AtNetDarkColorScheme else AtNetLightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content,
    )
}
