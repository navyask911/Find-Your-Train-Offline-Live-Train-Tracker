package com.findyourtrain.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily

enum class ThemeMode(val storageKey: String, val label: String) {
    SYSTEM("system", "System"),
    LIGHT("light", "Light"),
    OLED("oled", "OLED Dark");

    companion object {
        fun fromKey(key: String?): ThemeMode =
            entries.firstOrNull { it.storageKey == key } ?: SYSTEM
    }
}

// Classic railway palette.
val RailBlue = Color(0xFF1565C0)
val RailBlueSoft = Color(0xFFE3F2FD)
val SignalGreen = Color(0xFF1B7F37)
val SignalGreenBright = Color(0xFF5EE18A)
val SignalAmber = Color(0xFFB45309)
val SignalAmberBright = Color(0xFFFBBF24)
val SignalRed = Color(0xFFC62828)
val RailCanvas = Color(0xFFF2F4F7)
val RailSurface = Color(0xFFFFFFFF)
val RailInk = Color(0xFF142033)
val RailMuted = Color(0xFF526174)
val RailBorder = Color(0xFFE0E0E0)

// OLED tokens retain strong contrast without changing the light palette.
val OledBlack = Color(0xFF000000)
val OledSurface = Color(0xFF080D16)
val OledSurfaceVariant = Color(0xFF141E2B)
val OledOutline = Color(0xFF29384B)
val OledPrimary = Color(0xFF90CAF9)
val OledPrimaryContainer = Color(0xFF123A69)
val OledInk = Color(0xFFF8FAFC)
val OledMuted = Color(0xFFB3C0D1)

private val FindYourTrainLightColors = lightColorScheme(
    primary = RailBlue,
    onPrimary = Color.White,
    primaryContainer = RailBlueSoft,
    onPrimaryContainer = Color(0xFF0D376C),
    secondary = SignalGreen,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE3F2E7),
    onSecondaryContainer = Color(0xFF164F28),
    tertiary = SignalAmber,
    onTertiary = Color.White,
    background = RailCanvas,
    onBackground = RailInk,
    surface = RailSurface,
    onSurface = RailInk,
    surfaceVariant = Color(0xFFE9EDF2),
    onSurfaceVariant = RailMuted,
    outline = RailBorder,
    outlineVariant = Color(0xFFCBD3DD),
    error = SignalRed,
    onError = Color.White
)

private val FindYourTrainOledDarkColors = darkColorScheme(
    primary = OledPrimary,
    onPrimary = OledBlack,
    primaryContainer = OledPrimaryContainer,
    onPrimaryContainer = OledPrimary,
    secondary = SignalGreenBright,
    onSecondary = OledBlack,
    secondaryContainer = Color(0xFF123A22),
    onSecondaryContainer = SignalGreenBright,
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
    error = Color(0xFFFF7B76),
    onError = OledBlack
)

/**
 * Android's locally available generic serif face is the licensed system fallback for
 * Times New Roman-style typography. Tabular numerals are enabled throughout the type scale.
 * No proprietary Microsoft font file is bundled or redistributed.
 */
internal fun railwayTypography(base: Typography = Typography()) = Typography(
    displayLarge = base.displayLarge.copy(fontFamily = FontFamily.Serif, fontFeatureSettings = "tnum"),
    displayMedium = base.displayMedium.copy(fontFamily = FontFamily.Serif, fontFeatureSettings = "tnum"),
    displaySmall = base.displaySmall.copy(fontFamily = FontFamily.Serif, fontFeatureSettings = "tnum"),
    headlineLarge = base.headlineLarge.copy(fontFamily = FontFamily.Serif, fontFeatureSettings = "tnum"),
    headlineMedium = base.headlineMedium.copy(fontFamily = FontFamily.Serif, fontFeatureSettings = "tnum"),
    headlineSmall = base.headlineSmall.copy(fontFamily = FontFamily.Serif, fontFeatureSettings = "tnum"),
    titleLarge = base.titleLarge.copy(fontFamily = FontFamily.Serif, fontFeatureSettings = "tnum"),
    titleMedium = base.titleMedium.copy(fontFamily = FontFamily.Serif, fontFeatureSettings = "tnum"),
    titleSmall = base.titleSmall.copy(fontFamily = FontFamily.Serif, fontFeatureSettings = "tnum"),
    bodyLarge = base.bodyLarge.copy(fontFamily = FontFamily.Serif, fontFeatureSettings = "tnum"),
    bodyMedium = base.bodyMedium.copy(fontFamily = FontFamily.Serif, fontFeatureSettings = "tnum"),
    bodySmall = base.bodySmall.copy(fontFamily = FontFamily.Serif, fontFeatureSettings = "tnum"),
    labelLarge = base.labelLarge.copy(fontFamily = FontFamily.Serif, fontFeatureSettings = "tnum"),
    labelMedium = base.labelMedium.copy(fontFamily = FontFamily.Serif, fontFeatureSettings = "tnum"),
    labelSmall = base.labelSmall.copy(fontFamily = FontFamily.Serif, fontFeatureSettings = "tnum")
)

private val FindYourTrainTypography = railwayTypography()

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
        typography = FindYourTrainTypography,
        content = content
    )
}
