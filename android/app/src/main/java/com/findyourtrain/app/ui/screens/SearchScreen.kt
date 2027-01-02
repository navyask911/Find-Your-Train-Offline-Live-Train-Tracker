package com.findyourtrain.app.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import java.io.File
import java.time.LocalTime
import java.time.LocalDate
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.findyourtrain.app.R
import com.findyourtrain.app.core.enrichment.UnknownTrainEnrichmentScheduler
import com.findyourtrain.app.core.navigation.ExternalBrowserLauncher
import com.findyourtrain.app.core.monetization.AdPlacement
import com.findyourtrain.app.core.monetization.ProPassManager
import com.findyourtrain.app.core.tracking.DeviceLocationProvider
import com.findyourtrain.app.core.tracking.TelephonyTrackerService
import com.findyourtrain.app.core.util.PlatformConsensus
import com.findyourtrain.app.data.timetable.NearbyStation
import com.findyourtrain.app.data.timetable.RouteMatchRow
import com.findyourtrain.app.data.timetable.StationEntity
import com.findyourtrain.app.data.timetable.StationRepository
import com.findyourtrain.app.data.timetable.StationSearchTerms
import com.findyourtrain.app.data.timetable.StationBoardBuilder
import com.findyourtrain.app.data.timetable.StationBoardRow
import com.findyourtrain.app.data.timetable.TimetablePatchOverlay
import com.findyourtrain.app.data.timetable.TimetableDatabase
import com.findyourtrain.app.data.timetable.TimetablePositionEstimator
import com.findyourtrain.app.data.transit.OfflineTransitDatabaseDao
import com.findyourtrain.app.data.transit.OfflineTransitDatabaseSnapshot
import com.findyourtrain.app.data.transit.OfflineTransitDatabaseState
import com.findyourtrain.app.data.timetable.TrainEntity
import com.findyourtrain.app.data.user.RecentSearchEntity
import com.findyourtrain.app.data.user.MissingTrainQueueStore
import com.findyourtrain.app.data.user.UserDataDatabase
import com.findyourtrain.app.ui.components.AdBannerPlaceholder
import com.findyourtrain.app.ui.components.resolvePlatformValue
import com.findyourtrain.app.ui.theme.RailBlue
import com.findyourtrain.app.ui.theme.RailBlueSoft
import com.findyourtrain.app.ui.theme.SignalGreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val DAY_LABELS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

@Composable
fun SearchScreen(
    timetableDb: TimetableDatabase,
    userDb: UserDataDatabase,
    onSelectTrain: (Int, String?, LocalDate?) -> Unit,
    onOpenPnrs: () -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    fun hideKeyboard() {
        focusManager.clearFocus()
        keyboardController?.hide()
    }

    val stationRepository = remember(timetableDb) { StationRepository(timetableDb.dao()) }
    val stationSearchViewModel: StationSearchViewModel = viewModel(
        factory = remember(timetableDb) { StationSearchViewModel.Factory(timetableDb.dao()) }
    )
    val fromSuggestions by stationSearchViewModel.fromSuggestions.collectAsState()
    val toSuggestions by stationSearchViewModel.toSuggestions.collectAsState()
    val trainQuery by stationSearchViewModel.trainQuery.collectAsState()
    val trainResults by stationSearchViewModel.trainResults.collectAsState()
    val activeTab by stationSearchViewModel.activeTab.collectAsState()
    var fromFocused by remember { mutableStateOf(false) }
    var toFocused by remember { mutableStateOf(false) }
    val toStationFocusRequester = remember { FocusRequester() }
    var fromSuggestionsSettled by remember { mutableStateOf(false) }
    var toSuggestionsSettled by remember { mutableStateOf(false) }
    var showLocationDisclosure by remember { mutableStateOf(false) }
    var nearbyLoading by remember { mutableStateOf(false) }
    var nearbyStations by remember { mutableStateOf<List<NearbyStation>>(emptyList()) }
    var nearbyMessage by remember { mutableStateOf<String?>(null) }
    var databaseStationCount by remember { mutableIntStateOf(0) }
    var databaseTrainCount by remember { mutableIntStateOf(0) }
    var fromQuery by remember { mutableStateOf("") }
    var toQuery by remember { mutableStateOf("") }
    var selectedDayBit by remember { mutableStateOf<Int?>(null) } // 1<<0 Mon .. 1<<6 Sun
    var routeResults by remember { mutableStateOf<List<RouteMatchRow>>(emptyList()) }
    var hasPerformedRouteSearch by remember { mutableStateOf(false) }
    var routeSearchLoading by remember { mutableStateOf(false) }
    var routeSearchRequestId by remember { mutableIntStateOf(0) }
    var lookupErrorMessage by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var selectedBoardStation by remember { mutableStateOf<StationEntity?>(null) }
    var showStationBoard by remember { mutableStateOf(false) }
    var stationBoardLoading by remember { mutableStateOf(false) }
    var stationBoardRows by remember { mutableStateOf<List<StationBoardRow>>(emptyList()) }
    var serviceMode by remember { mutableStateOf("Express") }
    var transitLoading by remember { mutableStateOf(false) }
    var transitSnapshot by remember { mutableStateOf<OfflineTransitDatabaseSnapshot?>(null) }
    var showFareClassDialog by remember { mutableStateOf(false) }
    var selectedFareClass by remember { mutableStateOf("GN") }
    var sortByDuration by remember { mutableStateOf(false) }
    var showResultsMenu by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val timetablePatchOverlay = remember(context) {
        TimetablePatchOverlay.load(File(context.filesDir, TimetablePatchOverlay.FILE_NAME))
    }
    val locationProvider = remember(context) { DeviceLocationProvider(context) }

    LaunchedEffect(serviceMode, context) {
        if (serviceMode == "Express") {
            transitSnapshot = null
            transitLoading = false
        } else {
            transitLoading = true
            val assetName = if (serviceMode == "Metro") {
                OfflineTransitDatabaseDao.METRO_DATABASE
            } else {
                OfflineTransitDatabaseDao.BUS_DATABASE
            }
            transitSnapshot = withContext(Dispatchers.IO) {
                runCatching { OfflineTransitDatabaseDao(context, assetName).loadRoutes() }
                    .getOrElse {
                        OfflineTransitDatabaseSnapshot(state = OfflineTransitDatabaseState.UNREADABLE)
                    }
            }
            transitLoading = false
        }
    }

    val requestedFromStationDate = TimetablePositionEstimator.dateForRunDay(
        LocalDate.now(TimetablePositionEstimator.IST),
        selectedDayBit
    )

    LaunchedEffect(fromQuery) {
        fromSuggestionsSettled = false
        if (fromQuery.trim().length >= 2) {
            delay(300)
            fromSuggestionsSettled = true
        }
    }
    LaunchedEffect(toQuery) {
        toSuggestionsSettled = false
        if (toQuery.trim().length >= 2) {
            delay(300)
            toSuggestionsSettled = true
        }
    }

    LaunchedEffect(trainQuery) {
        val candidate = trainQuery.trim().toIntOrNull()
            ?.takeIf { it in 1..99_999 && trainQuery.trim().length in 4..5 }
            ?: return@LaunchedEffect
        val exists = withContext(Dispatchers.IO) {
            timetableDb.dao().getTrainByNumber(candidate) != null
        }
        if (!exists) {
            withContext(Dispatchers.IO) {
                MissingTrainQueueStore(userDb.dao()).enqueueManualTrain(
                    trainNo = candidate,
                    recordedAtMs = System.currentTimeMillis()
                )
            }
            UnknownTrainEnrichmentScheduler.enqueueIfOptedIn(context)
        }
    }

    fun copyQueryAndOpenOfficialNtes(query: String) {
        val currentQuery = query.trim()
        if (currentQuery.isBlank()) return

        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (clipboard != null) {
            clipboard.setPrimaryClip(
                ClipData.newPlainText(
                    context.getString(R.string.search_ntes_clip_label),
                    currentQuery
                )
            )
            Toast.makeText(
                context,
                R.string.search_ntes_query_copied,
                Toast.LENGTH_SHORT
            ).show()
        }

        if (!ExternalBrowserLauncher.openOfficialNtes(context)) {
            Toast.makeText(
                context,
                R.string.search_ntes_browser_unavailable,
                Toast.LENGTH_LONG
            ).show()
        }
    }

    fun openStationBoard(station: StationEntity) {
        selectedBoardStation = station
        showStationBoard = true
        stationBoardLoading = true
        stationBoardRows = emptyList()
        scope.launch {
            val departures = try {
                timetableDb.dao().getStationDepartures(station.code)
                    .map(timetablePatchOverlay::applyToStationDeparture)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
            stationBoardRows = StationBoardBuilder.build(
                departures = departures,
                now = LocalTime.now()
            )
            stationBoardLoading = false
        }
    }

    suspend fun loadNearbyStations() {
        nearbyLoading = true
        nearbyMessage = null
        try {
            val location = locationProvider.getCurrentLocation()
            if (location == null) {
                nearbyStations = emptyList()
                nearbyMessage = "Location unavailable. Turn on GPS or allow location; Cell-ID tracking remains available."
            } else {
                nearbyStations = stationRepository.nearestStations(location.latitude, location.longitude)
                nearbyMessage = if (nearbyStations.isEmpty()) {
                    "No geocoded stations were found near this location."
                } else {
                    "Nearest stations from your current on-device location."
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (exception: Exception) {
            nearbyStations = emptyList()
            nearbyMessage = if (exception is SecurityException) {
                "Location permission is unavailable. Cell-ID tracking can still be used."
            } else {
                "Nearby stations could not be loaded. You can still search trains offline."
            }
        } finally {
            nearbyLoading = false
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions.values.any { it }) {
            scope.launch { loadNearbyStations() }
        } else {
            nearbyMessage = "Location permission denied. You can continue with Cell-ID tracking."
        }
    }

    fun requestNearbyStations() {
        val hasPermission =
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (hasPermission) scope.launch { loadNearbyStations() }
        else showLocationDisclosure = true
    }

    LaunchedEffect(timetableDb) {
        databaseStationCount = runCatching { timetableDb.dao().countStations() }.getOrDefault(0)
        databaseTrainCount = runCatching { timetableDb.dao().countTrains() }.getOrDefault(0)
    }

    val prefs = remember { context.getSharedPreferences("find_your_train_ui", Context.MODE_PRIVATE) }
    var heroExpanded by remember { mutableStateOf(prefs.getBoolean("hero_expanded", false)) }

    fun setHeroOpen(open: Boolean) {
        heroExpanded = open
        prefs.edit().putBoolean("hero_expanded", open).apply()
    }

    fun collapseHero() {
        if (heroExpanded) setHeroOpen(false)
    }

    val proPass = remember { ProPassManager(context) }
    val trackingState by TelephonyTrackerService.state.collectAsState()
    val recentSearches by userDb.dao().observeRecentSearches().collectAsState(initial = emptyList())
    fun invalidateRouteSearch() {
        routeSearchRequestId += 1
        routeResults = emptyList()
        hasPerformedRouteSearch = false
        routeSearchLoading = false
        lookupErrorMessage = null
    }

    fun performRouteSearch(fromValue: String = fromQuery, toValue: String = toQuery) {
        collapseHero()
        routeSearchRequestId += 1
        val requestId = routeSearchRequestId
        hasPerformedRouteSearch = false
        routeResults = emptyList()
        lookupErrorMessage = null
        val from = fromValue.trim().uppercase()
        val to = toValue.trim().uppercase()
        if (from.isBlank() || to.isBlank() || from == to) {
            errorMsg = "Enter two different station codes."
            routeSearchLoading = false
            return
        }
        errorMsg = null
        hasPerformedRouteSearch = true
        routeSearchLoading = true
        scope.launch {
            try {
                // Suspend DAO methods run on Room's query executor. Ignore stale results
                // when route fields change or a newer search request supersedes this one.
                val fromMatch = stationRepository.findStation(from)
                val toMatch = stationRepository.findStation(to)
                if (requestId != routeSearchRequestId) return@launch
                val resolvedFrom = fromMatch?.code ?: from
                val resolvedTo = toMatch?.code ?: to
                val foundRows = timetableDb.dao().findTrainsBetweenStations(resolvedFrom, resolvedTo)
                if (requestId != routeSearchRequestId) return@launch
                routeResults = distinctRouteRowsByKey(foundRows) { it.trainNo }
                userDb.dao().insertRecentSearch(
                    RecentSearchEntity(
                        queryType = "ROUTE",
                        queryValue = "$resolvedFrom-$resolvedTo",
                        searchedAt = System.currentTimeMillis()
                    )
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (requestId == routeSearchRequestId) {
                    routeResults = emptyList()
                    lookupErrorMessage = "The offline timetable search could not be completed."
                }
            } finally {
                if (requestId == routeSearchRequestId) routeSearchLoading = false
            }
        }
    }

    val ntesFallbackQuery = when {
        activeTab == 0 &&
            fromSuggestionsSettled &&
            fromQuery.trim().length >= 2 &&
            fromSuggestions.isEmpty() -> fromQuery.trim()
        activeTab == 0 &&
            toSuggestionsSettled &&
            toQuery.trim().length >= 2 &&
            toSuggestions.isEmpty() -> toQuery.trim()
        activeTab == 0 &&
            hasPerformedRouteSearch &&
            !routeSearchLoading &&
            lookupErrorMessage == null &&
            routeResults.isEmpty() &&
            fromQuery.isNotBlank() &&
            toQuery.isNotBlank() -> "${fromQuery.trim()} → ${toQuery.trim()}"
        activeTab == 1 && trainQuery.isNotBlank() && trainResults.isEmpty() ->
            trainQuery.trim()
        else -> null
    }

    val visibleRouteResults = if (selectedDayBit == null) routeResults else {
        routeResults.filter { (it.runDays and selectedDayBit!!) != 0 }
    }
    val sortedRouteResults = if (sortByDuration) {
        visibleRouteResults.sortedBy { (it.arrivalMin - it.departureMin + 1440) % 1440 }
    } else visibleRouteResults

    val searchListState = rememberLazyListState()
    val firstRouteResultIndex = firstRouteResultLazyListIndex(
        hasNtesFallbackCard = ntesFallbackQuery != null,
        hasRecentSearches = recentSearches.isNotEmpty()
    )
    LaunchedEffect(
        hasPerformedRouteSearch,
        routeSearchLoading,
        sortedRouteResults.firstOrNull()?.trainNo,
        firstRouteResultIndex,
        serviceMode
    ) {
        if (serviceMode == "Express" && hasPerformedRouteSearch && !routeSearchLoading && sortedRouteResults.isNotEmpty()) {
            searchListState.animateScrollToItem(firstRouteResultIndex)
        }
    }
    Column(modifier = Modifier.fillMaxSize()) {
    LazyColumn(
        state = searchListState,
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("Express", "Metro", "Bus").forEach { mode ->
                    FilterChip(
                        selected = serviceMode == mode,
                        onClick = { serviceMode = mode },
                        label = { Text(mode) }
                    )
                }
            }
        }

        if (serviceMode == "Express") {
        item {
            Spacer(modifier = Modifier.height(2.dp))
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { setHeroOpen(!heroExpanded) }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${stringResource(R.string.hero_toggle)} (${databaseStationCount} · ${databaseTrainCount})",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.Default.ExpandMore,
                            contentDescription = if (heroExpanded) "Collapse intro" else "Expand intro",
                            modifier = Modifier.rotate(if (heroExpanded) 180f else 0f)
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenPnrs() }
                            .padding(start = 14.dp, end = 14.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ConfirmationNumber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = stringResource(R.string.open_pnr_vault),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    AnimatedVisibility(
                        visible = heroExpanded,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            HorizontalDivider(modifier = Modifier.padding(bottom = 4.dp))
                            Text(
                                text = stringResource(R.string.hero_eyebrow),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = stringResource(R.string.hero_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = stringResource(R.string.hero_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    // Segmented toggle matching web SearchView (Stations / Train No. / Name)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(
                            0 to stringResource(R.string.tab_stations),
                            1 to stringResource(R.string.tab_train_no)
                        ).forEach { (idx, label) ->
                            val selected = activeTab == idx
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.surface
                                        else androidx.compose.ui.graphics.Color.Transparent
                                    )
                                    .clickable {
                                        stationSearchViewModel.updateActiveTab(idx)
                                    }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) MaterialTheme.colorScheme.onSurface
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    if (activeTab == 0) {
                        OutlinedTextField(
                            value = fromQuery,
                            onValueChange = {
                                fromQuery = it
                                selectedBoardStation = null
                                invalidateRouteSearch()
                                stationSearchViewModel.updateFromQuery(it)
                                errorMsg = null
                            },
                            label = { Text(stringResource(R.string.from_station)) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged {
                                    fromFocused = it.isFocused
                                    if (it.isFocused) collapseHero()
                                }
                        )
                        if (fromFocused && fromQuery.trim().length >= 2 && fromSuggestions.isNotEmpty()) {
                            StationSuggestionDropdown(fromSuggestions) { station ->
                                selectedBoardStation = station
                                fromQuery = station.code
                                invalidateRouteSearch()
                                stationSearchViewModel.updateFromQuery(station.code)
                                fromFocused = false
                                errorMsg = null
                                toStationFocusRequester.requestFocus()
                            }
                        }
                        Box(modifier = Modifier.fillMaxWidth().height(28.dp)) {
                            IconButton(
                                onClick = {
                                    val tmp = fromQuery
                                    fromQuery = toQuery
                                    toQuery = tmp
                                    invalidateRouteSearch()
                                    stationSearchViewModel.updateFromQuery(fromQuery)
                                    stationSearchViewModel.updateToQuery(toQuery)
                                },
                                modifier = Modifier.align(Alignment.Center)
                                    .size(30.dp).background(RailBlueSoft, CircleShape)
                            ) {
                                Icon(Icons.Default.SwapVert, contentDescription = "Swap stations", tint = RailBlue, modifier = Modifier.size(18.dp))
                            }
                        }
                        OutlinedTextField(
                            value = toQuery,
                            onValueChange = {
                                toQuery = it
                                selectedBoardStation = null
                                invalidateRouteSearch()
                                stationSearchViewModel.updateToQuery(it)
                                errorMsg = null
                            },
                            label = { Text(stringResource(R.string.to_station)) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(toStationFocusRequester)
                                .onFocusChanged {
                                    toFocused = it.isFocused
                                    if (it.isFocused) collapseHero()
                                }
                        )
                        if (toFocused && toQuery.trim().length >= 2 && toSuggestions.isNotEmpty()) {
                            StationSuggestionDropdown(toSuggestions) { station ->
                                selectedBoardStation = station
                                toQuery = station.code
                                invalidateRouteSearch()
                                stationSearchViewModel.updateToQuery(station.code)
                                toFocused = false
                                errorMsg = null
                            }
                        }

                        OutlinedButton(
                            onClick = { requestNearbyStations() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (nearbyLoading) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.size(8.dp))
                            }
                            Text("Find nearby stations")
                        }
                        nearbyMessage?.let { message ->
                            Text(
                                text = message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        selectedBoardStation?.let { station ->
                            OutlinedButton(
                                onClick = {
                                    hideKeyboard()
                                    openStationBoard(station)
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.station_board_action))
                            }
                        }
                        if (nearbyStations.isNotEmpty()) {
                            NearbyStationList(nearbyStations) { nearby ->
                                selectedBoardStation = nearby.station
                                fromQuery = nearby.station.code
                                invalidateRouteSearch()
                                stationSearchViewModel.updateFromQuery(nearby.station.code)
                                toStationFocusRequester.requestFocus()
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        // Day-of-week filter chips matching web SearchView
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = selectedDayBit == null,
                                onClick = { selectedDayBit = null },
                                label = { Text(stringResource(R.string.any_day)) }
                            )
                            DAY_LABELS.forEachIndexed { idx, day ->
                                val bit = 1 shl idx
                                FilterChip(
                                    selected = selectedDayBit == bit,
                                    onClick = { selectedDayBit = if (selectedDayBit == bit) null else bit },
                                    label = { Text(day) }
                                )
                            }
                        }

                        if (errorMsg != null) {
                            Text(
                                text = errorMsg.orEmpty(),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(
                            onClick = {
                                performRouteSearch()
                                hideKeyboard()
                            },
                            modifier = Modifier
                                .widthIn(max = 360.dp)
                                .fillMaxWidth()
                                .align(Alignment.CenterHorizontally)
                                .height(48.dp),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SignalGreen,
                                contentColor = Color.White
                            )
                        ) {
                            Icon(Icons.Default.Search, contentDescription = null)
                            Spacer(modifier = Modifier.padding(4.dp))
                            Text(stringResource(R.string.find_trains))
                        }
                    } else {
                        OutlinedTextField(
                            value = trainQuery,
                            onValueChange = { stationSearchViewModel.updateTrainQuery(it) },
                            label = { Text(stringResource(R.string.tab_train_no_full)) },
                            placeholder = { Text("Train number or name") },
                            singleLine = true,
                            trailingIcon = {
                                if (trainQuery.isNotEmpty()) {
                                    IconButton(onClick = { stationSearchViewModel.updateTrainQuery("") }) {
                                        Icon(Icons.Default.Close, contentDescription = "Clear train search")
                                    }
                                }
                            },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = {
                                    stationSearchViewModel.refreshTrainSearch()
                                    hideKeyboard()
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { if (it.isFocused) collapseHero() }
                        )
                        Button(
                            onClick = {
                                stationSearchViewModel.refreshTrainSearch()
                                hideKeyboard()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SignalGreen,
                                contentColor = Color.White
                            )
                        ) {
                            Icon(Icons.Default.Search, contentDescription = null)
                            Spacer(modifier = Modifier.padding(4.dp))
                            Text("Find the Train")
                        }
                    }
                }
            }
        }

        val queryToCopy = ntesFallbackQuery
        if (queryToCopy != null) {
            item {
                NtesNotFoundCard(
                    onSearchOnNtes = {
                        copyQueryAndOpenOfficialNtes(queryToCopy)
                    }
                )
            }
        }

        if (recentSearches.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.recent_searches),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    TextButton(onClick = { scope.launch { userDb.dao().clearRecentSearches() } }) {
                        Text(stringResource(R.string.clear))
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    recentSearches.forEach { item ->
                        AssistChip(
                            onClick = {
                                if (item.queryType == "ROUTE") {
                                    val parts = item.queryValue.split("-")
                                    if (parts.size == 2) {
                                        fromQuery = parts[0]
                                        toQuery = parts[1]
                                        stationSearchViewModel.updateActiveTab(0)
                                        performRouteSearch(parts[0], parts[1])
                                        hideKeyboard()
                                    }
                                } else {
                                    item.queryValue.toIntOrNull()?.let { trainNo ->
                                        hideKeyboard()
                                        onSelectTrain(trainNo, null, null)
                                    }
                                }
                            },
                            label = { Text(item.queryValue.replace("-", " → ")) }
                        )
                    }
                }
            }
        }

        if (activeTab == 0) {
            if (visibleRouteResults.isEmpty()) {
                item {
                    if (hasPerformedRouteSearch && lookupErrorMessage != null) {
                        Text(
                            text = lookupErrorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else if (!hasPerformedRouteSearch) {
                        Text(
                            text = "Tap Find Trains to query bundled offline schedules via SQLite FTS5.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 12.dp)
                        )
                    }
                }
            } else {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Search results",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = {
                                    val shareText = sortedRouteResults.joinToString("\\n") { row ->
                                        "${row.trainNo} ${row.name}: ${row.fromCode} ${PlatformConsensus.formatMinutes(row.departureMin)} → ${row.toCode} ${PlatformConsensus.formatMinutes(row.arrivalMin)}"
                                    }
                                    val send = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, shareText)
                                    }
                                    context.startActivity(Intent.createChooser(send, "Share train results"))
                                }
                            ) {
                                Icon(Icons.Default.Share, contentDescription = "Share search results", tint = RailBlue)
                            }
                            Box {
                                IconButton(onClick = { showResultsMenu = true }) {
                                    Icon(Icons.Default.MoreVert, contentDescription = "Search result options", tint = RailBlue)
                                }
                                DropdownMenu(
                                    expanded = showResultsMenu,
                                    onDismissRequest = { showResultsMenu = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("All dates") },
                                        onClick = {
                                            selectedDayBit = null
                                            showResultsMenu = false
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(if (sortByDuration) "Sort by train number" else "Sort by duration") },
                                        onClick = {
                                            sortByDuration = !sortByDuration
                                            showResultsMenu = false
                                        }
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = selectedDayBit == null,
                                onClick = { selectedDayBit = null },
                                label = { Text("All Date") }
                            )
                            FilterChip(
                                selected = showFareClassDialog,
                                onClick = { showFareClassDialog = true },
                                label = { Text("Show fares · $selectedFareClass") }
                            )
                            FilterChip(
                                selected = sortByDuration,
                                onClick = { sortByDuration = !sortByDuration },
                                label = { Text(if (sortByDuration) "Sort: Duration" else "Sort by ▾") }
                            )
                        }
                    }
                }
                item {
                    Surface(
                        color = RailBlueSoft,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(fromQuery.trim().uppercase(), color = RailBlue, fontWeight = FontWeight.Bold)
                            Text("→", color = RailBlue, fontWeight = FontWeight.Bold)
                            Text(toQuery.trim().uppercase(), color = RailBlue, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                items(
                    sortedRouteResults,
                    key = { "route-result-${it.trainNo}" }
                ) { row ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                hideKeyboard()
                                onSelectTrain(row.trainNo, row.fromCode, requestedFromStationDate)
                            }
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    color = RailBlue,
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = row.trainNo.toString().padStart(5, '0'),
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        color = Color.White,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = row.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = row.type ?: "EXPRESS",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Surface(color = RailBlueSoft, shape = RoundedCornerShape(50.dp)) {
                                    Text(
                                        "OFFLINE",
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        color = RailBlue,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            val duration = (row.arrivalMin - row.departureMin + 1440) % 1440
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text(
                                        PlatformConsensus.formatMinutes(row.departureMin),
                                        style = MaterialTheme.typography.headlineSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = RailBlue
                                    )
                                    Text(row.fromCode, style = MaterialTheme.typography.labelMedium)
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        "${duration / 60}h ${duration % 60}m",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    HorizontalDivider(modifier = Modifier.width(74.dp).padding(vertical = 4.dp))
                                    Text(
                                        "${"%.1f".format(row.distanceKm)} km",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        PlatformConsensus.formatMinutes(row.arrivalMin),
                                        style = MaterialTheme.typography.headlineSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = RailBlue
                                    )
                                    Text(row.toCode, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                            Text(
                                text = "${PlatformConsensus.decodeRunDays(row.runDays)} · ${row.intermediateStops} stops · Tap to track",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        } else if (trainResults.isEmpty()) {
            if (trainQuery.isBlank()) {
                item {
                    Text(
                        text = "Enter a train number or name to search the offline timetable.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                val manualTrainNumber = trainQuery.trim().toIntOrNull()?.takeIf { it > 0 }
                if (manualTrainNumber != null) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Train not in offline database yet — saved for schedule update. You can still track it; station matches will be learned locally.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = {
                                    scope.launch {
                                        MissingTrainQueueStore(userDb.dao()).enqueueManualTrain(
                                            trainNo = manualTrainNumber,
                                            recordedAtMs = System.currentTimeMillis()
                                        )
                                        UnknownTrainEnrichmentScheduler.enqueueIfOptedIn(context)
                                        hideKeyboard()
                                        onSelectTrain(manualTrainNumber, null, null)
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Track train $manualTrainNumber anyway")
                            }
                        }
                    }
                }
            }
        } else {
            items(trainResults, key = { it.trainNo }) { train ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            hideKeyboard()
                            onSelectTrain(train.trainNo, null, null)
                        }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = train.trainNo.toString().padStart(5, '0'),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = train.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${train.type ?: "EXP"} · ${PlatformConsensus.decodeRunDays(train.runDays)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = "Track",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        item {
            if (visibleRouteResults.isNotEmpty() || (activeTab == 1 && trainResults.isNotEmpty())) {
                AdBannerPlaceholder(
                    placement = AdPlacement.SEARCH_LIST,
                    isProActive = proPass.isProActive(),
                    isDestinationAlarmActive = trackingState.activeAlarmStation != null && !trackingState.alarmTriggered
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
        } else if (transitLoading) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text("Reading local $serviceMode routes…", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        } else if (transitSnapshot?.hasRoutes == true) {
            item {
                Text(
                    "$serviceMode routes",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 12.dp)
                )
            }
            items(
                transitSnapshot?.routes.orEmpty(),
                key = { route -> "$serviceMode:${route.id}" }
            ) { route ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(route.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        val path = listOfNotNull(route.origin, route.destination)
                            .filter { it.isNotBlank() }
                            .joinToString(" → ")
                        if (path.isNotBlank()) {
                            Text(path, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        val metadata = listOfNotNull(route.operator, route.serviceType, route.detail)
                            .filter { it.isNotBlank() }
                            .joinToString(" · ")
                        if (metadata.isNotBlank()) {
                            Text(metadata, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        } else {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("$serviceMode routes", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        Text(
                            "No routes loaded yet — sync when data is published",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "The separate local $serviceMode database is missing, schema-only, or has no published routes.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    if (serviceMode == "Express" && activeTab == 0 && visibleRouteResults.isNotEmpty()) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 9.dp,
            tonalElevation = 2.dp
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Button(
                    onClick = {
                        if (!ExternalBrowserLauncher.openOfficialNtes(context)) {
                            Toast.makeText(context, R.string.search_ntes_browser_unavailable, Toast.LENGTH_LONG).show()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RailBlue,
                        contentColor = Color.White
                    )
                ) {
                    Text("Check seat availability")
                }
            }
        }
    }
    }

    if (showFareClassDialog) {
        val fareClasses = listOf("GN", "SL", "3A", "3E", "2A", "1A", "CC", "EC", "EA", "VS", "EV", "2S", "FC")
        AlertDialog(
            onDismissRequest = { showFareClassDialog = false },
            title = { Text("Preferred travel class") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    fareClasses.chunked(3).forEach { rowClasses ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            rowClasses.forEach { klass ->
                                FilterChip(
                                    selected = selectedFareClass == klass,
                                    onClick = {
                                        selectedFareClass = klass
                                        showFareClassDialog = false
                                        Toast.makeText(
                                            context,
                                            "Class preference saved. Fare amounts are not available offline.",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    },
                                    label = { Text(klass) }
                                )
                            }
                        }
                    }
                    Text(
                        "Fare quotes are not part of the offline timetable. Check the selected class with the official enquiry service.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showFareClassDialog = false }) { Text("Done") }
            }
        )
    }

    if (showStationBoard) {
        AlertDialog(
            onDismissRequest = { showStationBoard = false },
            title = {
                Text(
                    stringResource(
                        R.string.station_board_title,
                        selectedBoardStation?.name.orEmpty()
                    )
                )
            },
            text = {
                when {
                    stationBoardLoading -> {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                            Text(stringResource(R.string.station_board_loading))
                        }
                    }
                    stationBoardRows.isEmpty() -> {
                        Text(
                            stringResource(R.string.station_board_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    else -> {
                        LazyColumn(
                            modifier = Modifier.height(360.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(
                                stationBoardRows,
                                key = { "${it.trainNo}:${it.stopSeq}" }
                            ) { departure ->
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = "${departure.trainNo.toString().padStart(5, '0')} · ${departure.trainName}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    val platform = resolvePlatformValue(
                                        departure.platformNo,
                                        departure.platformHint
                                    )
                                    Text(
                                        text = if (platform == null) {
                                            departure.departureTime.toString()
                                        } else {
                                            "${departure.departureTime} · ${stringResource(R.string.station_board_platform, platform)}"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showStationBoard = false }) {
                    Text(stringResource(R.string.done))
                }
            }
        )
    }

    if (showLocationDisclosure) {
        AlertDialog(
            onDismissRequest = { showLocationDisclosure = false },
            title = { Text("Use location on this device?") },
            text = {
                Text(
                    "Location is used on-device to find nearby railway stations and improve train tracking. " +
                        "Coordinates are used only on this device; active train identity is never uploaded."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showLocationDisclosure = false
                    locationPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    )
                }) { Text("Continue") }
            },
            dismissButton = {
                TextButton(onClick = { showLocationDisclosure = false }) { Text("Not now") }
            }
        )
    }
}

@Composable
private fun StationSuggestionDropdown(
    suggestions: List<StationEntity>,
    onSelect: (StationEntity) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(vertical = 4.dp)
    ) {
        suggestions.take(6).forEachIndexed { index, station ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelect(station) }
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        station.code,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                Text(
                    StationSearchTerms.displayName(station.name),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Text("Select", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
            if (index != suggestions.take(6).lastIndex) HorizontalDivider()
        }
    }
}

@Composable
private fun NearbyStationList(
    stations: List<NearbyStation>,
    onSelect: (NearbyStation) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text("Nearest railway stations", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        stations.forEach { nearby ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelect(nearby) }
                    .padding(vertical = 5.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("${nearby.station.name} (${nearby.station.code})", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                Text(String.format("%.1f km", nearby.distanceKm), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}


@Composable
private fun NtesNotFoundCard(
    onSearchOnNtes: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.search_ntes_not_found_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = stringResource(R.string.search_ntes_not_found_message),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(
                onClick = onSearchOnNtes,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.search_ntes_button))
            }
        }
    }
}
