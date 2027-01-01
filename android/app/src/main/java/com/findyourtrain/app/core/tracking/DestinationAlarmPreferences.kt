package com.findyourtrain.app.core.tracking

import android.content.Context
import android.content.SharedPreferences
import java.util.UUID

/**
 * Private, on-device storage for the active tracking session and destination
 * alarm. This deliberately does not use the Room user-data database.
 */
class DestinationAlarmPreferences(context: Context) : AlarmStateStorage, DestinationAlarmFireStorage {
    private val preferences: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE
    )

    override fun readArmed(sessionKey: AlarmSessionKey): Boolean =
        preferences.getBoolean(sessionKey.preferenceKey, false)

    override fun persistArmed(sessionKey: AlarmSessionKey) {
        preferences.edit().putBoolean(sessionKey.preferenceKey, true).commit()
    }

    override fun clearArmed(sessionKey: AlarmSessionKey) {
        preferences.edit().remove(sessionKey.preferenceKey).commit()
    }

    /**
     * Returns the current train's session when resuming it, otherwise creates
     * a fresh, persisted session identifier. Only one foreground tracking
     * session is active at a time.
     */
    @Synchronized
    fun beginOrResumeSession(trainNo: Int): AlarmSessionKey {
        require(trainNo > 0) { "trainNo must be positive" }
        val active = readActiveSession()
        if (active?.trainNo == trainNo) return active
        if (active != null) endSession(active)

        val sessionKey = AlarmSessionKey(trainNo, UUID.randomUUID().toString())
        preferences.edit()
            .putInt(KEY_ACTIVE_TRAIN_NO, sessionKey.trainNo)
            .putString(KEY_ACTIVE_SESSION_ID, sessionKey.sessionId)
            .commit()
        return sessionKey
    }

    fun activeSessionForTrain(trainNo: Int): AlarmSessionKey? =
        readActiveSession()?.takeIf { it.trainNo == trainNo }

    @Synchronized
    fun saveAlarmConfig(sessionKey: AlarmSessionKey, config: DestinationAlarmConfig) {
        require(config.trainNo == sessionKey.trainNo)
        val prefix = configPrefix(sessionKey)
        preferences.edit()
            .putString("${prefix}_station_code", config.stationCode)
            .putString("${prefix}_station_name", config.stationName)
            .putString("${prefix}_target_km", config.targetDistanceKm.toString())
            .putString("${prefix}_mode", config.mode.name)
            .putInt("${prefix}_threshold", config.threshold)
            .commit()
    }

    fun readAlarmConfig(sessionKey: AlarmSessionKey): DestinationAlarmConfig? {
        val prefix = configPrefix(sessionKey)
        val stationCode = preferences.getString("${prefix}_station_code", null)
            ?.takeIf { it.isNotBlank() } ?: return null
        val stationName = preferences.getString("${prefix}_station_name", null)
            ?.takeIf { it.isNotBlank() } ?: stationCode
        val targetDistanceKm = preferences.getString("${prefix}_target_km", null)
            ?.toDoubleOrNull()
            ?.takeIf { it.isFinite() && it >= 0.0 } ?: return null
        val mode = preferences.getString("${prefix}_mode", null)
            ?.let { runCatching { AlarmMode.valueOf(it) }.getOrNull() } ?: return null
        val threshold = preferences.getInt("${prefix}_threshold", -1)
            .takeIf { it > 0 } ?: return null

        return DestinationAlarmConfig(
            trainNo = sessionKey.trainNo,
            stationCode = stationCode,
            stationName = stationName,
            targetDistanceKm = targetDistanceKm,
            mode = mode,
            threshold = threshold
        )
    }

    @Synchronized
    fun clearAlarmConfig(sessionKey: AlarmSessionKey) {
        val prefix = configPrefix(sessionKey)
        preferences.edit()
            .remove("${prefix}_station_code")
            .remove("${prefix}_station_name")
            .remove("${prefix}_target_km")
            .remove("${prefix}_mode")
            .remove("${prefix}_threshold")
            .commit()
    }

    /** Ends the specified session and removes all alarm-related local state. */
    @Synchronized
    fun endSession(sessionKey: AlarmSessionKey) {
        val prefix = configPrefix(sessionKey)
        val editor = preferences.edit()
            .remove(sessionKey.preferenceKey)
            .remove("${prefix}_station_code")
            .remove("${prefix}_station_name")
            .remove("${prefix}_target_km")
            .remove("${prefix}_mode")
            .remove("${prefix}_threshold")

        val active = readActiveSession()
        if (active == sessionKey) {
            editor.remove(KEY_ACTIVE_TRAIN_NO)
                .remove(KEY_ACTIVE_SESSION_ID)
        }
        editor.commit()
    }

    /** Clears any leftover active session when the service cannot restore a train. */
    @Synchronized
    fun endActiveSession() {
        readActiveSession()?.let(::endSession)
    }

    override fun isAlarmFired(key: DestinationAlarmFireKey): Boolean =
        preferences.getBoolean(key.preferenceKey, false)

    override fun markAlarmFired(key: DestinationAlarmFireKey) {
        preferences.edit().putBoolean(key.preferenceKey, true).commit()
    }

    override fun clearAlarmFired(key: DestinationAlarmFireKey) {
        preferences.edit().remove(key.preferenceKey).commit()
    }

    private fun readActiveSession(): AlarmSessionKey? {
        val trainNo = preferences.getInt(KEY_ACTIVE_TRAIN_NO, 0)
        val sessionId = preferences.getString(KEY_ACTIVE_SESSION_ID, null)
            ?.takeIf { it.isNotBlank() } ?: return null
        return runCatching { AlarmSessionKey(trainNo, sessionId) }.getOrNull()
    }

    private fun configPrefix(sessionKey: AlarmSessionKey): String =
        "${sessionKey.preferenceKey}_config"

    companion object {
        private const val PREFERENCES_NAME = "destination_alarm_sessions"
        private const val KEY_ACTIVE_TRAIN_NO = "active_train_no"
        private const val KEY_ACTIVE_SESSION_ID = "active_session_id"
    }
}
