package com.findyourtrain.app.core.tracking

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.util.Log
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.telephony.CellIdentityGsm
import android.telephony.CellIdentityLte
import android.telephony.CellIdentityNr
import android.telephony.CellIdentityWcdma
import android.telephony.CellInfo
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoWcdma
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.findyourtrain.app.R
import com.findyourtrain.app.core.sync.PingAdmissionPolicy
import com.findyourtrain.app.core.sync.PingSyncMode
import com.findyourtrain.app.core.sync.SupabaseSyncClient
import com.findyourtrain.app.core.sync.TrainPingRepository
import com.findyourtrain.app.core.sync.policy
import com.findyourtrain.app.core.work.PingSyncScheduler
import com.findyourtrain.app.core.util.UserSettingsStore
import com.findyourtrain.app.data.towers.TowersDatabase
import com.findyourtrain.app.data.towers.cache.VerifiedTowerCacheDatabase
import com.findyourtrain.app.data.timetable.HybridLocationMatcher
import com.findyourtrain.app.data.timetable.StationRoutePoint
import com.findyourtrain.app.data.timetable.StationEntity
import com.findyourtrain.app.data.timetable.TimetableDatabase
import com.findyourtrain.app.data.timetable.TimetablePositionEstimator
import com.findyourtrain.app.data.timetable.TimetableSchedulePoint
import com.findyourtrain.app.data.user.UserDataDatabase
import com.findyourtrain.app.data.user.TrainObservationStore
import com.findyourtrain.app.data.user.TrainObservationSource
import com.findyourtrain.app.data.user.MissingTrainQueueStore
import java.time.LocalDate
import com.findyourtrain.app.ui.MainActivity
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

data class LiveTrackingState(
    val trainNo: Int = 0,
    val isTracking: Boolean = false,
    val currentKm: Double = 0.0,
    val speedKmh: Int = 62,
    val direction: TravelDirection = TravelDirection.INDETERMINATE,
    val confidenceLabel: String = "Low",
    val isDeadReckoning: Boolean = false,
    val recentPings: List<CellPing> = emptyList(),
    val alarmTriggered: Boolean = false,
    val activeAlarmStation: String? = null,
    val locationSource: String = "CELL-ID",
    val nearestStationCode: String? = null,
    val lastLiveFixAtMs: Long = 0L,
    val isLiveStatusSharing: Boolean = false,
    val hasCheckedLocalCellCache: Boolean = false,
    val smoothedHandoffSpeedKmh: Double? = null,
    val activeMatchSource: TrackingMatchSource = TrackingMatchSource.NONE,
    val lastCorridorCheckStatus: TrackingCorridorStatus = TrackingCorridorStatus.UNCHECKED,
    val currentDelayMinutes: Int? = null,
    val etaPredictions: List<StationEtaPrediction> = emptyList(),
    val etaCalculatedAtMs: Long = 0L,
)

/**
 * Foreground service that reads cellular metadata (CID, LAC/TAC, MNC, dBm)
 * with ZERO mobile data usage, matches against local towers.db, applies
 * rolling 5-cell smoothing + dead-reckoning fallback, and fires the
 * Destination Alarm when the rider approaches their selected station.
 */
class TelephonyTrackerService : Service() {

    private val serviceScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, exception ->
            Log.e(TAG, "A background tracking operation failed; retaining the last available position.", exception)
        }
    )
    private val tracker = RollingCellTracker(maxBufferSize = 5)
    private val handoffSpeedEstimator = HandoffSpeedEstimator()
    private var lastHandoffCellId: String? = null
    private var lastHandoffTower: TowerLocation? = null
    private var lastHandoffTowerAtMs: Long = 0L
    private var lastHandoffObservationAtMs: Long = 0L
    private var lastHandoffTransitionSpeedKmh: Double? = null
    private var lastHandoffTransitionAtMs: Long = 0L
    private val supabaseSyncClient = SupabaseSyncClient()
    private lateinit var verifiedTowerCacheDb: VerifiedTowerCacheDatabase
    private lateinit var pingRepository: TrainPingRepository
    private lateinit var railGeometryAssetLoader: RailGeometryAssetLoader
    @Volatile private var railGeometryUnavailableLogged: Boolean = false

    private lateinit var telephonyManager: TelephonyManager
    private lateinit var towersDb: TowersDatabase
    private lateinit var timetableDb: TimetableDatabase
    private lateinit var userDataDb: UserDataDatabase
    private lateinit var trainObservationStore: TrainObservationStore
    private lateinit var cellMatcher: CellMatcher
    private lateinit var learnedTowerRecorder: LearnedTowerRecorder
    private lateinit var locationManager: LocationManager
    private var deadReckoningJob: Job? = null
    private var matureTowerVerificationJob: Job? = null
    private var matureTowerVerificationTimeoutJob: Job? = null
    private var learnedTowerFlushJob: Job? = null
    private var learnedTowerStopFlushJob: Job? = null
    private var telephonyCallback: TelephonyCallback? = null
    private var locationListener: LocationListener? = null
    private var routePoints: List<StationRoutePoint> = emptyList()
    private var timetableStops: List<TimetableSchedulePoint> = emptyList()
    private var trainRunDays: Int = 0
    private var isUnknownTrain: Boolean = false
    private var stationDirectoryForUnknownTrain: List<StationEntity> = emptyList()
    private var pendingTrainStopObservation: PendingTrainStopObservation? = null
    private var nextUnknownStopSequence: Int = 1
    @Volatile private var lastCellMetadata: CellMeta? = null
    @Volatile private var lastCellMetadataTimestampMs: Long = 0L
    @Volatile private var shareLiveStatusEnabled: Boolean = false
    @Volatile private var insideTrainEnabled: Boolean = InsideTrainGate.DEFAULT_ENABLED
    @Volatile private var autoLearnTowersEnabled: Boolean = false
    private var lastGpsLatitude: Double? = null
    private var lastGpsLongitude: Double? = null
    private var lastGpsCorridorDistanceMeters: Double? = null
    private var lastGpsLocationForLearning: Location? = null
    private var lastGpsTimestampMs: Long = 0L
    @Volatile private var lastGpsSampleTimestampMs: Long = 0L
    @Volatile private var lastMatureTowerVerificationRequestedAtMs: Long = 0L
    private var lastLiveLocationTimestampMs: Long = 0L

    private var activeTrainNo: Int = 0
    private var maxRouteKm: Double = 499.6
    private var avgSegmentSpeedKmh: Int = 62
    private var lastPingTimestampMs: Long = 0L
    private var lastKnownKm: Double = 0.0
    private var alarmConfig: DestinationAlarmConfig? = null
    private var alarmAlreadyFired: Boolean = false
    private lateinit var destinationAlarmPreferences: DestinationAlarmPreferences
    private var activeAlarmSessionKey: AlarmSessionKey? = null
    private var destinationAlarmStateHolder: DestinationAlarmStateHolder? = null
    private lateinit var destinationAlarmFireState: DestinationAlarmFireState

    private val alarmResourcesLock = Any()
    private var alarmRingingJob: Job? = null
    private var alarmMediaPlayer: MediaPlayer? = null
    private var alarmVibrator: Vibrator? = null
    private var alarmWakeLock: PowerManager.WakeLock? = null
    private var alarmWakeLockRenewalJob: Job? = null
    private val destinationAlarmRingingState =
        DestinationAlarmRingingState { stopAlarmResources() }
    private val destinationAlarmStopActionHandler =
        DestinationAlarmStopActionHandler { stopAlarmRinging() }

    companion object {
        const val TRACKING_CHANNEL_ID = "find_your_train_tracking"
        const val ALARM_CHANNEL_ID = "destination_alarm_v2"
        const val TRACKING_NOTIFICATION_ID = 1001
        const val ALARM_NOTIFICATION_ID = 1002
        private const val OBSERVATION_STATION_RADIUS_KM = 0.75
        private const val OBSERVATION_DEPARTURE_RADIUS_KM = 1.05
        private const val OBSERVATION_CONFIDENCE_GPS = 0.85
        private const val OBSERVATION_CONFIDENCE_CELL = 0.68
        private const val OBSERVATION_CONFIDENCE_USER = 0.45

        private const val TAG = "TelephonyTrackerService"
        private const val MATURE_TOWER_VERIFICATION_CHECK_INTERVAL_MS = 60_000L
        private const val MATURE_TOWER_VERIFICATION_FIX_TIMEOUT_MS = 2 * 60_000L

        const val ACTION_START = "com.findyourtrain.app.ACTION_START_TRACKING"
        const val ACTION_STOP = "com.findyourtrain.app.ACTION_STOP_TRACKING"
        const val ACTION_CLEAR = "com.findyourtrain.app.ACTION_CLEAR_TRACKING"
        const val ACTION_MANUAL_REPORT = "com.findyourtrain.app.ACTION_MANUAL_REPORT"
        const val ACTION_SET_SHARE_LIVE_STATUS = "com.findyourtrain.app.ACTION_SET_SHARE_LIVE_STATUS"
        const val ACTION_SET_INSIDE_TRAIN = "com.findyourtrain.app.ACTION_SET_INSIDE_TRAIN"
        const val ACTION_SET_AUTO_LEARN_TOWERS = "com.findyourtrain.app.ACTION_SET_AUTO_LEARN_TOWERS"
        const val ACTION_SET_DESTINATION_ALARM = "com.findyourtrain.app.ACTION_SET_DESTINATION_ALARM"
        const val ACTION_STOP_ALARM = "com.findyourtrain.app.ACTION_STOP_ALARM"
        private const val ALARM_WAKE_LOCK_TIMEOUT_MS = 5 * 60_000L
        private const val ALARM_WAKE_LOCK_RENEWAL_MS = 4 * 60_000L
        private val ALARM_VIBRATION_PATTERN = longArrayOf(0L, 800L, 400L, 800L, 400L)
        private val ALARM_AUDIO_ATTRIBUTES = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        const val EXTRA_TRAIN_NO = "extra_train_no"
        const val EXTRA_MAX_ROUTE_KM = "extra_max_route_km"
        const val EXTRA_MANUAL_KM = "extra_manual_km"
        const val EXTRA_MANUAL_STATION_CODE = "extra_manual_station_code"
        const val EXTRA_MANUAL_EVENT_TYPE = "extra_manual_event_type"
        const val EXTRA_SHARE_LIVE_STATUS = "extra_share_live_status"
        const val EXTRA_INSIDE_TRAIN_ENABLED = "extra_inside_train_enabled"
        const val EXTRA_AUTO_LEARN_TOWERS_ENABLED = "extra_auto_learn_towers_enabled"
        const val EXTRA_ALARM_ARMED = "extra_alarm_armed"
        const val EXTRA_RESTORE_ALARM_SESSION = "extra_restore_alarm_session"
        const val EXTRA_ALARM_STATION_CODE = "extra_alarm_station_code"
        const val EXTRA_ALARM_STATION_NAME = "extra_alarm_station_name"
        const val EXTRA_ALARM_TARGET_KM = "extra_alarm_target_km"
        const val EXTRA_ALARM_MODE = "extra_alarm_mode"
        const val EXTRA_ALARM_THRESHOLD = "extra_alarm_threshold"
        private const val LIVE_FIX_STALE_MS = 3 * 60_000L

        private val _state = MutableStateFlow(LiveTrackingState())
        val state: StateFlow<LiveTrackingState> = _state.asStateFlow()
        private val _destinationAlarmArmedState = MutableStateFlow(false)
        val destinationAlarmArmedState: StateFlow<Boolean> = _destinationAlarmArmedState.asStateFlow()

        fun startIntent(
            context: Context,
            trainNo: Int,
            maxRouteKm: Double,
            alarm: DestinationAlarmConfig? = null,
            shareLiveStatus: Boolean = false,
            restoreAlarmSession: Boolean = false
        ): Intent = Intent(context, TelephonyTrackerService::class.java).apply {
            action = ACTION_START
            putExtra(EXTRA_TRAIN_NO, trainNo)
            putExtra(EXTRA_MAX_ROUTE_KM, maxRouteKm)
            putExtra(EXTRA_SHARE_LIVE_STATUS, shareLiveStatus)
            putExtra(EXTRA_RESTORE_ALARM_SESSION, restoreAlarmSession)
            if (alarm != null) {
                putExtra(EXTRA_ALARM_STATION_CODE, alarm.stationCode)
                putExtra(EXTRA_ALARM_STATION_NAME, alarm.stationName)
                putExtra(EXTRA_ALARM_TARGET_KM, alarm.targetDistanceKm)
                putExtra(EXTRA_ALARM_MODE, alarm.mode.name)
                putExtra(EXTRA_ALARM_THRESHOLD, alarm.threshold)
            }
        }

        fun clearTrackingIntent(context: Context): Intent =
            Intent(context, TelephonyTrackerService::class.java).apply {
                action = ACTION_CLEAR
            }

        fun setInsideTrainIntent(context: Context, enabled: Boolean): Intent =
            Intent(context, TelephonyTrackerService::class.java).apply {
                action = ACTION_SET_INSIDE_TRAIN
                putExtra(EXTRA_INSIDE_TRAIN_ENABLED, enabled)
            }

        fun setAutoLearnTowersIntent(context: Context, enabled: Boolean): Intent =
            Intent(context, TelephonyTrackerService::class.java).apply {
                action = ACTION_SET_AUTO_LEARN_TOWERS
                putExtra(EXTRA_AUTO_LEARN_TOWERS_ENABLED, enabled)
            }

        fun destinationAlarmIntent(
            context: Context,
            armed: Boolean,
            alarm: DestinationAlarmConfig? = null
        ): Intent = Intent(context, TelephonyTrackerService::class.java).apply {
            action = ACTION_SET_DESTINATION_ALARM
            putExtra(EXTRA_ALARM_ARMED, armed)
            if (armed && alarm != null) {
                putExtra(EXTRA_TRAIN_NO, alarm.trainNo)
                putExtra(EXTRA_ALARM_STATION_CODE, alarm.stationCode)
                putExtra(EXTRA_ALARM_STATION_NAME, alarm.stationName)
                putExtra(EXTRA_ALARM_TARGET_KM, alarm.targetDistanceKm)
                putExtra(EXTRA_ALARM_MODE, alarm.mode.name)
                putExtra(EXTRA_ALARM_THRESHOLD, alarm.threshold)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        destinationAlarmPreferences = DestinationAlarmPreferences(applicationContext)
        destinationAlarmFireState = DestinationAlarmFireState(destinationAlarmPreferences)
        telephonyManager = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        towersDb = TowersDatabase.getInstance(applicationContext)
        timetableDb = TimetableDatabase.getInstance(applicationContext)
        userDataDb = UserDataDatabase.getInstance(applicationContext)
        trainObservationStore = TrainObservationStore(userDataDb.dao())
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        railGeometryAssetLoader = RailGeometryAssetLoader(applicationContext)
        cellMatcher = CellMatcher(
            bundledLookup = { cellId, lac, mnc -> towersDb.dao().lookupTower(cellId, lac, mnc) },
            learnedLookup = { cellId, lac, mnc, mcc ->
                userDataDb.dao().getLearnedTower(cellId, lac, mnc, mcc)
            }
        )
        learnedTowerRecorder = LearnedTowerRecorder(
            bundledTowerExists = { key ->
                key.cellId in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong() &&
                    towersDb.dao().lookupTower(key.cellId.toInt(), key.lac, key.mnc) != null
            },
            upsertLearnedTower = { tower ->
                userDataDb.dao().upsertLearnedTower(
                    cellId = tower.cellId,
                    lac = tower.lac,
                    mnc = tower.mnc,
                    mcc = tower.mcc,
                    latitude = tower.latitude,
                    longitude = tower.longitude,
                    accuracyMeters = tower.accuracyMeters,
                    observedAtMs = tower.lastSeenMs,
                    seenCount = tower.seenCount
                )
            },
            matcherFor = { latitude, longitude ->
                railGeometryAssetLoader.matcherFor(latitude, longitude)
            }
        )
        verifiedTowerCacheDb = VerifiedTowerCacheDatabase.getInstance(applicationContext)
        pingRepository = TrainPingRepository(applicationContext)
        createNotificationChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) return restoreAfterStickyRestart(flags, startId)
        if (destinationAlarmStopActionHandler.handle(intent.action, ACTION_STOP_ALARM)) {
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .cancel(ALARM_NOTIFICATION_ID)
            return START_STICKY
        }

        when (intent.action) {
            ACTION_STOP -> {
                val stoppedTrainNo = _state.value.trainNo.takeIf { it > 0 } ?: activeTrainNo
                if (stoppedTrainNo > 0) {
                    ActiveTrainSelectionPreferences(applicationContext).markTrackingStopped(stoppedTrainNo)
                }
                stopTracking()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf(startId)
                // Stop is terminal. START_STICKY could restore this still-selected train
                // and restart GPS/Cell-ID after the user explicitly stopped tracking.
                return START_NOT_STICKY
            }

            ACTION_CLEAR -> {
                ActiveTrainSelectionPreferences(applicationContext).clearSelection()
                stopTracking(flushPendingSharing = false)
                PingSyncScheduler.cancelPending(applicationContext)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf(startId)
                return START_NOT_STICKY
            }

            ACTION_MANUAL_REPORT -> {
                activeTrainNo = intent.getIntExtra(EXTRA_TRAIN_NO, activeTrainNo)
                val reportedKm = intent.getDoubleExtra(EXTRA_MANUAL_KM, lastKnownKm)
                lastKnownKm = reportedKm
                lastPingTimestampMs = System.currentTimeMillis()
                updateState(isDeadReckoning = false)
                evaluateAlarm(reportedKm, avgSegmentSpeedKmh)

                val stationCode = intent.getStringExtra(EXTRA_MANUAL_STATION_CODE)
                val eventType = intent.getStringExtra(EXTRA_MANUAL_EVENT_TYPE)
                val reportTrainNo = activeTrainNo
                if (reportTrainNo > 0 && !stationCode.isNullOrBlank() &&
                    (eventType == "ARRIVED" || eventType == "DEPARTED")
                ) {
                    serviceScope.launch {
                        val submitted = supabaseSyncClient.sendManualReport(
                            trainNo = reportTrainNo,
                            stationCode = stationCode,
                            eventType = eventType
                        )
                        if (!submitted) {
                            Log.w(TAG, "Manual station report could not be delivered; local progress remains available.")
                        }
                    }
                }
            }

            ACTION_SET_SHARE_LIVE_STATUS -> {
                shareLiveStatusEnabled = intent.getBooleanExtra(EXTRA_SHARE_LIVE_STATUS, false)
                _state.value = _state.value.copy(isLiveStatusSharing = shareLiveStatusEnabled)
                if (shareLiveStatusEnabled) {
                    serviceScope.launch { pingRepository.beginTrip(activeTrainNo) }
                } else {
                    serviceScope.launch {
                        pingRepository.clearPending()
                        PingSyncScheduler.cancelPending(applicationContext)
                    }
                }
                Log.i(TAG, "Session live-status sharing is ${if (shareLiveStatusEnabled) "enabled" else "disabled"}.")
            }

            ACTION_SET_INSIDE_TRAIN -> {
                insideTrainEnabled = intent.getBooleanExtra(EXTRA_INSIDE_TRAIN_ENABLED, false)
                autoLearnTowersEnabled = insideTrainEnabled &&
                    UserSettingsStore(applicationContext).load().autoLearnTowers
                if (InsideTrainGate.isGpsAllowed(insideTrainEnabled)) {
                    if (_state.value.isTracking) registerLocationListener()
                    if (_state.value.isTracking && autoLearnTowersEnabled) startLearnedTowerBatchLoop()
                } else {
                    stopGpsSampling()
                    clearGpsFixState()
                    stopLearnedTowerBatchLoop(flushPending = true)
                    serviceScope.launch { pingRepository.stripPendingGpsCoordinates() }
                    if (_state.value.isTracking) updateState(isDeadReckoning = false, locationSource = "CELL-ID")
                }
                Log.i(TAG, "Inside Train GPS mode changed.")
            }

            ACTION_SET_AUTO_LEARN_TOWERS -> {
                autoLearnTowersEnabled = insideTrainEnabled &&
                    intent.getBooleanExtra(EXTRA_AUTO_LEARN_TOWERS_ENABLED, false)
                if (_state.value.isTracking && autoLearnTowersEnabled) {
                    startLearnedTowerBatchLoop()
                } else {
                    stopLearnedTowerBatchLoop(flushPending = true)
                }
                Log.i(TAG, "Local learned-tower recording preference changed.")
            }

            ACTION_SET_DESTINATION_ALARM -> {
                if (!intent.getBooleanExtra(EXTRA_ALARM_ARMED, false)) {
                    updateDestinationAlarm(null)
                } else {
                    val requestedAlarm = destinationAlarmConfigFromIntent(intent, activeTrainNo, maxRouteKm)
                    if (_state.value.isTracking && requestedAlarm != null && requestedAlarm.trainNo == activeTrainNo) {
                        updateDestinationAlarm(requestedAlarm)
                    } else {
                        Log.w(TAG, "Ignored destination alarm request without a matching active tracking session.")
                    }
                }
            }

            ACTION_START -> {
                val requestedTrainNo = intent.getIntExtra(EXTRA_TRAIN_NO, 0)
                val selectedTrainNo = ActiveTrainSelectionPreferences(applicationContext)
                    .readSelection()?.trainNo
                if (requestedTrainNo <= 0 || selectedTrainNo != requestedTrainNo) {
                    Log.w(TAG, "Ignored tracking start without an explicit matching train selection.")
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                val wasTrackingSameTrain = _state.value.isTracking &&
                    _state.value.trainNo == requestedTrainNo
                if (activeAlarmSessionKey?.trainNo?.let { it != requestedTrainNo } == true) {
                    clearDestinationAlarmSession()
                }
                ActiveTrainSelectionPreferences(applicationContext).clearTrackingStopped(requestedTrainNo)
                activeTrainNo = requestedTrainNo
                _state.value = _state.value.copy(hasCheckedLocalCellCache = false)
                shareLiveStatusEnabled = intent.getBooleanExtra(EXTRA_SHARE_LIVE_STATUS, false)
                val localSettings = UserSettingsStore(applicationContext).load()
                insideTrainEnabled = localSettings.insideTrainEnabled
                autoLearnTowersEnabled = localSettings.autoLearnTowers && insideTrainEnabled
                maxRouteKm = intent.getDoubleExtra(EXTRA_MAX_ROUTE_KM, 499.6)

                val sessionKey = destinationAlarmPreferences.beginOrResumeSession(activeTrainNo)
                activeAlarmSessionKey = sessionKey
                destinationAlarmStateHolder = DestinationAlarmStateHolder(
                    sessionKey = sessionKey,
                    storage = destinationAlarmPreferences
                )
                _destinationAlarmArmedState.value = destinationAlarmStateHolder?.isArmed?.value == true

                // If the process was recreated while this train's session was persisted,
                // restore its last armed/disarmed choice even when the UI starts the service
                // before Android delivers a null-intent sticky restart.
                val hasPersistedSession = destinationAlarmPreferences.activeSessionForTrain(activeTrainNo) != null
                val restoreAlarmSession = intent.getBooleanExtra(EXTRA_RESTORE_ALARM_SESSION, false) ||
                    (!wasTrackingSameTrain && hasPersistedSession)
                if (restoreAlarmSession) {
                    val restoredAlarm = if (destinationAlarmStateHolder?.isArmed?.value == true) {
                        destinationAlarmPreferences.readAlarmConfig(sessionKey)
                    } else null
                    if (destinationAlarmStateHolder?.isArmed?.value == true && restoredAlarm == null) {
                        destinationAlarmStateHolder?.disarm()
                    }
                    alarmConfig = restoredAlarm
                    alarmAlreadyFired = restoredAlarm?.let(destinationAlarmFireState::wasFired) == true
                    _destinationAlarmArmedState.value = destinationAlarmStateHolder?.isArmed?.value == true
                } else {
                    updateDestinationAlarm(destinationAlarmConfigFromIntent(intent, activeTrainNo, maxRouteKm))
                }
                lastLiveLocationTimestampMs = 0L
                lastGpsTimestampMs = 0L
                lastGpsSampleTimestampMs = 0L
                lastMatureTowerVerificationRequestedAtMs = 0L
                matureTowerVerificationTimeoutJob?.cancel()
                matureTowerVerificationTimeoutJob = null
                lastGpsLatitude = null
                lastGpsLongitude = null
                lastGpsCorridorDistanceMeters = null
                lastCellMetadata = null
                lastCellMetadataTimestampMs = 0L
                resetHandoffTracking()
                railGeometryUnavailableLogged = false
                lastKnownKm = 0.0

                val hasLocationPermission =
                    ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
                        PackageManager.PERMISSION_GRANTED ||
                        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                        PackageManager.PERMISSION_GRANTED
                if (!hasLocationPermission) {
                    Log.w(TAG, "Location permission missing; refusing to start location foreground service.")
                    stopSelf()
                    return START_NOT_STICKY
                }

                val notification = buildTrackingNotification(
                    if (InsideTrainGate.isGpsAllowed(insideTrainEnabled)) {
                        "Starting GPS + Cell-ID tracking..."
                    } else {
                        "Starting Cell-ID-only tracking..."
                    }
                )
                try {
                    ServiceCompat.startForeground(
                        this,
                        TRACKING_NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                    )
                } catch (exception: SecurityException) {
                    Log.e(TAG, "Could not promote location tracking service; stopping safely.", exception)
                    stopSelf()
                    return START_NOT_STICKY
                } catch (exception: IllegalStateException) {
                    Log.e(TAG, "Android rejected the location foreground-service transition; stopping safely.", exception)
                    stopSelf()
                    return START_NOT_STICKY
                }
                serviceScope.launch {
                    if (shareLiveStatusEnabled) pingRepository.beginTrip(activeTrainNo)
                    val scheduleRows = timetableDb.dao().getScheduleWithPlatforms(activeTrainNo)
                    val trainMaster = timetableDb.dao().getTrainByNumber(activeTrainNo)
                    isUnknownTrain = trainMaster == null || scheduleRows.isEmpty()
                    if (isUnknownTrain) {
                        MissingTrainQueueStore(userDataDb.dao()).enqueueManualTrain(
                            trainNo = activeTrainNo,
                            recordedAtMs = System.currentTimeMillis()
                        )
                    }
                    stationDirectoryForUnknownTrain = if (isUnknownTrain) {
                        timetableDb.dao().getAllStations()
                    } else {
                        emptyList()
                    }
                    pendingTrainStopObservation = null
                    nextUnknownStopSequence = 1
                    routePoints = scheduleRows.map { stop ->
                        StationRoutePoint(
                            stationCode = stop.stationCode,
                            stationName = stop.stationName,
                            latitude = stop.stationLat,
                            longitude = stop.stationLon,
                            distanceKm = stop.distanceKm
                        )
                    }
                    timetableStops = scheduleRows.map { stop ->
                        TimetableSchedulePoint(
                            stationCode = stop.stationCode,
                            stationName = stop.stationName,
                            arrivalMin = stop.arrivalMin,
                            departureMin = stop.departureMin,
                            distanceKm = stop.distanceKm,
                            stopSequence = stop.stopSeq
                        )
                    }
                    trainRunDays = trainMaster?.runDays ?: 0
                    // GPS is sampled only after the user explicitly enables "Inside Train?".
                    if (InsideTrainGate.isGpsAllowed(insideTrainEnabled)) registerLocationListener()
            if (autoLearnTowersEnabled && insideTrainEnabled) startLearnedTowerBatchLoop()
                    registerCellListener()
                    startMatureTowerVerificationLoop()
                    if (autoLearnTowersEnabled && insideTrainEnabled) startLearnedTowerBatchLoop()
                }
                startDeadReckoningLoop()
                updateState(isDeadReckoning = false, locationSource = "CELL-ID")
                if (autoLearnTowersEnabled && insideTrainEnabled) startLearnedTowerBatchLoop()
            }
        }
        return START_STICKY
    }

    private fun destinationAlarmConfigFromIntent(
        intent: Intent,
        trainNo: Int,
        defaultMaxRouteKm: Double
    ): DestinationAlarmConfig? {
        val stationCode = intent.getStringExtra(EXTRA_ALARM_STATION_CODE)
            ?.takeIf { it.isNotBlank() } ?: return null
        val mode = runCatching {
            AlarmMode.valueOf(intent.getStringExtra(EXTRA_ALARM_MODE) ?: AlarmMode.DISTANCE_KM.name)
        }.getOrDefault(AlarmMode.DISTANCE_KM)
        val targetDistanceKm = intent.getDoubleExtra(EXTRA_ALARM_TARGET_KM, defaultMaxRouteKm)
            .takeIf { it.isFinite() && it >= 0.0 } ?: defaultMaxRouteKm
        val threshold = intent.getIntExtra(EXTRA_ALARM_THRESHOLD, 15).coerceAtLeast(1)
        return DestinationAlarmConfig(
            trainNo = trainNo,
            stationCode = stationCode,
            stationName = intent.getStringExtra(EXTRA_ALARM_STATION_NAME) ?: stationCode,
            targetDistanceKm = targetDistanceKm,
            mode = mode,
            threshold = threshold
        )
    }

    private fun updateDestinationAlarm(config: DestinationAlarmConfig?) {
        val sessionKey = activeAlarmSessionKey ?: return
        if (config == null || !config.active) {
            stopAlarmRinging()
            alarmConfig = null
            destinationAlarmPreferences.clearAlarmConfig(sessionKey)
            destinationAlarmStateHolder?.disarm()
            alarmAlreadyFired = false
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .cancel(ALARM_NOTIFICATION_ID)
        } else {
            if (config.trainNo != sessionKey.trainNo) return
            stopAlarmRinging()
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .cancel(ALARM_NOTIFICATION_ID)
            destinationAlarmFireState.resetForNewArm(config)
            alarmConfig = config
            destinationAlarmPreferences.saveAlarmConfig(sessionKey, config)
            destinationAlarmStateHolder?.arm()
            alarmAlreadyFired = false
        }
        _destinationAlarmArmedState.value = destinationAlarmStateHolder?.isArmed?.value == true
    }

    private fun clearDestinationAlarmSession() {
        val sessionKey = activeAlarmSessionKey
        if (sessionKey != null) {
            destinationAlarmStateHolder?.cancel()
            destinationAlarmPreferences.endSession(sessionKey)
        } else {
            destinationAlarmPreferences.endActiveSession()
        }
        activeAlarmSessionKey = null
        destinationAlarmStateHolder = null
        alarmConfig = null
        alarmAlreadyFired = false
        _destinationAlarmArmedState.value = false
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
            .cancel(ALARM_NOTIFICATION_ID)
    }

    private fun restoreAfterStickyRestart(flags: Int, startId: Int): Int {
        val selectedTrainNo = ActiveTrainSelectionPreferences(applicationContext)
            .readSelection()?.trainNo?.takeIf { it > 0 }
        if (selectedTrainNo == null) {
            clearDestinationAlarmSession()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
            return START_NOT_STICKY
        }

        shareLiveStatusEnabled = false
        val localSettings = UserSettingsStore(applicationContext).load()
        insideTrainEnabled = localSettings.insideTrainEnabled
        autoLearnTowersEnabled = localSettings.autoLearnTowers && insideTrainEnabled
        val hasLocationPermission =
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        if (!hasLocationPermission) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        try {
            ServiceCompat.startForeground(
                this,
                TRACKING_NOTIFICATION_ID,
                buildTrackingNotification(
                    if (InsideTrainGate.isGpsAllowed(insideTrainEnabled)) {
                        "Restoring GPS + Cell-ID tracking..."
                    } else {
                        "Restoring Cell-ID-only tracking..."
                    }
                ),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            )
        } catch (exception: SecurityException) {
            Log.e(TAG, "Could not restore the location foreground service.", exception)
            stopSelf(startId)
            return START_NOT_STICKY
        } catch (exception: IllegalStateException) {
            Log.e(TAG, "Android rejected restoration of the location foreground service.", exception)
            stopSelf(startId)
            return START_NOT_STICKY
        }

        serviceScope.launch {
            val restoredTrain = withContext(Dispatchers.IO) {
                runCatching {
                    val route = timetableDb.dao().getScheduleWithPlatforms(selectedTrainNo)
                    val routeKm = route.lastOrNull()?.distanceKm
                        ?.takeIf { it.isFinite() && it > 0.0 }
                        ?: 499.6
                    selectedTrainNo to routeKm
                }.getOrNull()
            }

            if (restoredTrain == null) {
                withContext(Dispatchers.Main.immediate) {
                    if (!_state.value.isTracking) {
                        clearDestinationAlarmSession()
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf(startId)
                    }
                }
                return@launch
            }

            withContext(Dispatchers.Main.immediate) {
                val currentSelection = ActiveTrainSelectionPreferences(applicationContext).readSelection()?.trainNo
                if (currentSelection != selectedTrainNo) {
                    // A newer explicitly selected train may already own this service and its alarm session.
                    val currentlyTrackingTrain = _state.value.trainNo.takeIf { _state.value.isTracking }
                    if (currentSelection != null && currentlyTrackingTrain == currentSelection) {
                        return@withContext
                    }
                    clearDestinationAlarmSession()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf(startId)
                    return@withContext
                }
                if (_state.value.isTracking && _state.value.trainNo > 0) return@withContext
                onStartCommand(
                    startIntent(applicationContext, restoredTrain.first, restoredTrain.second, restoreAlarmSession = true),
                    flags,
                    startId
                )
            }
        }
        return START_STICKY
    }


    @SuppressLint("MissingPermission")
    private fun registerCellListener() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val callback = object : TelephonyCallback(), TelephonyCallback.CellInfoListener {
                    override fun onCellInfoChanged(cellInfo: MutableList<CellInfo>) {
                        try {
                            handleCellInfoList(cellInfo)
                        } catch (exception: SecurityException) {
                            Log.w(TAG, "Cell-info permission unavailable; keeping the last known position.", exception)
                        }
                    }
                }
                telephonyCallback = callback
                telephonyManager.registerTelephonyCallback(mainExecutor, callback)
            }
            // Initial read of cached cell info
            telephonyManager.allCellInfo?.let { handleCellInfoList(it) }
        } catch (_: SecurityException) {
            // Permission not granted yet; service remains ready for manual reports
        } catch (exception: IllegalStateException) {
            Log.w(TAG, "Cell-info listener is unavailable in the current telephony state.", exception)
        }
    }

    @SuppressLint("MissingPermission")
    private fun registerLocationListener() {
        if (!InsideTrainGate.isGpsAllowed(insideTrainEnabled)) {
            stopGpsSampling()
            return
        }
        if (locationListener != null) return
        val hasFine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasFine) return

        // Only label true GPS-provider fixes as "Live (GPS)". Android's
        // NETWORK_PROVIDER can be cell/network-assisted and must not be presented as GPS.
        val providers = listOf(LocationManager.GPS_PROVIDER).filter { provider ->
            runCatching { locationManager.isProviderEnabled(provider) }.getOrDefault(false)
        }
        if (providers.isEmpty()) return

        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                handleGpsLocation(location)
            }
            @Deprecated("Deprecated by Android")
            override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit
        }
        locationListener = listener
        try {
            providers.forEach { provider ->
                // On-demand, low-power sampling: the request exists only while
                // the current local tower cache entry is missing, weak, or drifting.
                locationManager.requestLocationUpdates(provider, 30_000L, 100f, listener, Looper.getMainLooper())
            }
        } catch (_: SecurityException) {
            runCatching { locationManager.removeUpdates(listener) }
            locationListener = null
        } catch (_: IllegalArgumentException) {
            runCatching { locationManager.removeUpdates(listener) }
            locationListener = null
        } catch (exception: IllegalStateException) {
            runCatching { locationManager.removeUpdates(listener) }
            locationListener = null
            Log.w(TAG, "Location updates are unavailable in the current service state.", exception)
        }
    }

    private fun handleGpsLocation(location: Location) {
        lastGpsLocationForLearning = Location(location)
        val initialFix = InsideTrainGate.coordinatesOrNull(
            latitude = location.latitude,
            longitude = location.longitude,
            insideTrainEnabled = insideTrainEnabled
        ) ?: run {
            stopGpsSampling()
            clearGpsFixState()
            return
        }
        val now = System.currentTimeMillis()
        // Count every sample for the bounded verifier, but do not trust or upload
        // coordinates until real bundled HOT/OSM rail geometry accepts the fix.
        lastGpsSampleTimestampMs = now
        matureTowerVerificationTimeoutJob?.cancel()
        matureTowerVerificationTimeoutJob = null

        serviceScope.launch {
            val fix = InsideTrainGate.coordinatesOrNull(
                latitude = initialFix.latitude,
                longitude = initialFix.longitude,
                insideTrainEnabled = insideTrainEnabled
            ) ?: run {
                stopGpsSampling()
                clearGpsFixState()
                return@launch
            }
            val fixLatitude = fix.latitude ?: return@launch
            val fixLongitude = fix.longitude ?: return@launch
            val snap = try {
                railGeometryAssetLoader.matcherFor(fixLatitude, fixLongitude)
                    ?.snapToNearestSegment(fixLatitude, fixLongitude)
            } catch (exception: Exception) {
                if (!railGeometryUnavailableLogged) {
                    Log.e(TAG, "Bundled HOT/OSM rail geometry is unavailable; GPS coordinates are withheld.", exception)
                    railGeometryUnavailableLogged = true
                }
                null
            }

            _state.value = _state.value.copy(
                lastCorridorCheckStatus = when {
                    snap == null || !snap.distanceMeters.isFinite() -> TrackingCorridorStatus.UNCHECKED
                    snap.distanceMeters <= RailMapMatcher.DEFAULT_CORRIDOR_METERS -> TrackingCorridorStatus.INSIDE_CORRIDOR
                    else -> TrackingCorridorStatus.OUTSIDE_CORRIDOR
                }
            )

            if (snap == null || !snap.distanceMeters.isFinite() ||
                snap.distanceMeters > RailMapMatcher.DEFAULT_CORRIDOR_METERS
            ) {
                if (!railGeometryUnavailableLogged) {
                    val distance = snap?.distanceMeters
                    Log.i(
                        TAG,
                        if (distance == null) {
                            "Rejected GPS sample locally: no nearby bundled railway geometry is available."
                        } else {
                            "Rejected GPS sample locally: nearest railway segment is " + distance.toInt() + " m away."
                        }
                    )
                    railGeometryUnavailableLogged = true
                }

                // Preserve consented Cell-ID-only observations. The rejected
                // GPS fix contributes no latitude/longitude to the upload queue.
                val rejectedMetadata = lastCellMetadata
                if (shareLiveStatusEnabled && rejectedMetadata != null) {
                    pingRepository.recordObservation(
                        trainNo = activeTrainNo,
                        cid = rejectedMetadata.cid,
                        lac = rejectedMetadata.lac,
                        mnc = rejectedMetadata.mnc,
                        observedAtMs = now,
                        latitude = null,
                        longitude = null,
                        verifiedSampleCount = null,
                        driftVerification = false,
                        impliedSpeedKmh = impliedSpeedForPing(now),
                        corridorDistanceMeters = null
                    )
                }
                return@launch
            }

            if (!InsideTrainGate.isGpsAllowed(insideTrainEnabled)) {
                stopGpsSampling()
                clearGpsFixState()
                return@launch
            }

            railGeometryUnavailableLogged = false
            val acceptedLatitude = snap.latitude
            val acceptedLongitude = snap.longitude
            lastGpsLatitude = acceptedLatitude
            lastGpsLongitude = acceptedLongitude
            lastGpsCorridorDistanceMeters = snap.distanceMeters

            val metadata = lastCellMetadata
            val cachedTower = metadata?.let {
                verifiedTowerCacheDb.dao().lookup(it.cid.toLong(), it.lac, it.mnc)
            }
            val syncMode = PingSyncMode.fromKey(
                com.findyourtrain.app.core.util.UserSettingsStore(applicationContext).load().pingSyncMode
            )
            val divergesFromCache = cachedTower != null &&
                PingAdmissionPolicy.distanceMeters(
                    acceptedLatitude,
                    acceptedLongitude,
                    cachedTower.latitude,
                    cachedTower.longitude
                ) > syncMode.policy().gpsDivergenceRadiusMeters

            // Mature towers use one bounded verification fix. Even when drift is
            // detected, stop continuous updates; the outbox records the drift and
            // the periodic checker schedules the next verification window.
            val shouldKeepSampling =
                cachedTower == null ||
                    PingAdmissionPolicy.shouldSampleGps(cachedTower.sampleCount, syncMode)
            if (shouldKeepSampling) registerLocationListener() else stopGpsSampling()

            // Only corridor-accepted and snapped GPS coordinates can enter the
            // live ping outbox. The repository still receives cell-only rows when
            // GPS is rejected or absent; no PNR/journey data is exposed here.
            if (shareLiveStatusEnabled && metadata != null) {
                pingRepository.recordObservation(
                    trainNo = activeTrainNo,
                    cid = metadata.cid,
                    lac = metadata.lac,
                    mnc = metadata.mnc,
                    observedAtMs = now,
                    latitude = acceptedLatitude,
                    longitude = acceptedLongitude,
                    verifiedSampleCount = cachedTower?.sampleCount,
                    driftVerification = divergesFromCache,
                    impliedSpeedKmh = impliedSpeedForPing(now),
                    corridorDistanceMeters = snap.distanceMeters
                )
            }

            recordStopObservationFromLocation(
                latitude = acceptedLatitude,
                longitude = acceptedLongitude,
                source = TrainObservationSource.GPS_MATCH,
                observedAtMs = now
            )
            val match = HybridLocationMatcher.snapToRoute(
                latitude = acceptedLatitude,
                longitude = acceptedLongitude,
                route = routePoints
            )
            val validRouteStops = routePoints.filter {
                it.latitude.isFinite() && it.longitude.isFinite() &&
                    it.latitude in -90.0..90.0 && it.longitude in -180.0..180.0 &&
                    !(it.latitude == 0.0 && it.longitude == 0.0)
            }
            val nearestRouteStop = validRouteStops.minByOrNull { point ->
                HybridLocationMatcher.distanceKm(
                    acceptedLatitude,
                    acceptedLongitude,
                    point.latitude,
                    point.longitude
                )
            }
            val nearestStopDistance = nearestRouteStop?.let { point ->
                HybridLocationMatcher.distanceKm(
                    acceptedLatitude,
                    acceptedLongitude,
                    point.latitude,
                    point.longitude
                )
            }
            val resolvedKm = match?.routeDistanceKm
                ?: nearestRouteStop?.takeIf { (nearestStopDistance ?: Double.MAX_VALUE) <= 5.0 }?.distanceKm
                ?: return@launch

            lastGpsLatitude = acceptedLatitude
            lastGpsLongitude = acceptedLongitude
            lastGpsTimestampMs = now
            lastLiveLocationTimestampMs = now
            lastKnownKm = resolvedKm.coerceIn(0.0, maxRouteKm)
            lastPingTimestampMs = now
            updateState(
                isDeadReckoning = false,
                overrideKm = lastKnownKm,
                locationSource = "GPS",
                nearestStationCode = match?.nearestStationCode ?: nearestRouteStop?.stationCode,
                activeMatchSource = TrackingMatchSource.GPS_INSIDE_TRAIN
            )
            evaluateAlarm(lastKnownKm, avgSegmentSpeedKmh)
        }
    }

    private fun startMatureTowerVerificationLoop() {
        matureTowerVerificationJob?.cancel()
        matureTowerVerificationJob = serviceScope.launch {
            while (true) {
                delay(MATURE_TOWER_VERIFICATION_CHECK_INTERVAL_MS)
                val metadata = lastCellMetadata ?: continue
                val verifiedTower = verifiedTowerCacheDb.dao().lookup(
                    metadata.cid.toLong(), metadata.lac, metadata.mnc
                ) ?: continue
                val mode = PingSyncMode.fromKey(
                    com.findyourtrain.app.core.util.UserSettingsStore(applicationContext).load().pingSyncMode
                )
                val now = System.currentTimeMillis()
                val lastVerificationAnchorMs = maxOf(
                    lastGpsSampleTimestampMs,
                    lastMatureTowerVerificationRequestedAtMs
                )
                if (!InsideTrainGate.isGpsAllowed(insideTrainEnabled)) continue
                if (PingAdmissionPolicy.shouldVerifyMatureTower(
                        sampleCount = verifiedTower.sampleCount,
                        lastGpsSampleAtMs = lastVerificationAnchorMs,
                        nowMs = now,
                        mode = mode
                    )
                ) {
                    lastMatureTowerVerificationRequestedAtMs = now
                    registerLocationListener()
                    matureTowerVerificationTimeoutJob?.cancel()
                    matureTowerVerificationTimeoutJob = serviceScope.launch {
                        delay(MATURE_TOWER_VERIFICATION_FIX_TIMEOUT_MS)
                        // A successful callback updates lastGpsSampleTimestampMs
                        // and cancels this timeout. Otherwise, stop the listener
                        // and let the next 15/30-minute window schedule another try.
                        if (lastGpsSampleTimestampMs < now) stopGpsSampling()
                        matureTowerVerificationTimeoutJob = null
                    }
                }
            }
        }
    }

    private fun clearGpsFixState() {
        lastGpsLatitude = null
        lastGpsLongitude = null
        lastGpsCorridorDistanceMeters = null
        lastGpsLocationForLearning = null
        lastGpsTimestampMs = 0L
        lastGpsSampleTimestampMs = 0L
        lastLiveLocationTimestampMs = 0L
    }

    private fun stopGpsSampling() {
        matureTowerVerificationTimeoutJob?.cancel()
        matureTowerVerificationTimeoutJob = null
        locationListener?.let { listener ->
            runCatching { locationManager.removeUpdates(listener) }
        }
        locationListener = null
    }

    /**
     * Retain only verified local tower coordinates. A transition without a
     * coordinate for either endpoint is skipped rather than guessed.
     *
     * Callback work uses IO coroutines; observation timestamps prevent a
     * slower lookup for an older cell from overwriting a newer handoff.
     */
    @Synchronized
    private fun recordHandoffObservation(
        cellId: String,
        currentTower: TowerLocation?,
        observedAtMs: Long
    ) {
        if (observedAtMs <= lastHandoffObservationAtMs) return

        val changedCell = lastHandoffCellId != null && lastHandoffCellId != cellId
        val previousTower = lastHandoffTower
        val usableCurrentTower = currentTower?.takeIf { it.hasValidCoordinates }

        if (changedCell) {
            val elapsedMs = observedAtMs - lastHandoffTowerAtMs
            val rawSpeedKmh = if (previousTower != null && usableCurrentTower != null) {
                handoffSpeedEstimator.computeSpeed(previousTower, usableCurrentTower, elapsedMs)
            } else null
            // The UI median is clamped for display; admission checks the raw transition
            // so a >160 km/h spike cannot be hidden by that clamp.
            lastHandoffTransitionSpeedKmh = rawSpeedKmh
            lastHandoffTransitionAtMs = observedAtMs
            if (rawSpeedKmh != null) {
                handoffSpeedEstimator.recordTransition(previousTower!!, usableCurrentTower!!, elapsedMs)
            }
        }

        lastHandoffCellId = cellId
        lastHandoffObservationAtMs = observedAtMs
        if (usableCurrentTower == null) {
            lastHandoffTower = null
            lastHandoffTowerAtMs = 0L
        } else {
            // Refresh on repeated observations so the next transition uses
            // the latest timestamp associated with the previous cell.
            lastHandoffTower = usableCurrentTower
            lastHandoffTowerAtMs = observedAtMs
        }
    }

    private fun impliedSpeedForPing(observedAtMs: Long): Double? {
        val ageMs = observedAtMs - lastHandoffTransitionAtMs
        return if (lastHandoffTransitionAtMs > 0L && ageMs in 0L..90_000L) {
            lastHandoffTransitionSpeedKmh
        } else {
            handoffSpeedEstimator.smoothedSpeedKmh
        }
    }

    @Synchronized
    private fun resetHandoffTracking() {
        handoffSpeedEstimator.reset()
        lastHandoffCellId = null
        lastHandoffTower = null
        lastHandoffTowerAtMs = 0L
        lastHandoffObservationAtMs = 0L
        lastHandoffTransitionSpeedKmh = null
        lastHandoffTransitionAtMs = 0L
    }

    private fun handleCellInfoList(cells: List<CellInfo>) {
        val registered = cells.firstOrNull { it.isRegistered } ?: cells.firstOrNull() ?: return
        val metadata = extractCellMetadata(registered) ?: return
        val observedAtMs = System.currentTimeMillis()
        lastCellMetadata = metadata
        lastCellMetadataTimestampMs = observedAtMs

        serviceScope.launch {
            // Bundled towers.db always wins; learned_towers is a local-only fallback.
            val identity = LearnedTowerRecorder.identityFromCellInfo(registered)
            val matchKey = identity?.let { CellMatcherKey(it.cellId, it.lac, it.mnc, it.mcc) }
            val firstMatch = matchKey?.let { cellMatcher.match(it) }
            val routeTower = (firstMatch as? CellMatcherResult.Bundled)?.tower
                ?: if (matchKey == null) {
                    towersDb.dao().lookupTower(metadata.cid, metadata.lac, metadata.mnc)
                } else null
            var learnedTower = (firstMatch as? CellMatcherResult.LocalLearned)?.tower

            val verifiedTower = verifiedTowerCacheDb.dao().lookup(
                metadata.cid.toLong(), metadata.lac, metadata.mnc
            )
            val isKnownRailHandoff = lastHandoffCellId != null &&
                lastHandoffCellId != metadata.towerId &&
                lastHandoffTower?.hasValidCoordinates == true &&
                verifiedTower != null

            // Only the opt-in foreground tracking session can record. Recorder writes
            // directly to user_data.db and has no access to any network client.
            if (insideTrainEnabled && autoLearnTowersEnabled && identity != null && routeTower == null) {
                learnedTowerRecorder.record(
                    cellInfo = registered,
                    location = lastGpsLocationForLearning,
                    insideTrainEnabled = insideTrainEnabled,
                    knownRailHandoff = isKnownRailHandoff,
                    nowMs = observedAtMs
                )
                learnedTower = userDataDb.dao().getLearnedTower(
                    identity.cellId, identity.lac, identity.mnc, identity.mcc
                )
            }

            val learnedTowerLocation = learnedTower?.let { tower ->
                val latitude = tower.latitude
                val longitude = tower.longitude
                if (latitude != null && longitude != null) {
                    TowerLocation(metadata.towerId, latitude, longitude)
                } else null
            }
            recordHandoffObservation(
                cellId = metadata.towerId,
                currentTower = verifiedTower?.let {
                    TowerLocation(metadata.towerId, it.latitude, it.longitude)
                } ?: learnedTowerLocation,
                observedAtMs = observedAtMs
            )
            _state.value = _state.value.copy(hasCheckedLocalCellCache = true)
            val syncMode = PingSyncMode.fromKey(
                com.findyourtrain.app.core.util.UserSettingsStore(applicationContext).load().pingSyncMode
            )
            val gpsIsFresh = InsideTrainGate.isGpsAllowed(insideTrainEnabled) &&
                lastGpsTimestampMs > 0L &&
                System.currentTimeMillis() - lastGpsTimestampMs in 0L..60_000L
            val activeMatchSource = when {
                gpsIsFresh -> TrackingMatchSource.GPS_INSIDE_TRAIN
                learnedTower != null && routeTower == null -> TrackingMatchSource.LOCAL_LEARNED
                routeTower != null -> TrackingMatchSource.TOWERS_DB
                else -> TrackingMatchSource.NONE
            }
            _state.value = _state.value.copy(activeMatchSource = activeMatchSource)
            if (!gpsIsFresh && handoffSpeedEstimator.smoothedSpeedKmh != null) {
                // Speed remains useful for local display even when this cell
                // has no route-offset match. Do not synthesize a GPS position.
                updateState(isDeadReckoning = false, locationSource = "CELL-ID")
            }
            val gpsDiverges = gpsIsFresh && verifiedTower != null &&
                PingAdmissionPolicy.distanceMeters(
                    lastGpsLatitude ?: verifiedTower.latitude,
                    lastGpsLongitude ?: verifiedTower.longitude,
                    verifiedTower.latitude,
                    verifiedTower.longitude
                ) > syncMode.policy().gpsDivergenceRadiusMeters
            // A fresh fix is used to classify drift; it does not trigger repeated
            // sampling for a mature tower. The periodic verifier handles the next fix.
            val shouldSampleGps =
                verifiedTower == null ||
                    PingAdmissionPolicy.shouldSampleGps(verifiedTower.sampleCount, syncMode)
            if (shouldSampleGps) registerLocationListener() else stopGpsSampling()

            // Learned tower rows and their coordinates are never placed in the network outbox.
            if (shareLiveStatusEnabled && learnedTower == null) {
                val pingObservedAtMs = System.currentTimeMillis()
                val metadataFresh = pingObservedAtMs - lastCellMetadataTimestampMs in 0L..90_000L
                if (metadataFresh) {
                    pingRepository.recordObservation(
                        trainNo = activeTrainNo,
                        cid = metadata.cid,
                        lac = metadata.lac,
                        mnc = metadata.mnc,
                        observedAtMs = pingObservedAtMs,
                        latitude = if (gpsIsFresh) lastGpsLatitude else null,
                        longitude = if (gpsIsFresh) lastGpsLongitude else null,
                        verifiedSampleCount = verifiedTower?.sampleCount,
                        driftVerification = gpsDiverges,
                        impliedSpeedKmh = impliedSpeedForPing(pingObservedAtMs),
                        corridorDistanceMeters = if (gpsIsFresh) lastGpsCorridorDistanceMeters else null
                    )
                }
            }

            // If the bundled route-offset map has no entry, a cached verified
            // coordinate can still be snapped to the local timetable route.
            val fallbackTowerLatitude = verifiedTower?.latitude ?: learnedTower?.latitude
            val fallbackTowerLongitude = verifiedTower?.longitude ?: learnedTower?.longitude
            val cachedRouteMatch = if (
                routeTower == null && fallbackTowerLatitude != null && fallbackTowerLongitude != null
            ) {
                HybridLocationMatcher.snapToRoute(
                    latitude = fallbackTowerLatitude,
                    longitude = fallbackTowerLongitude,
                    route = routePoints
                )
            } else null
            if (routeTower == null && cachedRouteMatch == null && learnedTower == null && !gpsIsFresh) {
                return@launch
            }

            val now = System.currentTimeMillis()
            lastLiveLocationTimestampMs = now
            val resolvedKm = when {
                gpsIsFresh -> lastKnownKm
                routeTower != null ->
                    (lastKnownKm.coerceAtLeast(0.0) + routeTower.offsetKm).coerceIn(0.0, maxRouteKm)
                cachedRouteMatch != null ->
                    cachedRouteMatch.routeDistanceKm.coerceIn(0.0, maxRouteKm)
                learnedTower != null -> lastKnownKm.coerceIn(0.0, maxRouteKm)
                else -> return@launch
            }
            if (!gpsIsFresh) lastKnownKm = resolvedKm

            if (!gpsIsFresh) {
                if (fallbackTowerLatitude != null && fallbackTowerLongitude != null) {
                    recordStopObservationFromLocation(
                        latitude = fallbackTowerLatitude,
                        longitude = fallbackTowerLongitude,
                        source = TrainObservationSource.CELL_ID,
                        observedAtMs = now
                    )
                } else {
                    recordStopObservationFromRouteDistance(
                        routeDistanceKm = resolvedKm,
                        source = TrainObservationSource.CELL_ID,
                        observedAtMs = now
                    )
                }
            }

            val routeSegmentId = routeTower?.routeSegmentId
                ?: routePoints.indexOfFirst { it.stationCode == cachedRouteMatch?.nearestStationCode }
                    .coerceAtLeast(0)
            val ping = CellPing(
                cid = metadata.cid,
                lac = metadata.lac,
                mnc = metadata.mnc,
                signalDbm = metadata.signalDbm,
                routeSegmentId = routeSegmentId,
                offsetKm = routeTower?.offsetKm ?: 0.0,
                totalTrainKm = resolvedKm,
                timestampMs = now
            )

            tracker.push(ping)
            lastKnownKm = resolvedKm
            lastPingTimestampMs = now

            val estimate = tracker.analyze(defaultSpeedKmh = avgSegmentSpeedKmh)
            val displaySpeedKmh = if (!gpsIsFresh) {
                handoffSpeedEstimator.smoothedSpeedKmh
                    ?.roundToInt()
                    ?.coerceIn(0, HandoffSpeedEstimator.MAX_RAIL_SPEED_KMH.toInt())
                    ?: estimate.speedKmh
            } else {
                estimate.speedKmh
            }
            updateState(
                isDeadReckoning = false,
                overrideKm = resolvedKm,
                locationSource = when {
                    learnedTower != null && routeTower == null -> "LOCAL_LEARNED"
                    gpsIsFresh -> "GPS"
                    else -> "CELL-ID"
                },
                nearestStationCode = if (gpsIsFresh) _state.value.nearestStationCode
                    else cachedRouteMatch?.nearestStationCode,
                activeMatchSource = activeMatchSource
            )
            evaluateAlarm(resolvedKm, displaySpeedKmh)

            val notifText = String.format("%.1f km covered · %d km/h", estimate.currentKm, displaySpeedKmh)
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(TRACKING_NOTIFICATION_ID, buildTrackingNotification(notifText))
        }
    }

    private data class PendingTrainStopObservation(
        val stationCode: String,
        val stopSequence: Int,
        val stationLatitude: Double?,
        val stationLongitude: Double?,
        val routeDistanceKm: Double?,
        val scheduledArrivalMin: Int?,
        val scheduledDepartureMin: Int?,
        val arrivalAtMs: Long,
        val source: TrainObservationSource,
        val confidence: Double
    )

    private suspend fun recordStopObservationFromLocation(
        latitude: Double,
        longitude: Double,
        source: TrainObservationSource,
        observedAtMs: Long
    ) {
        val candidate = if (isUnknownTrain || routePoints.isEmpty()) {
            HybridLocationMatcher.nearestStations(
                latitude = latitude,
                longitude = longitude,
                stations = stationDirectoryForUnknownTrain,
                limit = 1
            ).firstOrNull()?.takeIf { it.distanceKm <= OBSERVATION_STATION_RADIUS_KM }?.let { nearby ->
                val existing = pendingTrainStopObservation
                    ?.takeIf { it.stationCode == nearby.station.code }
                PendingTrainStopObservation(
                    stationCode = nearby.station.code,
                    stopSequence = existing?.stopSequence ?: nextUnknownStopSequence,
                    stationLatitude = nearby.station.lat,
                    stationLongitude = nearby.station.lon,
                    routeDistanceKm = null,
                    scheduledArrivalMin = null,
                    scheduledDepartureMin = null,
                    arrivalAtMs = observedAtMs,
                    source = TrainObservationSource.USER_ENTRY,
                    confidence = OBSERVATION_CONFIDENCE_USER
                )
            }
        } else {
            routePoints.mapIndexed { index, point ->
                Triple(point, index, HybridLocationMatcher.distanceKm(
                    latitude, longitude, point.latitude, point.longitude
                ))
            }.minByOrNull { it.third }
                ?.takeIf { it.third <= OBSERVATION_STATION_RADIUS_KM }
                ?.let { (point, index, _) ->
                    val schedule = timetableStops.getOrNull(index)
                    PendingTrainStopObservation(
                        stationCode = point.stationCode,
                        stopSequence = schedule?.stopSequence?.takeIf { it > 0 } ?: (index + 1),
                        stationLatitude = point.latitude,
                        stationLongitude = point.longitude,
                        routeDistanceKm = point.distanceKm,
                        scheduledArrivalMin = schedule?.arrivalMin?.takeIf { it >= 0 },
                        scheduledDepartureMin = schedule?.departureMin?.takeIf { it >= 0 },
                        arrivalAtMs = observedAtMs,
                        source = source,
                        confidence = if (source == TrainObservationSource.GPS_MATCH) {
                            OBSERVATION_CONFIDENCE_GPS
                        } else OBSERVATION_CONFIDENCE_CELL
                    )
                }
        }

        val pending = pendingTrainStopObservation
        if (candidate == null) {
            if (pending != null && pending.stationLatitude != null && pending.stationLongitude != null) {
                val distance = HybridLocationMatcher.distanceKm(
                    latitude, longitude, pending.stationLatitude, pending.stationLongitude
                )
                if (distance >= OBSERVATION_DEPARTURE_RADIUS_KM) {
                    persistTrainStopDeparture(pending, observedAtMs)
                    pendingTrainStopObservation = null
                }
            }
            return
        }
        if (pending != null &&
            pending.stationCode == candidate.stationCode &&
            pending.stopSequence == candidate.stopSequence
        ) return

        if (pending != null) persistTrainStopDeparture(pending, observedAtMs)
        val arrival = candidate.copy(arrivalAtMs = observedAtMs)
        if (isUnknownTrain) {
            MissingTrainQueueStore(userDataDb.dao()).recordNearbyStation(
                trainNo = activeTrainNo,
                stationCode = arrival.stationCode,
                recordedAtMs = observedAtMs
            )
        }
        pendingTrainStopObservation = arrival
        if (isUnknownTrain) nextUnknownStopSequence += 1
        trainObservationStore.record(
            trainNo = activeTrainNo,
            stationCode = arrival.stationCode,
            stopSequence = arrival.stopSequence,
            observedArrivalMs = arrival.arrivalAtMs,
            observedDepartureMs = null,
            arrivalDelayMinutes = TrainObservationStore.delayMinutes(
                arrival.arrivalAtMs, arrival.scheduledArrivalMin
            ),
            departureDelayMinutes = null,
            source = arrival.source,
            confidenceScore = arrival.confidence,
            recordedAtMs = observedAtMs,
            daysOfRun = trainRunDays
        )
    }

    private suspend fun recordStopObservationFromRouteDistance(
        routeDistanceKm: Double,
        source: TrainObservationSource,
        observedAtMs: Long
    ) {
        if (isUnknownTrain || routePoints.isEmpty()) return
        val nearestWithIndex = routePoints.mapIndexed { index, point ->
            point to kotlin.math.abs(point.distanceKm - routeDistanceKm)
        }.minByOrNull { it.second }
            ?.takeIf { it.second <= 0.45 }
        val nearest = nearestWithIndex?.first
        val index = if (nearest == null) -1 else routePoints.indexOf(nearest)
        if (nearest == null) {
            val pending = pendingTrainStopObservation
            if (pending?.routeDistanceKm != null &&
                kotlin.math.abs(pending.routeDistanceKm - routeDistanceKm) >= OBSERVATION_DEPARTURE_RADIUS_KM
            ) {
                persistTrainStopDeparture(pending, observedAtMs)
                pendingTrainStopObservation = null
            }
            return
        }
        val schedule = timetableStops.getOrNull(index)
        val candidate = PendingTrainStopObservation(
            stationCode = nearest.stationCode,
            stopSequence = schedule?.stopSequence?.takeIf { it > 0 } ?: (index + 1),
            stationLatitude = nearest.latitude,
            stationLongitude = nearest.longitude,
            routeDistanceKm = nearest.distanceKm,
            scheduledArrivalMin = schedule?.arrivalMin?.takeIf { it >= 0 },
            scheduledDepartureMin = schedule?.departureMin?.takeIf { it >= 0 },
            arrivalAtMs = observedAtMs,
            source = source,
            confidence = OBSERVATION_CONFIDENCE_CELL
        )
        val pending = pendingTrainStopObservation
        if (pending?.stationCode == candidate.stationCode &&
            pending.stopSequence == candidate.stopSequence
        ) return
        if (pending != null) persistTrainStopDeparture(pending, observedAtMs)
        pendingTrainStopObservation = candidate
        trainObservationStore.record(
            trainNo = activeTrainNo,
            stationCode = candidate.stationCode,
            stopSequence = candidate.stopSequence,
            observedArrivalMs = candidate.arrivalAtMs,
            observedDepartureMs = null,
            arrivalDelayMinutes = TrainObservationStore.delayMinutes(
                candidate.arrivalAtMs, candidate.scheduledArrivalMin
            ),
            departureDelayMinutes = null,
            source = candidate.source,
            confidenceScore = candidate.confidence,
            recordedAtMs = observedAtMs,
            daysOfRun = trainRunDays
        )
    }

    private suspend fun persistTrainStopDeparture(
        pending: PendingTrainStopObservation,
        departureAtMs: Long
    ) {
        trainObservationStore.record(
            trainNo = activeTrainNo,
            stationCode = pending.stationCode,
            stopSequence = pending.stopSequence,
            observedArrivalMs = pending.arrivalAtMs,
            observedDepartureMs = departureAtMs,
            arrivalDelayMinutes = TrainObservationStore.delayMinutes(
                pending.arrivalAtMs, pending.scheduledArrivalMin
            ),
            departureDelayMinutes = TrainObservationStore.delayMinutes(
                departureAtMs, pending.scheduledDepartureMin
            ),
            source = pending.source,
            confidenceScore = pending.confidence,
            recordedAtMs = departureAtMs,
            daysOfRun = trainRunDays
        )
    }

    private fun selectedJourneyStartDate(): LocalDate =
        ActiveTrainSelectionPreferences(this).readOriginDepartureDate()
            ?: LocalDate.now(TimetablePositionEstimator.IST)

    private fun startDeadReckoningLoop() {
        deadReckoningJob?.cancel()
        lastPingTimestampMs = System.currentTimeMillis()
        deadReckoningJob = serviceScope.launch {
            while (true) {
                delay(30_000L)
                val now = System.currentTimeMillis()
                val liveFixAge = now - lastLiveLocationTimestampMs
                if (lastLiveLocationTimestampMs > 0L && liveFixAge <= LIVE_FIX_STALE_MS) continue

            

                // Prefer the offline DataMeet timetable when no live fix is available.
                val timetableEstimate = TimetablePositionEstimator.estimate(
                    stops = timetableStops,
                    runDays = trainRunDays,
                    journeyStartDate = selectedJourneyStartDate(),
                    nowMs = now
                )
                if (timetableEstimate != null) {
                    lastKnownKm = timetableEstimate.distanceKm.coerceIn(0.0, maxRouteKm)
                    updateState(
                        isDeadReckoning = false,
                        overrideKm = lastKnownKm,
                        locationSource = "TIMETABLE",
                        nearestStationCode = timetableEstimate.stationCode
                    )
                    evaluateAlarm(lastKnownKm, avgSegmentSpeedKmh)
                    continue
                }

                val elapsedMin = (now - lastPingTimestampMs) / 60_000.0
                if (elapsedMin >= 3.0) {
                    val extrapolatedKm = RollingCellTracker.extrapolateDeadReckoningKm(
                        lastKnownKm = lastKnownKm,
                        elapsedMinutes = elapsedMin,
                        avgSegmentSpeedKmh = avgSegmentSpeedKmh,
                        maxRouteKm = maxRouteKm
                    )
                    updateState(
                        isDeadReckoning = true,
                        overrideKm = extrapolatedKm,
                        locationSource = "DEAD-RECKONING",
                        nearestStationCode = _state.value.nearestStationCode
                    )
                    evaluateAlarm(extrapolatedKm, avgSegmentSpeedKmh)
                }
            }
        }
    }

    private fun evaluateAlarm(currentKm: Double, speedKmh: Int) {
        val alarm = alarmConfig ?: return
        if (!alarmAlreadyFired && RollingCellTracker.shouldTriggerAlarm(alarm, currentKm, speedKmh)) {
            alarmAlreadyFired = true
            destinationAlarmFireState.markFired(alarm)
            fireDestinationAlarmNotification(alarm, currentKm, speedKmh)
            updateState(isDeadReckoning = _state.value.isDeadReckoning, overrideKm = currentKm)
        }
    }

    private fun alarmSoundUri(): android.net.Uri? =
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

    /**
     * Starts an actual looping ALARM-usage player and repeating vibration. The
     * partial wake lock is acquired in bounded five-minute windows and renewed
     * only while this alarm remains active.
     */
    private fun startAlarmRinging() {
        if (!destinationAlarmRingingState.start()) return
        alarmRingingJob = serviceScope.launch {
            var preparedPlayer: MediaPlayer? = null
            try {
                val soundUri = alarmSoundUri()
                if (soundUri != null) {
                    preparedPlayer = MediaPlayer().apply {
                        setAudioAttributes(ALARM_AUDIO_ATTRIBUTES)
                        setDataSource(applicationContext, soundUri)
                        isLooping = true
                        setOnErrorListener { _, what, extra ->
                            Log.e(TAG, "Destination alarm playback failed (what=$what, extra=$extra).")
                            serviceScope.launch { stopAlarmRinging() }
                            true
                        }
                        prepare()
                    }
                }
            } catch (exception: Exception) {
                preparedPlayer?.let { runCatching { it.release() } }
                preparedPlayer = null
                Log.e(TAG, "Could not prepare the destination alarm sound; notification/vibration remain available.", exception)
            }

            val vibrator = runCatching {
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }.getOrNull()

            synchronized(alarmResourcesLock) {
                if (!destinationAlarmRingingState.isRinging) {
                    preparedPlayer?.let { runCatching { it.release() } }
                    return@launch
                }
                alarmMediaPlayer = preparedPlayer
                runCatching { preparedPlayer?.start() }
                    .onFailure { Log.e(TAG, "Could not start continuous destination alarm audio.", it) }
                alarmVibrator = vibrator
                if (vibrator?.hasVibrator() == true) {
                    runCatching {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            vibrator.vibrate(VibrationEffect.createWaveform(ALARM_VIBRATION_PATTERN, 0))
                        } else {
                            @Suppress("DEPRECATION")
                            vibrator.vibrate(ALARM_VIBRATION_PATTERN, 0)
                        }
                    }.onFailure { Log.w(TAG, "Destination alarm vibration is unavailable.", it) }
                }
                acquireAlarmWakeLockLocked()
            }
        }
    }

    private fun acquireAlarmWakeLockLocked() {
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakeLock = alarmWakeLock ?: powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "$packageName:DestinationAlarm"
        ).apply {
            setReferenceCounted(false)
        }.also { alarmWakeLock = it }

        if (!wakeLock.isHeld) wakeLock.acquire(ALARM_WAKE_LOCK_TIMEOUT_MS)
        alarmWakeLockRenewalJob?.cancel()
        alarmWakeLockRenewalJob = serviceScope.launch {
            while (isActive && destinationAlarmRingingState.isRinging) {
                delay(ALARM_WAKE_LOCK_RENEWAL_MS)
                synchronized(alarmResourcesLock) {
                    val current = alarmWakeLock
                    if (destinationAlarmRingingState.isRinging && current != null) {
                        runCatching {
                            if (current.isHeld) current.release()
                            if (destinationAlarmRingingState.isRinging) {
                                current.acquire(ALARM_WAKE_LOCK_TIMEOUT_MS)
                            }
                        }.onFailure { Log.w(TAG, "Could not renew the bounded destination alarm wake lock.", it) }
                    }
                }
            }
        }
    }

    private fun stopAlarmResources() {
        synchronized(alarmResourcesLock) {
            alarmRingingJob?.cancel()
            alarmRingingJob = null
            alarmWakeLockRenewalJob?.cancel()
            alarmWakeLockRenewalJob = null
            alarmVibrator?.let { vibrator ->
                runCatching { vibrator.cancel() }
            }
            alarmVibrator = null
            alarmMediaPlayer?.let { player ->
                runCatching { if (player.isPlaying) player.stop() }
                runCatching { player.release() }
            }
            alarmMediaPlayer = null
            alarmWakeLock?.let { wakeLock ->
                runCatching { if (wakeLock.isHeld) wakeLock.release() }
            }
            alarmWakeLock = null
        }
    }

    private fun stopAlarmRinging() {
        destinationAlarmRingingState.stop()
        // Also clean partial resources if setup was interrupted by service teardown.
        stopAlarmResources()
    }

    private fun fireDestinationAlarmNotification(
        alarm: DestinationAlarmConfig,
        currentKm: Double,
        speedKmh: Int
    ) {
        startAlarmRinging()
        val remainingKm = (alarm.targetDistanceKm - currentKm).coerceAtLeast(0.0)
        val etaMin = RollingCellTracker.estimateRemainingMinutes(currentKm, alarm.targetDistanceKm, speedKmh)

        val openActivityIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_NOTIFICATION_TRAIN_NO, activeTrainNo)
            putExtra(MainActivity.EXTRA_OPEN_LIVE_TRACKER, true)
        }
        val fullScreenIntent = PendingIntent.getActivity(
            this,
            3,
            openActivityIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            4,
            Intent(this, TelephonyTrackerService::class.java).apply {
                action = ACTION_STOP_ALARM
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, ALARM_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_train)
            .setContentTitle("Approaching ${alarm.stationName} (${alarm.stationCode})")
            .setContentText(String.format("~%.1f km away (ETA ~%d min). Prepare to alight.", remainingKm, etaMin))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setFullScreenIntent(fullScreenIntent, true)
            .setContentIntent(fullScreenIntent)
            .addAction(R.drawable.ic_stat_train, "STOP ALARM", stopIntent)
            .build()

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(ALARM_NOTIFICATION_ID, notification)
    }

    private fun buildTrackingNotification(content: String): Notification {
        val openActivityIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_NOTIFICATION_TRAIN_NO, activeTrainNo)
            putExtra(MainActivity.EXTRA_OPEN_LIVE_TRACKER, true)
        }
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            openActivityIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, TelephonyTrackerService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, TRACKING_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_train)
            .setContentTitle("Find Your Train · Tracking $activeTrainNo")
            .setContentText(content)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    private fun updateState(
        isDeadReckoning: Boolean,
        overrideKm: Double? = null,
        locationSource: String = if (isDeadReckoning) "DEAD-RECKONING" else _state.value.locationSource,
        nearestStationCode: String? = _state.value.nearestStationCode,
        activeMatchSource: TrackingMatchSource = _state.value.activeMatchSource
    ) {
        val estimate = tracker.analyze(defaultSpeedKmh = avgSegmentSpeedKmh)
        val currentKm = (overrideKm ?: lastKnownKm).takeIf { it.isFinite() } ?: 0.0
        val handoffSpeedKmh = if (locationSource == "CELL-ID") {
            handoffSpeedEstimator.smoothedSpeedKmh
                ?.roundToInt()
                ?.coerceIn(0, HandoffSpeedEstimator.MAX_RAIL_SPEED_KMH.toInt())
        } else null
        val smoothedHandoffSpeedKmh = handoffSpeedEstimator.smoothedSpeedKmh
        val etaCalculatedAtMs = System.currentTimeMillis()
        val delayReferencePosition = TimetablePositionEstimator.estimate(
            stops = timetableStops,
            runDays = trainRunDays,
            journeyStartDate = selectedJourneyStartDate(),
            nowMs = etaCalculatedAtMs
        )
        val delayReferenceSpeedKmh = (
            smoothedHandoffSpeedKmh
                ?.takeIf { it.isFinite() && it > 0.0 }
                ?: EtaCalculator.DEFAULT_SPEED_KMH
            ).coerceIn(EtaCalculator.MIN_SPEED_KMH, EtaCalculator.MAX_SPEED_KMH)
        val currentDelayMinutes = delayReferencePosition?.let { scheduledPosition ->
            (((scheduledPosition.distanceKm - currentKm) / delayReferenceSpeedKmh) * 60.0)
                .roundToInt()
                .coerceIn(
                    EtaCalculator.MIN_DELAY_MINUTES,
                    EtaCalculator.MAX_DELAY_MINUTES
                )
        }
        val upcomingStations = routePoints.asSequence()
            .filter {
                it.distanceKm.isFinite() &&
                    it.distanceKm > currentKm + 0.05 &&
                    it.stationCode.isNotBlank() &&
                    it.stationName.isNotBlank()
            }
            .sortedBy { it.distanceKm }
            .take(EtaCalculator.MAX_UPCOMING_STATIONS)
            .map { station ->
                UpcomingStationDistance(
                    stationCode = station.stationCode,
                    stationName = station.stationName,
                    remainingDistanceKm = (station.distanceKm - currentKm).coerceAtLeast(0.0)
                )
            }
            .toList()
        val etaPredictions = EtaCalculator.calculate(
            currentDelayMinutes = currentDelayMinutes ?: 0,
            upcomingStations = upcomingStations,
            smoothedHandoffSpeedKmh = smoothedHandoffSpeedKmh
        )

        _state.value = LiveTrackingState(
            trainNo = activeTrainNo,
            isTracking = true,
            currentKm = currentKm,
            speedKmh = if (isDeadReckoning) avgSegmentSpeedKmh
                else handoffSpeedKmh ?: estimate.speedKmh,
            direction = estimate.direction,
            confidenceLabel = estimate.confidenceLabel,
            isDeadReckoning = isDeadReckoning,
            recentPings = tracker.snapshot(),
            alarmTriggered = alarmAlreadyFired,
            activeAlarmStation = alarmConfig?.stationCode,
            locationSource = locationSource,
            nearestStationCode = nearestStationCode,
            lastLiveFixAtMs = lastLiveLocationTimestampMs,
            isLiveStatusSharing = shareLiveStatusEnabled,
            hasCheckedLocalCellCache = _state.value.hasCheckedLocalCellCache,
            smoothedHandoffSpeedKmh = smoothedHandoffSpeedKmh,
            activeMatchSource = activeMatchSource,
            lastCorridorCheckStatus = _state.value.lastCorridorCheckStatus,
            currentDelayMinutes = currentDelayMinutes,
            etaPredictions = etaPredictions,
            etaCalculatedAtMs = etaCalculatedAtMs
        )
    }

    private fun stopTracking(flushPendingSharing: Boolean = true) {
        stopLearnedTowerBatchLoop(flushPending = true)
        autoLearnTowersEnabled = false
        val hadSessionConsent = shareLiveStatusEnabled
        shareLiveStatusEnabled = false
        if (hadSessionConsent && flushPendingSharing &&
            ActiveTrainSelectionPreferences(applicationContext).readSelection() != null
        ) {
            PingSyncScheduler.enqueue(applicationContext, urgent = true)
        }
        pendingTrainStopObservation?.let { pending ->
            serviceScope.launch {
                runCatching { persistTrainStopDeparture(pending, System.currentTimeMillis()) }
                    .onFailure { Log.w(TAG, "Could not finalize the last local timetable observation.", it) }
            }
        }
        pendingTrainStopObservation = null
        stationDirectoryForUnknownTrain = emptyList()
        isUnknownTrain = false
        lastLiveLocationTimestampMs = 0L
        lastGpsLocationForLearning = null
        lastGpsTimestampMs = 0L
        lastCellMetadata = null
        lastCellMetadataTimestampMs = 0L
        resetHandoffTracking()
        deadReckoningJob?.cancel()
        matureTowerVerificationJob?.cancel()
        matureTowerVerificationJob = null
        matureTowerVerificationTimeoutJob?.cancel()
        matureTowerVerificationTimeoutJob = null
        lastGpsSampleTimestampMs = 0L
        lastMatureTowerVerificationRequestedAtMs = 0L
        stopGpsSampling()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            telephonyCallback?.let { callback ->
                try {
                    telephonyManager.unregisterTelephonyCallback(callback)
                } catch (exception: Exception) {
                    Log.w(TAG, "Telephony callback was already unregistered or unavailable.", exception)
                }
            }
            telephonyCallback = null
        }
        stopAlarmRinging()
        clearDestinationAlarmSession()
        _state.value = LiveTrackingState(isTracking = false)
    }

    override fun onDestroy() {
        stopAlarmRinging()
        stopTracking()
        if (::learnedTowerRecorder.isInitialized) {
            kotlinx.coroutines.runBlocking(Dispatchers.IO) {
                learnedTowerStopFlushJob?.join()
            }
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannels() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(
                TRACKING_CHANNEL_ID,
                "Live Train Tracking",
                NotificationManager.IMPORTANCE_LOW
            )
        )
        val alarmChannel = NotificationChannel(
            ALARM_CHANNEL_ID,
            "Destination Alarms",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            setSound(alarmSoundUri(), ALARM_AUDIO_ATTRIBUTES)
            enableVibration(true)
            vibrationPattern = ALARM_VIBRATION_PATTERN
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            // Best effort: Android still requires user-granted notification policy access for DND bypass.
            runCatching { setBypassDnd(true) }
        }
        nm.createNotificationChannel(alarmChannel)
    }

    private data class CellMeta(
        val cid: Int,
        val lac: Int,
        val mnc: Int,
        val signalDbm: Int,
        val radioType: String
    ) {
        val towerId: String
            get() = "$radioType:$mnc:$lac:$cid"
    }

    private fun extractCellMetadata(info: CellInfo): CellMeta? {
        return when (info) {
        is CellInfoLte -> {
            val id = info.cellIdentity as CellIdentityLte
            val mnc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                id.mncString?.toIntOrNull() ?: return null
            } else {
                @Suppress("DEPRECATION") id.mnc
            }
            if (id.ci == Int.MAX_VALUE || id.tac == Int.MAX_VALUE) null
            else CellMeta(id.ci, id.tac, mnc, info.cellSignalStrength.dbm, "LTE")
        }
        is CellInfoWcdma -> {
            val id = info.cellIdentity as CellIdentityWcdma
            val mnc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                id.mncString?.toIntOrNull() ?: return null
            } else {
                @Suppress("DEPRECATION") id.mnc
            }
            if (id.cid == Int.MAX_VALUE || id.lac == Int.MAX_VALUE) null
            else CellMeta(id.cid, id.lac, mnc, info.cellSignalStrength.dbm, "WCDMA")
        }
        is CellInfoGsm -> {
            val id = info.cellIdentity as CellIdentityGsm
            val mnc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                id.mncString?.toIntOrNull() ?: return null
            } else {
                @Suppress("DEPRECATION") id.mnc
            }
            if (id.cid == Int.MAX_VALUE || id.lac == Int.MAX_VALUE) null
            else CellMeta(id.cid, id.lac, mnc, info.cellSignalStrength.dbm, "GSM")
        }
        is CellInfoNr -> {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
            val id = info.cellIdentity as CellIdentityNr
            val mnc = id.mncString?.toIntOrNull() ?: return null
            if (id.nci == Long.MAX_VALUE || id.tac == Int.MAX_VALUE) null
            else CellMeta(id.nci.toInt(), id.tac, mnc, info.cellSignalStrength.dbm, "NR")
        }
            else -> null
        }
    }

    private fun startLearnedTowerBatchLoop() {
        if (!::learnedTowerRecorder.isInitialized || !_state.value.isTracking) return
        if (learnedTowerFlushJob?.isActive == true) return
        learnedTowerFlushJob = serviceScope.launch {
            learnedTowerStopFlushJob?.join()
            while (_state.value.isTracking && insideTrainEnabled && autoLearnTowersEnabled) {
                delay(LearnedTowerRecorder.BATCH_INTERVAL_MS)
                val settings = UserSettingsStore(applicationContext).load()
                if (!_state.value.isTracking || !insideTrainEnabled ||
                    !settings.insideTrainEnabled || !settings.autoLearnTowers
                ) break
                learnedTowerRecorder.flushPending()
            }
        }
    }

    private fun stopLearnedTowerBatchLoop(flushPending: Boolean) {
        learnedTowerFlushJob?.cancel()
        learnedTowerFlushJob = null
        if (!::learnedTowerRecorder.isInitialized) return
        if (flushPending) {
            if (learnedTowerStopFlushJob?.isActive != true) {
                learnedTowerStopFlushJob = serviceScope.launch {
                    learnedTowerRecorder.flushPending(force = true)
                    learnedTowerRecorder.stop()
                }
            }
        } else {
            learnedTowerRecorder.stop()
        }
    }
}
