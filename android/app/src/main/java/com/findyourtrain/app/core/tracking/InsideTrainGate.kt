package com.findyourtrain.app.core.tracking

/**
 * Pure Kotlin opt-in gate for GPS-assisted train tracking.
 * The default is deliberately OFF so Cell-ID-only tracking remains available.
 */
data class InsideTrainGpsCoordinates(
    val latitude: Double?,
    val longitude: Double?
)

object InsideTrainGate {
    const val DEFAULT_ENABLED = false

    fun isGpsAllowed(insideTrainEnabled: Boolean = DEFAULT_ENABLED): Boolean =
        insideTrainEnabled

    /**
     * Returns a fix only while the rider has enabled "Inside Train?".
     * Existing rail-corridor and final speed policies remain downstream.
     */
    fun coordinatesOrNull(
        latitude: Double?,
        longitude: Double?,
        insideTrainEnabled: Boolean = DEFAULT_ENABLED
    ): InsideTrainGpsCoordinates? {
        if (!isGpsAllowed(insideTrainEnabled) || (latitude == null && longitude == null)) {
            return null
        }
        return InsideTrainGpsCoordinates(latitude, longitude)
    }
}
