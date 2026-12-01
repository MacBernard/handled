package com.macbernardsoft.handled.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val HandledDarkColorScheme = darkColorScheme(
    primary = EchoLime,
    onPrimary = EchoInk,
    primaryContainer = Color(0xFF1F2E12),
    onPrimaryContainer = EchoLimeBright,
    secondary = EchoCyan,
    onSecondary = EchoInk,
    secondaryContainer = Color(0xFF15242B),
    onSecondaryContainer = Color(0xFFC5EBFF),
    tertiary = EchoViolet,
    onTertiary = EchoInk,
    background = EchoInk,
    onBackground = EchoPaper,
    surface = EchoInkSurface,
    onSurface = EchoPaper,
    surfaceVariant = EchoInkElevated,
    onSurfaceVariant = EchoMuted,
    surfaceContainerLowest = EchoInk,
    surfaceContainerLow = EchoInkSurface,
    surfaceContainer = EchoInkElevated,
    surfaceContainerHigh = EchoInkHigh,
    outline = Color(0x33EFEADF),
    outlineVariant = EchoLine,
    error = EchoCoral,
    onError = EchoInk,
    errorContainer = EchoCoralContainer,
    onErrorContainer = EchoCoralOnContainer,
)

private val HandledLightColorScheme = lightColorScheme(
    primary = HandledLightPrimary,
    onPrimary = Color.White,
    primaryContainer = HandledLightPrimaryContainer,
    onPrimaryContainer = HandledLightOnPrimaryContainer,
    background = HandledLightBg,
    onBackground = Color(0xFF141916),
    surface = HandledLightSurface,
    onSurface = Color(0xFF141916),
    surfaceVariant = Color(0xFFEAE5D8),
    onSurfaceVariant = Color(0xFF555B50),
)

@Composable
fun HandledTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) HandledDarkColorScheme else HandledLightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content,
    )
}
