package com.findyourtrain.app.core.tracking

/**
 * While an alarm is armed, the service's active station is the source of truth.
 * Otherwise the station selected in the Where chips (or the final stop) is used.
 */
internal fun resolveDestinationAlarmUiStationCode(
    isArmed: Boolean,
    activeAlarmStationCode: String?,
    selectedStationCode: String?,
    finalStationCode: String?
): String? {
    val preferred = if (isArmed) activeAlarmStationCode else selectedStationCode
    return preferred?.trim()?.takeIf { it.isNotEmpty() }
        ?: selectedStationCode?.trim()?.takeIf { it.isNotEmpty() }
        ?: finalStationCode?.trim()?.takeIf { it.isNotEmpty() }
}

internal fun destinationAlarmActionLabel(isArmed: Boolean): String =
    if (isArmed) "Update Destination Alarm" else "Set Destination Alarm"
