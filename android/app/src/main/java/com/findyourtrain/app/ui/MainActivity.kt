package com.findyourtrain.app.ui

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Train
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.findyourtrain.app.R
import com.findyourtrain.app.core.updater.DatabaseUpdater
import com.findyourtrain.app.core.util.LocaleHelper
import com.findyourtrain.app.core.util.UserSettingsData
import com.findyourtrain.app.core.util.UserSettingsStore
import com.findyourtrain.app.data.timetable.TimetableDatabase
import com.findyourtrain.app.data.towers.TowersDatabase
import com.findyourtrain.app.data.user.UserDataDatabase
import com.findyourtrain.app.ui.screens.LiveTrackerScreen
import com.findyourtrain.app.ui.screens.SavedPnrsScreen
import com.findyourtrain.app.ui.screens.SearchScreen
import com.findyourtrain.app.ui.screens.SettingsDialog
import com.findyourtrain.app.ui.screens.UpdatesAboutScreen
import com.findyourtrain.app.ui.theme.FindYourTrainTheme
import kotlinx.coroutines.launch

private enum class BottomTab {
    SEARCH,
    LIVE,
    PNRS,
    UPDATES
}

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Copy pre-bundled assets/timetable.db & assets/towers.db on first launch (user_data.db untouched)
        DatabaseUpdater(applicationContext).ensureBundledDatabasesInstalled()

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
                        settings = updated
                        settingsStore.save(updated)
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FindYourTrainApp(
    timetableDb: TimetableDatabase,
    userDb: UserDataDatabase,
    settings: UserSettingsData,
    onSettingsChange: (UserSettingsData) -> Unit
) {
    val scope = rememberCoroutineScope()
    var activeTab by remember { mutableStateOf(BottomTab.SEARCH) }
    var selectedTrainNo by remember { mutableIntStateOf(12609) }
    var showSettings by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                ),
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Train,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showSettings = true }) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = stringResource(R.string.settings),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = { showAbout = true }) {
                        Text(
                            text = stringResource(R.string.about),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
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
                NavigationBarItem(
                    selected = activeTab == BottomTab.SEARCH,
                    onClick = { activeTab = BottomTab.SEARCH },
                    icon = { Icon(Icons.Default.Search, contentDescription = null) },
                    label = { Text(stringResource(R.string.nav_search)) }
                )
                NavigationBarItem(
                    selected = activeTab == BottomTab.LIVE,
                    onClick = { activeTab = BottomTab.LIVE },
                    icon = { Icon(Icons.Default.Sensors, contentDescription = null) },
                    label = { Text(stringResource(R.string.nav_live_short)) }
                )
                NavigationBarItem(
                    selected = activeTab == BottomTab.PNRS,
                    onClick = { activeTab = BottomTab.PNRS },
                    icon = { Icon(Icons.Default.ConfirmationNumber, contentDescription = null) },
                    label = { Text(stringResource(R.string.nav_pnrs_short)) }
                )
                NavigationBarItem(
                    selected = activeTab == BottomTab.UPDATES,
                    onClick = { activeTab = BottomTab.UPDATES },
                    icon = { Icon(Icons.Default.Storage, contentDescription = null) },
                    label = { Text(stringResource(R.string.nav_updates)) }
                )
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
                    onSelectTrain = { trainNo ->
                        selectedTrainNo = trainNo
                        activeTab = BottomTab.LIVE
                    },
                    onOpenPnrs = { activeTab = BottomTab.PNRS }
                )
                BottomTab.LIVE -> LiveTrackerScreen(
                    trainNo = selectedTrainNo,
                    timetableDb = timetableDb,
                    userDb = userDb
                )
                BottomTab.PNRS -> SavedPnrsScreen(
                    userDb = userDb,
                    onTrackTrain = { trainNo ->
                        selectedTrainNo = trainNo
                        activeTab = BottomTab.LIVE
                    }
                )
                BottomTab.UPDATES -> UpdatesAboutScreen(
                    userDb = userDb,
                    onOpenTrain = { trainNo ->
                        selectedTrainNo = trainNo
                        activeTab = BottomTab.LIVE
                    },
                    onOpenSettings = { showSettings = true }
                )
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
                scope.launch { userDb.dao().clearAllPnrs() }
            },
            onDismiss = { showSettings = false }
        )
    }

    if (showAbout) {
        AlertDialog(
            onDismissRequest = { showAbout = false },
            title = { Text(stringResource(R.string.app_name)) },
            text = {
                Text(
                    text = "${stringResource(R.string.disclaimer)}\n\n${stringResource(R.string.attribution_opencellid)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(onClick = { showAbout = false }) {
                    Text(stringResource(R.string.done))
                }
            }
        )
    }
}
