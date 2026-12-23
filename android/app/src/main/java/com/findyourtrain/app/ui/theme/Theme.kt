package com.findyourtrain.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

enum class ThemeMode(val storageKey: String, val label: String) {
    SYSTEM("system", "System"),
    LIGHT("light", "Light"),
    OLED("oled", "OLED Dark");

    companion object {
        fun fromKey(key: String?): ThemeMode =
            entries.firstOrNull { it.storageKey == key } ?: SYSTEM
    }
}

val RailBlue = Color(0xFF0B4F9C)
val RailBlueSoft = Color(0xFFEBF2FA)
val SignalGreen = Color(0xFF15803D)
val SignalGreenBright = Color(0xFF4ADE80)
val SignalAmber = Color(0xFFB45309)
val SignalAmberBright = Color(0xFFFBBF24)
val SignalRed = Color(0xFFB91C1C)
val RailCanvas = Color(0xFFF6F7F8)
val RailSurface = Color(0xFFFFFFFF)
val RailInk = Color(0xFF0F172A)
val RailMuted = Color(0xFF475569)
val RailBorder = Color(0xFFE2E6EA)

// Pure OLED Dark tokens matching web html.theme-oled CSS rules
val OledBlack = Color(0xFF000000)
val OledSurface = Color(0xFF0A0D12)
val OledSurfaceVariant = Color(0xFF141921)
val OledOutline = Color(0xFF1F2733)
val OledPrimary = Color(0xFF60A5FA)
val OledPrimaryContainer = Color(0xFF172554)
val OledInk = Color(0xFFF8FAFC)
val OledMuted = Color(0xFF94A3B8)

private val FindYourTrainLightColors = lightColorScheme(
    primary = RailBlue,
    onPrimary = Color.White,
    primaryContainer = RailBlueSoft,
    onPrimaryContainer = RailBlue,
    background = RailCanvas,
    onBackground = RailInk,
    surface = RailSurface,
    onSurface = RailInk,
    surfaceVariant = Color(0xFFEEF1F4),
    onSurfaceVariant = RailMuted,
    outline = RailBorder,
    error = SignalRed
)

private val FindYourTrainOledDarkColors = darkColorScheme(
    primary = OledPrimary,
    onPrimary = OledBlack,
    primaryContainer = OledPrimaryContainer,
    onPrimaryContainer = OledPrimary,
    secondary = SignalGreenBright,
    onSecondary = OledBlack,
    tertiary = SignalAmberBright,
    onTertiary = OledBlack,
    background = OledBlack,
    onBackground = OledInk,
    surface = OledSurface,
    onSurface = OledInk,
    surfaceVariant = OledSurfaceVariant,
    onSurfaceVariant = OledMuted,
    outline = OledOutline,
    outlineVariant = OledOutline,
    error = Color(0xFFF87171),
    onError = OledBlack
)

@Composable
fun FindYourTrainTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.OLED -> true
    }
    MaterialTheme(
        colorScheme = if (useDark) FindYourTrainOledDarkColors else FindYourTrainLightColors,
        content = content
    )
}

