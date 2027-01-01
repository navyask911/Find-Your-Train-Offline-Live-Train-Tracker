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

/** Stable identity for a destination alarm that has already fired. */
data class DestinationAlarmFireKey(
    val trainNo: Int,
    val stationCode: String
) {
    init {
        require(trainNo > 0) { "trainNo must be positive" }
        require(stationCode.isNotBlank()) { "stationCode must not be blank" }
    }

    internal val preferenceKey: String
        get() = "destination_alarm_fired_${trainNo}_${stationCode.trim().uppercase()}"
}

interface DestinationAlarmFireStorage {
    fun isAlarmFired(key: DestinationAlarmFireKey): Boolean
    fun markAlarmFired(key: DestinationAlarmFireKey)
    fun clearAlarmFired(key: DestinationAlarmFireKey)
}

/** Persists the fired marker independently of the short-lived service process. */
class DestinationAlarmFireState(
    private val storage: DestinationAlarmFireStorage
) {
    fun wasFired(config: DestinationAlarmConfig): Boolean =
        storage.isAlarmFired(config.toFireKey())

    fun markFired(config: DestinationAlarmConfig) =
        storage.markAlarmFired(config.toFireKey())

    /** Explicitly arming an alarm again starts a fresh alarm lifetime. */
    fun resetForNewArm(config: DestinationAlarmConfig) =
        storage.clearAlarmFired(config.toFireKey())

    private fun DestinationAlarmConfig.toFireKey() =
        DestinationAlarmFireKey(trainNo = trainNo, stationCode = stationCode)
}

/**
 * Small state adapter used by the service and JVM tests. Stopping invokes the
 * resource cleanup exactly once, which makes STOP_ALARM idempotent.
 */
class DestinationAlarmRingingState(
    private val stopResources: () -> Unit
) {
    @Volatile
    var isRinging: Boolean = false
        private set

    @Synchronized
    fun start(): Boolean {
        if (isRinging) return false
        isRinging = true
        return true
    }

    @Synchronized
    fun stop(): Boolean {
        if (!isRinging) return false
        isRinging = false
        stopResources()
        return true
    }
}

/** Both alarm controls use this selector so a chosen intermediate stop wins. */
internal fun <T> selectDestinationAlarmStation(selected: T?, finalStop: T?): T? =
    selected ?: finalStop

/** Routes the explicit notification action to the same cleanup path as service teardown. */
class DestinationAlarmStopActionHandler(
    private val stopRinging: () -> Unit
) {
    fun handle(action: String?, stopAction: String): Boolean {
        if (action != stopAction) return false
        stopRinging()
        return true
    }
}

