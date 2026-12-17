package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.example.data.preferences.AppearanceMode
import com.example.data.preferences.ThemePreset

fun buildColorSchemeFromSeed(seedColor: Color, darkTheme: Boolean): ColorScheme {
    return if (darkTheme) {
        val primary = lerp(seedColor, Color.White, 0.36f)
        val primaryContainer = lerp(seedColor, Color.Black, 0.52f)
        val secondary = lerp(seedColor, Color(0xFF38BDF8), 0.45f)
        darkColorScheme(
            primary = primary,
            onPrimary = Color(0xFF0A1420),
            primaryContainer = primaryContainer,
            onPrimaryContainer = Color(0xFFEAF2FF),
            secondary = secondary,
            onSecondary = Color(0xFF0A1420),
            secondaryContainer = lerp(secondary, Color.Black, 0.65f),
            onSecondaryContainer = Color(0xFFE2F4FF),
            background = Color(0xFF0D1219),
            onBackground = Color(0xFFE7ECF3),
            surface = Color(0xFF121923),
            onSurface = Color(0xFFE7ECF3),
            surfaceVariant = Color(0xFF1C2533),
            onSurfaceVariant = Color(0xFFB8C4D4),
            outline = Color(0xFF364458),
            error = Color(0xFFF28B82),
            onError = Color(0xFF3B0907)
        )
    } else {
        val primaryContainer = lerp(seedColor, Color.White, 0.85f)
        val secondary = lerp(seedColor, Color(0xFF0288D1), 0.35f)
        lightColorScheme(
            primary = seedColor,
            onPrimary = Color.White,
            primaryContainer = primaryContainer,
            onPrimaryContainer = lerp(seedColor, Color.Black, 0.55f),
            secondary = secondary,
            onSecondary = Color.White,
            secondaryContainer = lerp(secondary, Color.White, 0.86f),
            onSecondaryContainer = lerp(secondary, Color.Black, 0.65f),
            background = Color(0xFFF2F5FA),
            onBackground = Color(0xFF0F172A),
            surface = Color(0xFFFFFFFF),
            onSurface = Color(0xFF0F172A),
            surfaceVariant = Color(0xFFE9EFF8),
            onSurfaceVariant = Color(0xFF475569),
            outline = Color(0xFFD7E0EC),
            error = Color(0xFFC62828),
            onError = Color.White
        )
    }
}

@Composable
fun InvestigationProTheme(
    themePreset: ThemePreset = ThemePreset.OCEAN_BLUE,
    customColorHex: Long = ThemePreset.OCEAN_BLUE.primaryHex,
    appearanceMode: AppearanceMode = AppearanceMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val isDark = when (appearanceMode) {
        AppearanceMode.SYSTEM -> isSystemInDarkTheme()
        AppearanceMode.LIGHT -> false
        AppearanceMode.DARK -> true
    }
    val seedHex = if (themePreset == ThemePreset.CUSTOM) customColorHex else themePreset.primaryHex
    val colorScheme = buildColorSchemeFromSeed(Color(seedHex), isDark)

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
