package com.findyourtrain.app.core.tracking

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Identifies one destination-alarm lifetime. The train number alone is not
 * sufficient because the same train can be tracked in more than one session.
 */
data class AlarmSessionKey(
    val trainNo: Int,
    val sessionId: String
) {
    init {
        require(trainNo > 0) { "trainNo must be positive" }
        require(sessionId.isNotBlank()) { "sessionId must not be blank" }
    }

    internal val preferenceKey: String
        get() = "destination_alarm_armed_${trainNo}_${sessionId}"
}

/** Minimal persistence contract so the state holder can be tested without Android. */
interface AlarmStateStorage {
    fun readArmed(sessionKey: AlarmSessionKey): Boolean
    fun persistArmed(sessionKey: AlarmSessionKey)
    fun clearArmed(sessionKey: AlarmSessionKey)
}

/**
 * Single-session alarm state. Persistence is completed before the StateFlow
 * changes so observers never see an armed state that was not written locally.
 */
class DestinationAlarmStateHolder(
    val sessionKey: AlarmSessionKey,
    private val storage: AlarmStateStorage
) {
    private val _isArmed = MutableStateFlow(storage.readArmed(sessionKey))
    val isArmed: StateFlow<Boolean> = _isArmed.asStateFlow()

    @Synchronized
    fun setArmed(armed: Boolean) {
        if (armed) {
            storage.persistArmed(sessionKey)
        } else {
            storage.clearArmed(sessionKey)
        }
        _isArmed.value = armed
    }

    fun arm() = setArmed(true)

    fun disarm() = setArmed(false)

    /** Cancels this session's alarm and removes its persisted armed flag. */
    fun cancel() = disarm()
}
