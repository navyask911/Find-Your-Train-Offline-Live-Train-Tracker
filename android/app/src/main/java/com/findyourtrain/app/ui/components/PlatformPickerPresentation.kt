package com.findyourtrain.app.ui.components

internal fun normalizedPlatformValue(platform: String?): String? =
    platform?.trim()?.takeIf {
        it.isNotEmpty() && it != "—" && it != "–" && it != "-" &&
            !it.equals("n/a", ignoreCase = true) &&
            it.matches(Regex("[A-Za-z0-9]{1,5}\\+?"))
    }

internal fun resolvePlatformValue(platformNo: String?, timetableHint: String?): String? =
    normalizedPlatformValue(platformNo) ?: normalizedPlatformValue(timetableHint)

internal data class PlatformPickerPresentation(
    val title: String,
    val detail: String,
    val currentPlatform: String?
)

internal fun platformPickerPresentation(
    stationName: String,
    stationCode: String,
    platform: String?
): PlatformPickerPresentation {
    val current = normalizedPlatformValue(platform)
    return if (current == null) {
        PlatformPickerPresentation(
            title = "Platform not available yet",
            detail = "$stationName ($stationCode) · Enter the platform if known.",
            currentPlatform = null
        )
    } else {
        PlatformPickerPresentation(
            title = "Is Platform $current correct?",
            detail = "$stationName ($stationCode) · Currently showing PF $current",
            currentPlatform = current
        )
    }
}

internal fun platformChipLabel(platform: String?): String =
    normalizedPlatformValue(platform)?.let { "Platform $it ✎" } ?: "Platform not available ✎"
