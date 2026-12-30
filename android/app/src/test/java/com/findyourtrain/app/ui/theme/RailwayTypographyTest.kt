package com.findyourtrain.app.ui.theme

import androidx.compose.ui.text.font.FontFamily
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RailwayTypographyTest {
    @Test
    fun everyMaterialTypographySlotUsesSerifWithTabularNumbers() {
        val typography = railwayTypography()
        val styles = listOf(
            typography.displayLarge,
            typography.displayMedium,
            typography.displaySmall,
            typography.headlineLarge,
            typography.headlineMedium,
            typography.headlineSmall,
            typography.titleLarge,
            typography.titleMedium,
            typography.titleSmall,
            typography.bodyLarge,
            typography.bodyMedium,
            typography.bodySmall,
            typography.labelLarge,
            typography.labelMedium,
            typography.labelSmall
        )

        assertEquals(15, styles.size)
        styles.forEachIndexed { index, style ->
            assertTrue("Typography slot $index must use the device serif family", style.fontFamily == FontFamily.Serif)
            assertEquals("tnum", style.fontFeatureSettings)
        }
    }
}
