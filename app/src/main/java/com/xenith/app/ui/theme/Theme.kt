package com.xenith.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = VioletPrimary,
    onPrimary = Obsidian,
    primaryContainer = VioletContainer,
    onPrimaryContainer = DarkOnBackground,
    secondary = IndigoAccent,
    onSecondary = Obsidian,
    secondaryContainer = Color(0xFF1F2B3F),
    onSecondaryContainer = DarkOnBackground,
    tertiary = EmeraldSuccess,
    onTertiary = Obsidian,
    error = RoseAlert,
    onError = Obsidian,
    background = Obsidian,
    onBackground = DarkOnBackground,
    surface = ObsidianSurface,
    onSurface = DarkOnBackground,
    surfaceVariant = ObsidianSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    outline = ObsidianOutline,
)

private val LightColorScheme = lightColorScheme(
    primary = VioletPrimaryDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE7E1FF),
    onPrimaryContainer = Color(0xFF1A124D),
    secondary = Color(0xFF2B5B8F),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDDEAFF),
    onSecondaryContainer = Color(0xFF102A46),
    tertiary = Color(0xFF1E6F45),
    onTertiary = Color.White,
    error = Color(0xFFB3261E),
    onError = Color.White,
    background = LightBackground,
    onBackground = LightOnBackground,
    surface = LightSurface,
    onSurface = LightOnBackground,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    outline = LightOutline,
)

@Composable
fun XenithTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = XenithTypography,
        content = content,
    )
}
