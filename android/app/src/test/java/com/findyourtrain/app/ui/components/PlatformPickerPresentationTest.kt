package com.findyourtrain.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlatformPickerPresentationTest {
    @Test
    fun missingPlatformUsesExplicitUnavailableCopyWithoutDash() {
        val presentation = platformPickerPresentation("Hubballi Jn", "UBL", " — ")
        assertEquals("Platform not available yet", presentation.title)
        assertEquals("Hubballi Jn (UBL) · Enter the platform if known.", presentation.detail)
        assertNull(presentation.currentPlatform)
        assertEquals("Platform not available ✎", platformChipLabel(null))
    }

    @Test
    fun emDashDoesNotBecomeAnEmptyPfLabel() {
        // The empty PF/EST trust badge is suppressed; the editable chip stays available.
        assertEquals("Platform not available ✎", platformChipLabel(" — "))
    }

    @Test
    fun blankOrInvalidJoinedPlatformFallsBackToTimetablePlatformHint() {
        assertEquals("5", resolvePlatformValue("  ", "5"))
        assertEquals("7A", resolvePlatformValue("7A", "5"))
        assertEquals("Platform 5 ✎", platformChipLabel(resolvePlatformValue("—", "5")))
        assertNull(resolvePlatformValue("—", "-"))
    }

    @Test
    fun knownPlatformKeepsConfirmationPrompt() {
        val presentation = platformPickerPresentation("Hubballi Jn", "UBL", "2")
        assertEquals("Is Platform 2 correct?", presentation.title)
        assertEquals("Hubballi Jn (UBL) · Currently showing PF 2", presentation.detail)
        assertEquals("2", presentation.currentPlatform)
        assertEquals("Platform 2 ✎", platformChipLabel("2"))
        assertEquals("8+", normalizedPlatformValue("8+"))
        assertEquals("Platform 8+ ✎", platformChipLabel("8+"))
    }
}
