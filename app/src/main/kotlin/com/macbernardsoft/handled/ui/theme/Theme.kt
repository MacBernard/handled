package com.macbernardsoft.handled.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val HandledDarkColorScheme = darkColorScheme(
    primary = FlagshipDarkPrimary,
    onPrimary = FlagshipDarkOnPrimary,
    primaryContainer = FlagshipDarkPrimaryContainer,
    onPrimaryContainer = FlagshipDarkOnPrimaryContainer,
    secondary = FlagshipDarkPrimary,
    onSecondary = FlagshipDarkOnPrimary,
    secondaryContainer = FlagshipDarkSurfaceContainerHigh,
    onSecondaryContainer = FlagshipDarkOnSurface,
    background = FlagshipDarkBackground,
    onBackground = FlagshipDarkOnSurface,
    surface = FlagshipDarkBackground,
    onSurface = FlagshipDarkOnSurface,
    surfaceVariant = FlagshipDarkSurfaceContainerHigh,
    onSurfaceVariant = FlagshipDarkOnSurfaceVariant,
    surfaceContainerLowest = FlagshipDarkBackground,
    surfaceContainerLow = FlagshipDarkSurfaceContainer,
    surfaceContainer = FlagshipDarkSurfaceContainer,
    surfaceContainerHigh = FlagshipDarkSurfaceContainerHigh,
    surfaceContainerHighest = FlagshipDarkSurfaceContainerHigh,
    outline = FlagshipDarkOutlineVariant,
    outlineVariant = FlagshipDarkOutlineVariant,
    error = FlagshipError,
    onError = FlagshipDarkOnPrimary,
    errorContainer = FlagshipErrorContainer,
    onErrorContainer = FlagshipOnErrorContainer,
)

private val HandledLightColorScheme = lightColorScheme(
    primary = FlagshipLightPrimary,
    onPrimary = FlagshipLightOnPrimary,
    primaryContainer = FlagshipLightPrimaryContainer,
    onPrimaryContainer = FlagshipLightOnPrimaryContainer,
    secondary = FlagshipLightPrimary,
    onSecondary = FlagshipLightOnPrimary,
    secondaryContainer = FlagshipLightSurfaceContainerHigh,
    onSecondaryContainer = FlagshipLightOnSurface,
    background = FlagshipLightBackground,
    onBackground = FlagshipLightOnSurface,
    surface = FlagshipLightSurface,
    onSurface = FlagshipLightOnSurface,
    surfaceVariant = FlagshipLightSurfaceContainerHigh,
    onSurfaceVariant = FlagshipLightOnSurfaceVariant,
    surfaceContainerLowest = FlagshipLightSurface,
    surfaceContainerLow = FlagshipLightSurface,
    surfaceContainer = FlagshipLightSurface,
    surfaceContainerHigh = FlagshipLightSurfaceContainerHigh,
    surfaceContainerHighest = FlagshipLightSurfaceContainerHigh,
    outline = FlagshipLightOutlineVariant,
    outlineVariant = FlagshipLightOutlineVariant,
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
