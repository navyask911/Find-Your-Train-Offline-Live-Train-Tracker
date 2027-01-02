package com.findyourtrain.app.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Train
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.findyourtrain.app.R
import com.findyourtrain.app.core.pnr.ChartPreparedNotificationAction
import com.findyourtrain.app.BuildConfig
import com.findyourtrain.app.core.tracking.LiveTrackViewModel
import com.findyourtrain.app.core.tracking.TelephonyTrackerService
import com.findyourtrain.app.core.updater.DatabaseUpdater
import com.findyourtrain.app.core.updater.VerifiedTowersSnapshotUpdater
import com.findyourtrain.app.core.util.LocaleHelper
import com.findyourtrain.app.core.util.UserSettingsData
import com.findyourtrain.app.core.util.UserSettingsStore
import com.findyourtrain.app.core.work.ChartPreparedWorker
import com.findyourtrain.app.data.timetable.TimetableDatabase
import com.findyourtrain.app.data.timetable.TimetablePositionEstimator
import com.findyourtrain.app.data.timetable.TimetableSchedulePoint
import com.findyourtrain.app.data.towers.TowersDatabase
import com.findyourtrain.app.data.user.SavedLiveTrainEntity
import com.findyourtrain.app.data.user.UserDataDatabase
import com.findyourtrain.app.ui.screens.LiveTrackerScreen
import com.findyourtrain.app.ui.screens.OpenSourceLicensesDialog
import com.findyourtrain.app.ui.screens.SavedPnrsScreen
import com.findyourtrain.app.ui.screens.SearchScreen
import com.findyourtrain.app.ui.screens.SettingsDialog
import com.findyourtrain.app.ui.screens.UpdatesAboutScreen
import com.findyourtrain.app.ui.theme.FindYourTrainTheme
import com.findyourtrain.app.ui.theme.RailBlue
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class LiveTrackerNotificationRequest(
    val trainNo: Int,
    val requestId: Int
)

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}

class MainActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_NOTIFICATION_TRAIN_NO = "train_no"
        const val EXTRA_OPEN_LIVE_TRACKER = "open_live_tracker"
    }

    private val liveTrackerNotificationRequest = mutableStateOf<LiveTrackerNotificationRequest?>(null)
    private var notificationRequestId = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        showDatabaseStartupScreen(isLoading = true)
        initializeApplication()
    }

    private fun initializeApplication() {
        lifecycleScope.launch {
            val databaseError = withContext(Dispatchers.IO) {
                try {
                    // Bundled DB copies can be large disk IO. Finish them before Room opens databases.
                    DatabaseUpdater(applicationContext).ensureBundledDatabasesInstalled()
                    null
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (exception: Exception) {
                    exception
                }
            }
            if (databaseError != null) {
                showDatabaseStartupScreen(isLoading = false)
                return@launch
            }

            try {
                val settingsStore = UserSettingsStore(applicationContext)
                val initialSettings = settingsStore.load()
                LocaleHelper.applyLocale(initialSettings.localeCode)

                val timetableDb = TimetableDatabase.getInstance(applicationContext)
                TowersDatabase.getInstance(applicationContext)
                val userDb = UserDataDatabase.getInstance(applicationContext)

                setContent {
                    var settings by remember { mutableStateOf(initialSettings) }
                    FindYourTrainTheme(themeMode = settings.themeMode) {
                        FindYourTrainApp(
                            timetableDb = timetableDb,
                            userDb = userDb,
                            settings = settings,
                            onSettingsChange = { updated ->
                                val insideTrainChanged = settings.insideTrainEnabled != updated.insideTrainEnabled
                                val autoLearnChanged = settings.autoLearnTowers != updated.autoLearnTowers
                                settings = updated
                                settingsStore.save(updated)
                                if (insideTrainChanged && TelephonyTrackerService.state.value.isTracking) {
                                    applicationContext.startService(
                                        TelephonyTrackerService.setInsideTrainIntent(
                                            applicationContext,
                                            updated.insideTrainEnabled
                                        )
                                    )
                                }
                                if (autoLearnChanged && TelephonyTrackerService.state.value.isTracking) {
                                    applicationContext.startService(
                                        TelephonyTrackerService.setAutoLearnTowersIntent(
                                            applicationContext,
                                            updated.autoLearnTowers && updated.insideTrainEnabled
                                        )
                                    )
                                }
                            },
                            notificationRequest = liveTrackerNotificationRequest.value
                        )
                    }
                }

                // Optional public aggregate cache refresh runs in the background;
                // all bundled databases and personal user_data.db remain untouched.
                lifecycleScope.launch(Dispatchers.IO) {
                    runCatching { VerifiedTowersSnapshotUpdater(applicationContext).refresh() }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                showDatabaseStartupScreen(isLoading = false)
            }
        }
    }

    private fun showDatabaseStartupScreen(isLoading: Boolean) {
        setContent {
            FindYourTrainTheme(themeMode = UserSettingsData().themeMode) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        if (isLoading) CircularProgressIndicator()
                        Text(
                            if (isLoading) "Preparing offline train databases…"
                            else "Offline databases could not be prepared. Your personal PNR data was not changed."
                        )
                        if (!isLoading) {
                            TextButton(onClick = { initializeApplication() }) {
                                Text("Retry")
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == ChartPreparedNotificationAction.ACTION_OPEN_CHART_PREPARED) {
            val pnrNumber = intent.getStringExtra(ChartPreparedNotificationAction.EXTRA_PNR_NUMBER)
            intent.action = null
            intent.removeExtra(ChartPreparedNotificationAction.EXTRA_PNR_NUMBER)
            if (!pnrNumber.isNullOrBlank()) {
                ChartPreparedNotificationAction.copyAndOpenOfficialEnquiry(this, pnrNumber)
            }
            return
        }

        val shouldOpenLiveTracker = runCatching {
            intent?.getBooleanExtra(EXTRA_OPEN_LIVE_TRACKER, false) == true
        }.getOrDefault(false)
        if (!shouldOpenLiveTracker) return

        val requestedTrainNo = runCatching {
            intent?.getIntExtra(EXTRA_NOTIFICATION_TRAIN_NO, 0) ?: 0
        }.getOrDefault(0)
        if (requestedTrainNo > 0) {
            requestLiveTracker(requestedTrainNo)
            return
        }

    }

    private fun requestLiveTracker(trainNo: Int) {
        if (trainNo <= 0) return
        notificationRequestId += 1
        liveTrackerNotificationRequest.value = LiveTrackerNotificationRequest(
            trainNo = trainNo,
            requestId = notificationRequestId
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FindYourTrainApp(
    timetableDb: TimetableDatabase,
    userDb: UserDataDatabase,
    settings: UserSettingsData,
    onSettingsChange: (UserSettingsData) -> Unit,
    notificationRequest: LiveTrackerNotificationRequest?
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val liveTrackViewModel: LiveTrackViewModel = viewModel(
        factory = remember(context) { LiveTrackViewModel.Factory(context.applicationContext) }
    )
    val activeTrain by liveTrackViewModel.activeTrain.collectAsState()
    val originDepartureDate by liveTrackViewModel.originDepartureDate.collectAsState()
    val sharedTrackingState by TelephonyTrackerService.state.collectAsState()
    val trackingManuallyStopped = activeTrain?.let { train ->
        liveTrackViewModel.isTrackingManuallyStopped(train.trainNo) &&
            !(sharedTrackingState.isTracking && sharedTrackingState.trainNo == train.trainNo)
    } ?: false
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    var activeTab by remember { mutableStateOf(BottomTab.SEARCH) }
    var showSettings by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showOpenSourceLicenses by remember { mutableStateOf(false) }
    var showPositionHelp by remember { mutableStateOf(false) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var updateRunning by remember { mutableStateOf(false) }
    var updateNeedsRestart by remember { mutableStateOf(false) }
    var updateMessage by remember { mutableStateOf("Check the latest offline database bundle.") }
    var updateGeneratedAt by remember { mutableStateOf<String?>(null) }

    fun selectTrain(
        trainNo: Int,
        fromStationCode: String? = null,
        fromStationDate: LocalDate? = null
    ) {
        if (trainNo <= 0) return
        val now = System.currentTimeMillis()
        val previous = activeTrain?.takeIf { it.trainNo == trainNo }
        val selection = SavedLiveTrainEntity(
            trainNo = trainNo,
            addedAt = previous?.addedAt ?: now,
            lastOpenedAt = now,
            isCompleted = false
        )
        if (!fromStationCode.isNullOrBlank() && fromStationDate != null) {
            scope.launch {
                val resolvedOriginDate = runCatching {
                    withContext(Dispatchers.IO) {
                        val stops = timetableDb.dao().getScheduleWithPlatforms(trainNo).map { stop ->
                            TimetableSchedulePoint(
                                stationCode = stop.stationCode,
                                stationName = stop.stationName,
                                arrivalMin = stop.arrivalMin,
                                departureMin = stop.departureMin,
                                distanceKm = stop.distanceKm,
                                stopSequence = stop.stopSeq
                            )
                        }
                        TimetablePositionEstimator.originDepartureDateForStationDeparture(
                            stops = stops,
                            stationCode = fromStationCode,
                            stationDepartureDate = fromStationDate
                        )
                    }
                }.getOrNull() ?: fromStationDate
                liveTrackViewModel.selectTrain(selection, resolvedOriginDate)
                activeTab = BottomTab.LIVE
            }
        } else {
            liveTrackViewModel.selectTrain(selection)
            activeTab = BottomTab.LIVE
        }
    }

    LaunchedEffect(notificationRequest?.requestId) {
        notificationRequest?.trainNo?.takeIf { it > 0 }?.let { selectTrain(it) }
    }

    BackHandler(enabled = activeTab != BottomTab.SEARCH || drawerState.isOpen) {
        if (drawerState.isOpen) scope.launch { drawerState.close() }
        else activeTab = BottomTab.SEARCH
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp)
                )
                HorizontalDivider()
                NavigationDrawerItem(
                    label = { Text("Search trains") },
                    icon = { Icon(Icons.Default.Search, contentDescription = null) },
                    selected = activeTab == BottomTab.SEARCH,
                    onClick = {
                        scope.launch { drawerState.close() }
                        activeTab = BottomTab.SEARCH
                    },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
                NavigationDrawerItem(
                    label = { Text("Live train tracking") },
                    icon = { Icon(Icons.Default.Sensors, contentDescription = null) },
                    selected = activeTab == BottomTab.LIVE,
                    onClick = {
                        scope.launch { drawerState.close() }
                        activeTab = BottomTab.LIVE
                    },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
                NavigationDrawerItem(
                    label = { Text("About and open-source licenses") },
                    icon = { Icon(Icons.Default.Info, contentDescription = null) },
                    selected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        showAbout = true
                    },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
                HorizontalDivider(modifier = Modifier.padding(top = 8.dp))
                Text(
                    text = "Utilities",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 20.dp, top = 18.dp, bottom = 6.dp)
                )
                NavigationDrawerItem(
                    label = { Text("Update Timetable") },
                    icon = { Icon(Icons.Default.Storage, contentDescription = null) },
                    selected = false,
                    onClick = {
                        scope.launch {
                            drawerState.close()
                            showUpdateDialog = true
                            updateRunning = true
                            updateNeedsRestart = false
                            updateMessage = "Checking the latest ci-latest GitHub Release bundle…"
                            updateGeneratedAt = null
                            val result = DatabaseUpdater(context.applicationContext).checkAndUpdate()
                            updateRunning = false
                            updateMessage = result.message
                            updateGeneratedAt = result.remoteGeneratedAtUtc
                            updateNeedsRestart = result.updatedTimetable || result.updatedTowers
                        }
                    },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
                NavigationDrawerItem(
                    label = { Text("Clear Recent Searches") },
                    icon = { Icon(Icons.Default.Delete, contentDescription = null) },
                    selected = false,
                    onClick = {
                        scope.launch {
                            drawerState.close()
                            userDb.dao().clearRecentSearches()
                            Toast.makeText(context, "Recent searches cleared on this device.", Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
                NavigationDrawerItem(
                    label = { Text("How it checks your position") },
                    icon = { Icon(Icons.Default.Info, contentDescription = null) },
                    selected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        showPositionHelp = true
                    },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Default.Menu, contentDescription = "Open navigation drawer", tint = Color.White)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = RailBlue,
                        titleContentColor = Color.White,
                        navigationIconContentColor = Color.White,
                        actionIconContentColor = Color.White
                    ),
                    title = {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.White.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Train,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Text(
                                text = stringResource(R.string.app_name),
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    actions = {
                        if (activeTab == BottomTab.LIVE && activeTrain != null) {
                            IconButton(onClick = { liveTrackViewModel.clear() }) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "Clear active train",
                                    tint = Color.White
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                Toast.makeText(
                                    context,
                                    "Voice search is not available offline. Enter a station or train number.",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        ) {
                            Icon(Icons.Default.Mic, contentDescription = "Voice search", tint = Color.White)
                        }
                        IconButton(onClick = { showSettings = true }) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = stringResource(R.string.settings),
                                tint = Color.White
                            )
                        }
                    }
                )
            },
            bottomBar = {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ) {
                    MAIN_BOTTOM_NAVIGATION_TABS.forEach { destination ->
                        val icon = when (destination.tab) {
                            BottomTab.SEARCH -> Icons.Default.Search
                            BottomTab.LIVE -> Icons.Default.Sensors
                            BottomTab.PNRS -> Icons.Default.ConfirmationNumber
                            BottomTab.UPDATES -> Icons.Default.Storage
                        }
                        NavigationBarItem(
                            selected = activeTab == destination.tab,
                            onClick = { activeTab = destination.tab },
                            alwaysShowLabel = true,
                            icon = {
                                Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                                    Icon(icon, contentDescription = destination.label, modifier = Modifier.size(24.dp))
                                }
                            },
                            label = {
                                Text(
                                    destination.label,
                                    maxLines = 1,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        )
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .padding(innerPadding)
                    .background(MaterialTheme.colorScheme.background)
            ) {
                when (activeTab) {
                    BottomTab.SEARCH -> SearchScreen(
                        timetableDb = timetableDb,
                        userDb = userDb,
                        onSelectTrain = { trainNo, fromCode, fromDate -> selectTrain(trainNo, fromCode, fromDate) },
                        onOpenPnrs = { activeTab = BottomTab.PNRS }
                    )
                    BottomTab.LIVE -> LiveTrackerScreen(
                        activeTrain = activeTrain,
                        timetableDb = timetableDb,
                        userDb = userDb,
                        onSearchTrain = { activeTab = BottomTab.SEARCH },
                        autoStartSuppressed = trackingManuallyStopped,
                        journeyStartDate = originDepartureDate,
                        onJourneyStartDateChange = liveTrackViewModel::updateOriginDepartureDate,
                        onTrackingStartRequested = {
                            activeTrain?.let { liveTrackViewModel.allowTrackingStart(it.trainNo) }
                        }
                    )
                    BottomTab.PNRS -> SavedPnrsScreen(
                        userDb = userDb,
                        onTrackTrain = { trainNo -> selectTrain(trainNo) }
                    )
                    BottomTab.UPDATES -> UpdatesAboutScreen(
                        userDb = userDb,
                        onOpenTrain = { trainNo -> selectTrain(trainNo) },
                        onOpenSettings = { showSettings = true }
                    )
                }
            }
        }
    }

    if (showSettings) {
        SettingsDialog(
            settings = settings,
            onSettingsChange = onSettingsChange,
            onClearRecentSearches = {
                scope.launch { userDb.dao().clearRecentSearches() }
            },
            onClearPnrHistory = {
                scope.launch {
                    val savedPnrNumbers = userDb.dao().getAllPnrNumbers()
                    ChartPreparedWorker.cancelAll(context, savedPnrNumbers)
                    userDb.dao().clearAllPnrs()
                }
            },
            onDismiss = { showSettings = false }
        )
    }

    if (showAbout) {
        AlertDialog(
            onDismissRequest = { showAbout = false },
            title = { Text("About Find Your Train") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Version ${BuildConfig.VERSION_NAME}", fontWeight = FontWeight.SemiBold)
                    Text("© 2026 VibeSyncro Technologies Pvt Ltd — All Rights Reserved")
                    Text(
                        text = "${stringResource(R.string.disclaimer)}\n\n${stringResource(R.string.attribution_opencellid)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { showOpenSourceLicenses = true }) { Text("Open Source Licenses") }
                    TextButton(onClick = { showAbout = false }) { Text(stringResource(R.string.done)) }
                }
            }
        )
    }

    if (showOpenSourceLicenses) {
        OpenSourceLicensesDialog(onDismissRequest = { showOpenSourceLicenses = false })
    }

    if (showPositionHelp) {
        AlertDialog(
            onDismissRequest = { showPositionHelp = false },
            title = { Text("How your position is checked") },
            text = {
                Text(
                    "Find Your Train first uses GPS on this device, then matches Cell ID locally against towers.db. " +
                        "When those sources are unavailable or stale, it checks recent positions that other riders explicitly opted to share, " +
                        "then estimates progress from the offline timetable using India Standard Time. " +
                        "Your saved PNRs, recent searches and active train list remain in user_data.db on this device."
                )
            },
            confirmButton = {
                TextButton(onClick = { showPositionHelp = false }) { Text(stringResource(R.string.done)) }
            }
        )
    }

    if (showUpdateDialog) {
        AlertDialog(
            onDismissRequest = { if (!updateRunning) showUpdateDialog = false },
            title = { Text("Update offline timetable") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (updateRunning) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text("Checking / downloading release assets…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Text(updateMessage, style = MaterialTheme.typography.bodySmall)
                    updateGeneratedAt?.let {
                        Text(
                            text = "Last updated (manifest.json): $it",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        "Only timetable.db and towers.db are updated. user_data.db, saved PNRs and active trains are never replaced.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showUpdateDialog = false
                        if (updateNeedsRestart) activity?.recreate()
                    },
                    enabled = !updateRunning
                ) {
                    Text(if (updateNeedsRestart) "Restart app" else stringResource(R.string.done))
                }
            },
            dismissButton = {
                if (!updateNeedsRestart) {
                    TextButton(onClick = { showUpdateDialog = false }, enabled = !updateRunning) {
                        Text("Close")
                    }
                }
            }
        )
    }
}
