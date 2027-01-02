package com.findyourtrain.app.core.tracking

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.findyourtrain.app.core.work.PingSyncScheduler
import com.findyourtrain.app.data.timetable.TimetablePositionEstimator
import com.findyourtrain.app.data.user.SavedLiveTrainEntity
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

interface LiveTrackSelectionStorage {
    fun readSelection(): SavedLiveTrainEntity?
    fun persistSelection(train: SavedLiveTrainEntity)
    fun clearSelection()
    fun readOriginDepartureDate(): LocalDate? = null
    fun persistOriginDepartureDate(date: LocalDate) = Unit
    fun markTrackingStopped(trainNo: Int)
    fun isTrackingStopped(trainNo: Int): Boolean
    fun clearTrackingStopped(trainNo: Int)
}

interface LiveTrackSessionController {
    fun stopActiveTrackingAndCancelWork()
}

class LiveTrackViewModel(
    private val selectionStorage: LiveTrackSelectionStorage,
    private val sessionController: LiveTrackSessionController
) : ViewModel() {
    private val _activeTrain = MutableStateFlow(
        selectionStorage.readSelection()?.takeIf { it.trainNo > 0 && !it.isCompleted }
    )
    val activeTrain: StateFlow<SavedLiveTrainEntity?> = _activeTrain.asStateFlow()

    private val _originDepartureDate = MutableStateFlow(selectionStorage.readOriginDepartureDate())
    val originDepartureDate: StateFlow<LocalDate?> = _originDepartureDate.asStateFlow()

    @Synchronized
    fun selectTrain(train: SavedLiveTrainEntity, originDepartureDate: LocalDate? = null) {
        require(train.trainNo > 0) { "A selected train must have a positive train number." }
        val sameTrain = _activeTrain.value?.trainNo == train.trainNo
        val selectedDate = originDepartureDate
            ?: (if (sameTrain) _originDepartureDate.value else null)
            ?: LocalDate.now(TimetablePositionEstimator.IST)
        val explicit = train.copy(isCompleted = false)
        selectionStorage.clearTrackingStopped(train.trainNo)
        selectionStorage.persistSelection(explicit)
        selectionStorage.persistOriginDepartureDate(selectedDate)
        _activeTrain.value = explicit
        _originDepartureDate.value = selectedDate
    }

    @Synchronized
    fun updateOriginDepartureDate(date: LocalDate) {
        if (_activeTrain.value == null) return
        selectionStorage.persistOriginDepartureDate(date)
        _originDepartureDate.value = date
    }

    @Synchronized
    fun markTrackingStopped(trainNo: Int) {
        if (trainNo > 0) selectionStorage.markTrackingStopped(trainNo)
    }

    fun isTrackingManuallyStopped(trainNo: Int): Boolean =
        trainNo > 0 && selectionStorage.isTrackingStopped(trainNo)

    @Synchronized
    fun allowTrackingStart(trainNo: Int) {
        if (trainNo > 0) selectionStorage.clearTrackingStopped(trainNo)
    }

    @Synchronized
    fun clear() {
        selectionStorage.clearSelection()
        _activeTrain.value = null
        _originDepartureDate.value = null
        sessionController.stopActiveTrackingAndCancelWork()
    }

    class Factory(context: Context) : ViewModelProvider.Factory {
        private val appContext = context.applicationContext
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (!modelClass.isAssignableFrom(LiveTrackViewModel::class.java)) {
                throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
            }
            return LiveTrackViewModel(
                ActiveTrainSelectionPreferences(appContext),
                AndroidLiveTrackSessionController(appContext)
            ) as T
        }
    }
}

/** Stores the explicit active train pointer and its origin departure date in SharedPreferences. */
class ActiveTrainSelectionPreferences(context: Context) : LiveTrackSelectionStorage {
    private val prefs = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE
    )

    @Synchronized
    override fun readSelection(): SavedLiveTrainEntity? {
        val trainNo = prefs.getInt(KEY_TRAIN_NO, 0)
        if (trainNo <= 0) return null
        val now = System.currentTimeMillis()
        return SavedLiveTrainEntity(
            trainNo = trainNo,
            addedAt = prefs.getLong(KEY_ADDED_AT, now),
            lastOpenedAt = prefs.getLong(KEY_LAST_OPENED_AT, now),
            isCompleted = prefs.getBoolean(KEY_IS_COMPLETED, false)
        )
    }

    @Synchronized
    override fun persistSelection(train: SavedLiveTrainEntity) {
        require(train.trainNo > 0) { "A selected train must have a positive train number." }
        prefs.edit()
            .putInt(KEY_TRAIN_NO, train.trainNo)
            .putLong(KEY_ADDED_AT, train.addedAt)
            .putLong(KEY_LAST_OPENED_AT, train.lastOpenedAt)
            .putBoolean(KEY_IS_COMPLETED, false)
            .commit()
    }

    @Synchronized
    override fun readOriginDepartureDate(): LocalDate? =
        prefs.getString(KEY_ORIGIN_DEPARTURE_DATE, null)
            ?.let { value -> runCatching { LocalDate.parse(value) }.getOrNull() }

    @Synchronized
    override fun persistOriginDepartureDate(date: LocalDate) {
        prefs.edit().putString(KEY_ORIGIN_DEPARTURE_DATE, date.toString()).commit()
    }

    @Synchronized
    override fun clearSelection() {
        prefs.edit().clear().commit()
    }

    @Synchronized
    override fun markTrackingStopped(trainNo: Int) {
        if (trainNo > 0) prefs.edit().putInt(KEY_MANUALLY_STOPPED_TRAIN_NO, trainNo).commit()
    }

    override fun isTrackingStopped(trainNo: Int): Boolean =
        trainNo > 0 && prefs.getInt(KEY_MANUALLY_STOPPED_TRAIN_NO, 0) == trainNo

    @Synchronized
    override fun clearTrackingStopped(trainNo: Int) {
        if (isTrackingStopped(trainNo)) {
            prefs.edit().remove(KEY_MANUALLY_STOPPED_TRAIN_NO).commit()
        }
    }

    companion object {
        private const val PREFERENCES_NAME = "active_live_train_selection"
        private const val KEY_TRAIN_NO = "train_no"
        private const val KEY_ADDED_AT = "added_at"
        private const val KEY_LAST_OPENED_AT = "last_opened_at"
        private const val KEY_IS_COMPLETED = "is_completed"
        private const val KEY_ORIGIN_DEPARTURE_DATE = "origin_departure_date"
        private const val KEY_MANUALLY_STOPPED_TRAIN_NO = "manually_stopped_train_no"
    }
}

private class AndroidLiveTrackSessionController(private val context: Context) : LiveTrackSessionController {
    override fun stopActiveTrackingAndCancelWork() {
        try {
            if (TelephonyTrackerService.state.value.isTracking) {
                // Deliver CLEAR to the already-running service; do not launch new tracking.
                context.startService(TelephonyTrackerService.clearTrackingIntent(context))
            } else {
                DestinationAlarmPreferences(context).endActiveSession()
                val notifications = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                notifications.cancel(TelephonyTrackerService.TRACKING_NOTIFICATION_ID)
                notifications.cancel(TelephonyTrackerService.ALARM_NOTIFICATION_ID)
                context.stopService(Intent(context, TelephonyTrackerService::class.java))
            }
        } finally {
            PingSyncScheduler.cancelPending(context)
        }
    }
}
