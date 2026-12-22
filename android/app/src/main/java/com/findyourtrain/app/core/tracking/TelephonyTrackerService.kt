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
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.telephony.CellIdentityGsm
import android.telephony.CellIdentityLte
import android.telephony.CellIdentityWcdma
import android.telephony.CellInfo
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoWcdma
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.findyourtrain.app.core.sync.SupabaseSyncClient
import com.findyourtrain.app.R
import com.findyourtrain.app.data.towers.TowersDatabase
import com.findyourtrain.app.data.timetable.HybridLocationMatcher
import com.findyourtrain.app.data.timetable.StationRoutePoint
import com.findyourtrain.app.data.timetable.TimetableDatabase
import com.findyourtrain.app.data.timetable.TimetablePositionEstimator
import com.findyourtrain.app.data.timetable.TimetableSchedulePoint
import com.findyourtrain.app.data.user.UserDataDatabase
import com.findyourtrain.app.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    val isSharingLiveStatus: Boolean = false
)

/**
 * Foreground service that reads cellular metadata (CID, LAC/TAC, MNC, dBm)
 * with ZERO mobile data usage, matches against local towers.db, applies
 * rolling 5-cell smoothing + dead-reckoning fallback, and fires the
 * Destination Alarm when the rider approaches their selected station.
 */
class TelephonyTrackerService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tracker = RollingCellTracker(maxBufferSize = 5)

    private lateinit var telephonyManager: TelephonyManager
    private lateinit var towersDb: TowersDatabase
    private lateinit var timetableDb: TimetableDatabase
    private lateinit var locationManager: LocationManager
    private var deadReckoningJob: Job? = null
    private var telephonyCallback: TelephonyCallback? = null
    private var locationListener: LocationListener? = null
    private var routePoints: List<StationRoutePoint> = emptyList()
    private var timetableStops: List<TimetableSchedulePoint> = emptyList()
    private var trainRunDays: Int = 127
    private var lastCellMetadata: CellMeta? = null
    private var lastGpsLatitude: Double? = null
    private var lastGpsLongitude: Double? = null
    private var lastGpsTimestampMs: Long = 0L
    private var lastLiveLocationTimestampMs: Long = 0L
    private var lastCrowdsourcedPollTimestampMs: Long = 0L
    private var lastSharedPingTimestampMs: Long = 0L

    private var activeTrainNo: Int = 0
    private var maxRouteKm: Double = 499.6
    private var avgSegmentSpeedKmh: Int = 62
    private var lastPingTimestampMs: Long = 0L
    private var lastKnownKm: Double = 0.0
    private var alarmConfig: DestinationAlarmConfig? = null
    private var alarmAlreadyFired: Boolean = false
    private var shareLiveStatusOptIn: Boolean = false
    private val syncClient = SupabaseSyncClient()

    companion object {
        const val TRACKING_CHANNEL_ID = "find_your_train_tracking"
        const val ALARM_CHANNEL_ID = "find_your_train_alarm"
        const val TRACKING_NOTIFICATION_ID = 1001
        const val ALARM_NOTIFICATION_ID = 1002

        private const val TAG = "TelephonyTrackerService"

        const val ACTION_START = "com.findyourtrain.app.ACTION_START_TRACKING"
        const val ACTION_STOP = "com.findyourtrain.app.ACTION_STOP_TRACKING"
        const val ACTION_MANUAL_REPORT = "com.findyourtrain.app.ACTION_MANUAL_REPORT"
        const val ACTION_UPDATE_SHARING = "com.findyourtrain.app.ACTION_UPDATE_SHARING"

        const val EXTRA_TRAIN_NO = "extra_train_no"
        const val EXTRA_MAX_ROUTE_KM = "extra_max_route_km"
        const val EXTRA_MANUAL_KM = "extra_manual_km"
        const val EXTRA_ALARM_STATION_CODE = "extra_alarm_station_code"
        const val EXTRA_ALARM_STATION_NAME = "extra_alarm_station_name"
        const val EXTRA_ALARM_TARGET_KM = "extra_alarm_target_km"
        const val EXTRA_ALARM_MODE = "extra_alarm_mode"
        const val EXTRA_ALARM_THRESHOLD = "extra_alarm_threshold"
        const val EXTRA_SHARE_LIVE_STATUS = "extra_share_live_status"
        private const val LIVE_FIX_STALE_MS = 3 * 60_000L
        private const val CROWDSOURCED_MAX_AGE_MS = 5 * 60_000L
        private const val CROWDSOURCED_POLL_INTERVAL_MS = 60_000L

        private val _state = MutableStateFlow(LiveTrackingState())
        val state: StateFlow<LiveTrackingState> = _state.asStateFlow()

        fun startIntent(
            context: Context,
            trainNo: Int,
            maxRouteKm: Double,
            alarm: DestinationAlarmConfig? = null,
            shareLiveStatus: Boolean = false
        ): Intent = Intent(context, TelephonyTrackerService::class.java).apply {
            action = ACTION_START
            putExtra(EXTRA_TRAIN_NO, trainNo)
            putExtra(EXTRA_MAX_ROUTE_KM, maxRouteKm)
            putExtra(EXTRA_SHARE_LIVE_STATUS, shareLiveStatus)
            if (alarm != null) {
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
        telephonyManager = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        towersDb = TowersDatabase.getInstance(applicationContext)
        timetableDb = TimetableDatabase.getInstance(applicationContext)
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        createNotificationChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) return restoreAfterStickyRestart(flags, startId)

        when (intent.action) {
            ACTION_STOP -> {
                stopTracking()
                stopSelf()
            }

            ACTION_UPDATE_SHARING -> {
                shareLiveStatusOptIn = intent.getBooleanExtra(EXTRA_SHARE_LIVE_STATUS, false)
                if (!shareLiveStatusOptIn) {
                    lastSharedPingTimestampMs = System.currentTimeMillis()
                }
                if (_state.value.isTracking && _state.value.trainNo == activeTrainNo) {
                    updateState(isDeadReckoning = _state.value.isDeadReckoning)
                }
            }

            ACTION_MANUAL_REPORT -> {
                val reportedKm = intent.getDoubleExtra(EXTRA_MANUAL_KM, lastKnownKm)
                lastKnownKm = reportedKm
                lastPingTimestampMs = System.currentTimeMillis()
                updateState(isDeadReckoning = false)
                evaluateAlarm(reportedKm, avgSegmentSpeedKmh)
            }

            ACTION_START -> {
                activeTrainNo = intent.getIntExtra(EXTRA_TRAIN_NO, 0)
                maxRouteKm = intent.getDoubleExtra(EXTRA_MAX_ROUTE_KM, 499.6)
                shareLiveStatusOptIn = intent.getBooleanExtra(EXTRA_SHARE_LIVE_STATUS, false)
                val stationCode = intent.getStringExtra(EXTRA_ALARM_STATION_CODE)
                alarmConfig = if (stationCode != null) {
                    DestinationAlarmConfig(
                        trainNo = activeTrainNo,
                        stationCode = stationCode,
                        stationName = intent.getStringExtra(EXTRA_ALARM_STATION_NAME) ?: stationCode,
                        targetDistanceKm = intent.getDoubleExtra(EXTRA_ALARM_TARGET_KM, maxRouteKm),
                        mode = AlarmMode.valueOf(
                            intent.getStringExtra(EXTRA_ALARM_MODE) ?: AlarmMode.DISTANCE_KM.name
                        ),
                        threshold = intent.getIntExtra(EXTRA_ALARM_THRESHOLD, 15)
                    )
                } else null
                alarmAlreadyFired = false
                lastLiveLocationTimestampMs = 0L
                lastGpsTimestampMs = 0L
                lastCrowdsourcedPollTimestampMs = 0L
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

                val notification = buildTrackingNotification("Starting GPS + Cell-ID tracking...")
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
                }
                registerCellListener()
                serviceScope.launch {
                    val scheduleRows = timetableDb.dao().getScheduleWithPlatforms(activeTrainNo)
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
                            distanceKm = stop.distanceKm
                        )
                    }
                    trainRunDays = timetableDb.dao().getTrainByNumber(activeTrainNo)?.runDays ?: 127
                    registerLocationListener()
                }
                startDeadReckoningLoop()
                updateState(isDeadReckoning = false, locationSource = "CELL-ID")
            }
        }
        return START_STICKY
    }

    private fun restoreAfterStickyRestart(flags: Int, startId: Int): Int {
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
                buildTrackingNotification("Restoring active train tracking..."),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            )
        } catch (exception: SecurityException) {
            Log.e(TAG, "Could not restore the location foreground service.", exception)
            stopSelf(startId)
            return START_NOT_STICKY
        }

        serviceScope.launch {
            val restoredTrain = withContext(Dispatchers.IO) {
                runCatching {
                    val trainNo = UserDataDatabase.getInstance(applicationContext)
                        .dao()
                        .observeActiveLiveTrains()
                        .first()
                        .firstOrNull()
                        ?.trainNo
                        ?: return@runCatching null
                    if (trainNo <= 0) return@runCatching null
                    val route = timetableDb.dao().getScheduleWithPlatforms(trainNo)
                    val routeKm = route.lastOrNull()?.distanceKm
                        ?.takeIf { it.isFinite() && it > 0.0 }
                        ?: 499.6
                    trainNo to routeKm
                }.getOrNull()
            }

            if (restoredTrain == null) {
                withContext(Dispatchers.Main.immediate) {
                    if (!_state.value.isTracking) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf(startId)
                    }
                }
                return@launch
            }

            withContext(Dispatchers.Main.immediate) {
                // A new explicit ACTION_START may already have arrived while the DB fallback ran.
                if (_state.value.isTracking && _state.value.trainNo > 0) return@withContext
                onStartCommand(
                    startIntent(applicationContext, restoredTrain.first, restoredTrain.second),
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
        }
    }

    @SuppressLint("MissingPermission")
    private fun registerLocationListener() {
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
                locationManager.requestLocationUpdates(provider, 5_000L, 5f, listener, Looper.getMainLooper())
            }
        } catch (_: SecurityException) {
            runCatching { locationManager.removeUpdates(listener) }
            locationListener = null
        } catch (_: IllegalArgumentException) {
            runCatching { locationManager.removeUpdates(listener) }
            locationListener = null
        }
    }

    private fun handleGpsLocation(location: Location) {
        val now = System.currentTimeMillis()
        serviceScope.launch {
            val match = HybridLocationMatcher.snapToRoute(
                latitude = location.latitude,
                longitude = location.longitude,
                route = routePoints
            )
            val validRouteStops = routePoints.filter {
                it.latitude.isFinite() && it.longitude.isFinite() &&
                    it.latitude in -90.0..90.0 && it.longitude in -180.0..180.0 &&
                    !(it.latitude == 0.0 && it.longitude == 0.0)
            }
            val nearestRouteStop = validRouteStops.minByOrNull { point ->
                HybridLocationMatcher.distanceKm(
                    location.latitude,
                    location.longitude,
                    point.latitude,
                    point.longitude
                )
            }
            val nearestStopDistance = nearestRouteStop?.let { point ->
                HybridLocationMatcher.distanceKm(
                    location.latitude,
                    location.longitude,
                    point.latitude,
                    point.longitude
                )
            }
            val resolvedKm = match?.routeDistanceKm
                ?: nearestRouteStop?.takeIf { (nearestStopDistance ?: Double.MAX_VALUE) <= 5.0 }?.distanceKm
                ?: return@launch

            lastGpsLatitude = location.latitude
            lastGpsLongitude = location.longitude
            lastGpsTimestampMs = now
            lastLiveLocationTimestampMs = now
            lastKnownKm = resolvedKm.coerceIn(0.0, maxRouteKm)
            lastPingTimestampMs = now
            updateState(
                isDeadReckoning = false,
                overrideKm = lastKnownKm,
                locationSource = "GPS",
                nearestStationCode = match?.nearestStationCode ?: nearestRouteStop?.stationCode
            )
            evaluateAlarm(lastKnownKm, avgSegmentSpeedKmh)

            // Coordinates are sent only after the explicit Share live status opt-in.
            val cell = lastCellMetadata
            if (shareLiveStatusOptIn && activeTrainNo > 0 && cell != null &&
                now - lastSharedPingTimestampMs >= 30_000L
            ) {
                lastSharedPingTimestampMs = now
                syncClient.sendOptInCellPing(
                    trainNo = activeTrainNo,
                    cid = cell.cid,
                    lac = cell.lac,
                    mnc = cell.mnc,
                    latitude = location.latitude,
                    longitude = location.longitude
                )
            }
        }
    }

    private fun handleCellInfoList(cells: List<CellInfo>) {
        val registered = cells.firstOrNull { it.isRegistered } ?: cells.firstOrNull() ?: return
        val metadata = extractCellMetadata(registered) ?: return
        lastCellMetadata = metadata

        serviceScope.launch {
            val match = towersDb.dao().lookupTower(metadata.cid, metadata.lac, metadata.mnc)
                ?: return@launch

            val now = System.currentTimeMillis()
            lastLiveLocationTimestampMs = now
            val gpsFresh = now - lastGpsTimestampMs <= 60_000L
            val resolvedKm = if (gpsFresh) {
                lastKnownKm
            } else {
                (lastKnownKm.coerceAtLeast(0.0) + match.offsetKm).coerceIn(0.0, maxRouteKm)
            }
            if (!gpsFresh) lastKnownKm = resolvedKm
            val ping = CellPing(
                cid = metadata.cid,
                lac = metadata.lac,
                mnc = metadata.mnc,
                signalDbm = metadata.signalDbm,
                routeSegmentId = match.routeSegmentId,
                offsetKm = match.offsetKm,
                totalTrainKm = resolvedKm,
                timestampMs = now
            )

            tracker.push(ping)
            lastKnownKm = resolvedKm
            lastPingTimestampMs = now

            val estimate = tracker.analyze(defaultSpeedKmh = avgSegmentSpeedKmh)
            updateState(
                isDeadReckoning = false,
                overrideKm = resolvedKm,
                locationSource = if (gpsFresh) "GPS" else "CELL-ID",
                nearestStationCode = if (gpsFresh) _state.value.nearestStationCode else null
            )
            evaluateAlarm(resolvedKm, estimate.speedKmh)

            if (shareLiveStatusOptIn && activeTrainNo > 0 &&
                now - lastSharedPingTimestampMs >= 30_000L
            ) {
                lastSharedPingTimestampMs = now
                syncClient.sendOptInCellPing(
                    trainNo = activeTrainNo,
                    cid = metadata.cid,
                    lac = metadata.lac,
                    mnc = metadata.mnc,
                    latitude = if (gpsFresh) lastGpsLatitude else null,
                    longitude = if (gpsFresh) lastGpsLongitude else null
                )
            }

            val notifText = String.format("%.1f km covered · %d km/h", estimate.currentKm, estimate.speedKmh)
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(TRACKING_NOTIFICATION_ID, buildTrackingNotification(notifText))
        }
    }

    private fun startDeadReckoningLoop() {
        deadReckoningJob?.cancel()
        lastPingTimestampMs = System.currentTimeMillis()
        deadReckoningJob = serviceScope.launch {
            while (true) {
                delay(30_000L)
                val now = System.currentTimeMillis()
                val liveFixAge = now - lastLiveLocationTimestampMs
                if (lastLiveLocationTimestampMs > 0L && liveFixAge <= LIVE_FIX_STALE_MS) continue

                // Read-only community coordinates come only from other riders'
                // explicitly opted-in train_pings records. No local PNR is involved.
                if (now - lastCrowdsourcedPollTimestampMs >= CROWDSOURCED_POLL_INTERVAL_MS) {
                    lastCrowdsourcedPollTimestampMs = now
                    val crowdPosition = syncClient.fetchLatestCrowdsourcedPosition(
                        trainNo = activeTrainNo,
                        sinceMs = now - CROWDSOURCED_MAX_AGE_MS
                    )
                    if (crowdPosition != null &&
                        crowdPosition.reportedAtMs <= now &&
                        now - crowdPosition.reportedAtMs <= CROWDSOURCED_MAX_AGE_MS &&
                        crowdPosition.reportedAtMs > lastLiveLocationTimestampMs
                    ) {
                        val snapped = HybridLocationMatcher.snapToRoute(
                            latitude = crowdPosition.latitude,
                            longitude = crowdPosition.longitude,
                            route = routePoints
                        )
                        if (snapped != null) {
                            lastKnownKm = snapped.routeDistanceKm.coerceIn(0.0, maxRouteKm)
                            lastLiveLocationTimestampMs = crowdPosition.reportedAtMs
                            lastPingTimestampMs = now
                            updateState(
                                isDeadReckoning = false,
                                overrideKm = lastKnownKm,
                                locationSource = "CROWDSOURCED",
                                nearestStationCode = snapped.nearestStationCode
                            )
                            evaluateAlarm(lastKnownKm, avgSegmentSpeedKmh)
                            continue
                        }
                    }
                }

                // Prefer the offline DataMeet timetable when no live fix is available.
                val timetableEstimate = TimetablePositionEstimator.estimate(
                    stops = timetableStops,
                    runDays = trainRunDays,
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
            fireDestinationAlarmNotification(alarm, currentKm, speedKmh)
            updateState(isDeadReckoning = _state.value.isDeadReckoning, overrideKm = currentKm)
        }
    }

    private fun fireDestinationAlarmNotification(
        alarm: DestinationAlarmConfig,
        currentKm: Double,
        speedKmh: Int
    ) {
        val remainingKm = (alarm.targetDistanceKm - currentKm).coerceAtLeast(0.0)
        val etaMin = RollingCellTracker.estimateRemainingMinutes(currentKm, alarm.targetDistanceKm, speedKmh)
        val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

        val openIntent = PendingIntent.getActivity(
            this,
            3,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, ALARM_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_train)
            .setContentTitle("Approaching ${alarm.stationName} (${alarm.stationCode})")
            .setContentText(String.format("~%.1f km away (ETA ~%d min). Prepare to alight.", remainingKm, etaMin))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setSound(soundUri)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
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
        nearestStationCode: String? = _state.value.nearestStationCode
    ) {
        val estimate = tracker.analyze(defaultSpeedKmh = avgSegmentSpeedKmh)
        _state.value = LiveTrackingState(
            trainNo = activeTrainNo,
            isTracking = true,
            currentKm = overrideKm ?: lastKnownKm,
            speedKmh = if (isDeadReckoning) avgSegmentSpeedKmh else estimate.speedKmh,
            direction = estimate.direction,
            confidenceLabel = estimate.confidenceLabel,
            isDeadReckoning = isDeadReckoning,
            recentPings = tracker.snapshot(),
            alarmTriggered = alarmAlreadyFired,
            activeAlarmStation = alarmConfig?.stationCode,
            locationSource = locationSource,
            nearestStationCode = nearestStationCode,
            lastLiveFixAtMs = lastLiveLocationTimestampMs,
            isSharingLiveStatus = shareLiveStatusOptIn
        )
    }

    private fun stopTracking() {
        shareLiveStatusOptIn = false
        lastLiveLocationTimestampMs = 0L
        lastGpsTimestampMs = 0L
        deadReckoningJob?.cancel()
        locationListener?.let { listener -> runCatching { locationManager.removeUpdates(listener) } }
        locationListener = null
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
        _state.value = LiveTrackingState(isTracking = false)
    }

    override fun onDestroy() {
        stopTracking()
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
        nm.createNotificationChannel(
            NotificationChannel(
                ALARM_CHANNEL_ID,
                "Destination Alarms",
                NotificationManager.IMPORTANCE_HIGH
            )
        )
    }

    private data class CellMeta(val cid: Int, val lac: Int, val mnc: Int, val signalDbm: Int)

    private fun extractCellMetadata(info: CellInfo): CellMeta? = when (info) {
        is CellInfoLte -> {
            val id = info.cellIdentity as CellIdentityLte
            val mnc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                id.mncString?.toIntOrNull() ?: return null
            } else {
                @Suppress("DEPRECATION") id.mnc
            }
            if (id.ci == Int.MAX_VALUE || id.tac == Int.MAX_VALUE) null
            else CellMeta(id.ci, id.tac, mnc, info.cellSignalStrength.dbm)
        }
        is CellInfoWcdma -> {
            val id = info.cellIdentity as CellIdentityWcdma
            val mnc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                id.mncString?.toIntOrNull() ?: return null
            } else {
                @Suppress("DEPRECATION") id.mnc
            }
            if (id.cid == Int.MAX_VALUE || id.lac == Int.MAX_VALUE) null
            else CellMeta(id.cid, id.lac, mnc, info.cellSignalStrength.dbm)
        }
        is CellInfoGsm -> {
            val id = info.cellIdentity as CellIdentityGsm
            val mnc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                id.mncString?.toIntOrNull() ?: return null
            } else {
                @Suppress("DEPRECATION") id.mnc
            }
            if (id.cid == Int.MAX_VALUE || id.lac == Int.MAX_VALUE) null
            else CellMeta(id.cid, id.lac, mnc, info.cellSignalStrength.dbm)
        }
        else -> null
    }
}
