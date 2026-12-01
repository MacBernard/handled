package com.macbernardsoft.handled.ui.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import com.macbernardsoft.handled.DebugSignals
import com.macbernardsoft.handled.Diagnostics
import com.macbernardsoft.handled.R
import com.macbernardsoft.handled.data.AllowedPackageEntity
import com.macbernardsoft.handled.data.DefaultDataRepository
import com.macbernardsoft.handled.data.HandledDatabase
import com.macbernardsoft.handled.data.HandledSettingsStore
import com.macbernardsoft.handled.data.OnboardingPreferences
import com.macbernardsoft.handled.data.ScheduledEntryEntity
import com.macbernardsoft.handled.schedule.DailyBriefingScheduler
import com.macbernardsoft.handled.schedule.ScheduleCoordinator
import com.macbernardsoft.handled.signals.HandledPermissionInspector
import com.macbernardsoft.handled.ui.components.EntryTimePickerDialog
import com.macbernardsoft.handled.ui.tabs.HistoryTab
import com.macbernardsoft.handled.ui.tabs.HomeTab
import com.macbernardsoft.handled.ui.tabs.ReviewTab
import com.macbernardsoft.handled.ui.tabs.SettingsTab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    onItemClick: (NavKey) -> Unit,
    modifier: Modifier = Modifier,
    historyHeaderContent: @Composable (() -> Unit)? = null,
    viewModel: MainScreenViewModel = viewModel { MainScreenViewModel(DefaultDataRepository()) },
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember(context) { HandledDatabase.getInstance(context) }
    val settingsStore = remember(context) { HandledSettingsStore(context) }
    val onboardingPrefs = remember(context) { OnboardingPreferences(context) }
    val coordinator = remember(context, db) { ScheduleCoordinator(context, database = db) }

    var snapshot by remember {
        mutableStateOf(
            HandledPermissionInspector.inspect(context, onboardingPrefs.getSkippedPermissions()),
        )
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        snapshot = HandledPermissionInspector.inspect(context, onboardingPrefs.getSkippedPermissions())
    }

    val confirmedEntries by remember(db) { db.scheduledEntryDao().observeConfirmed() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val provisionalEntries by remember(db) { db.scheduledEntryDao().observeProvisional() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val extractionLogs by remember(db) { db.extractionLogDao().observeLatest(200) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val allowedPackages by remember(db) { db.allowedPackageDao().observeAll() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val settings by settingsStore.settings.collectAsStateWithLifecycle()

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var entryBeingRescheduled by remember { mutableStateOf<ScheduledEntryEntity?>(null) }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    when (val state = uiState) {
        MainScreenUiState.Loading -> {
            Box(
                modifier = modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
        }
        is MainScreenUiState.Error -> {
            Text("Error loading data: ${state.throwable.message}")
        }
        is MainScreenUiState.Success -> {
            val tabTitles = listOf("Home", "Review", "History", "Settings")

            Scaffold(
                modifier = modifier.fillMaxSize(),
                topBar = {
                    CenterAlignedTopAppBar(
                        title = {
                            Text(
                                text = if (selectedTab == 0) stringResource(R.string.app_name) else tabTitles[selectedTab],
                                fontWeight = FontWeight.SemiBold,
                            )
                        },
                        actions = {
                            TextButton(onClick = { onItemClick(Diagnostics) }) {
                                Text(if (snapshot.isDegraded) "Degraded" else "Status")
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            titleContentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                    )
                },
                bottomBar = {
                    NavigationBar {
                        tabTitles.forEachIndexed { index, label ->
                            NavigationBarItem(
                                selected = selectedTab == index,
                                onClick = { selectedTab = index },
                                icon = {
                                    if (index == 1 && provisionalEntries.isNotEmpty()) {
                                        BadgedBox(
                                            badge = { Badge { Text("${provisionalEntries.size}") } },
                                        ) {
                                            Text(
                                                text = "?",
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                    } else {
                                        val symbol = when (index) {
                                            0 -> "●"
                                            1 -> "?"
                                            2 -> "≡"
                                            else -> "⚙"
                                        }
                                        Text(
                                            text = symbol,
                                            style = MaterialTheme.typography.titleMedium,
                                        )
                                    }
                                },
                                label = { Text(label) },
                            )
                        }
                    }
                },
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    when (selectedTab) {
                        0 -> HomeTab(
                            confirmedEntries = confirmedEntries,
                            provisionalCount = provisionalEntries.size,
                            isDegraded = snapshot.isDegraded,
                            missingPermissionsCount = snapshot.missingCount,
                            onOpenDiagnostics = { onItemClick(Diagnostics) },
                            onOpenReviewTab = { selectedTab = 1 },
                            onMarkDone = { entry ->
                                scope.launch(Dispatchers.IO) { coordinator.markDone(entry.id) }
                            },
                            onChangeTime = { entry -> entryBeingRescheduled = entry },
                            onDismiss = { entry ->
                                scope.launch(Dispatchers.IO) { coordinator.dismissAndVeto(entry.id) }
                            },
                        )
                        1 -> ReviewTab(
                            provisionalEntries = provisionalEntries,
                            onConfirm = { entry ->
                                scope.launch(Dispatchers.IO) { coordinator.confirmEntry(entry.id) }
                            },
                            onChangeTime = { entry -> entryBeingRescheduled = entry },
                            onDismissVeto = { entry ->
                                scope.launch(Dispatchers.IO) { coordinator.dismissAndVeto(entry.id) }
                            },
                        )
                        2 -> HistoryTab(
                            logs = extractionLogs,
                            headerContent = historyHeaderContent,
                        )
                        else -> SettingsTab(
                            settings = settings,
                            allowedPackages = allowedPackages,
                            onProvisionalThresholdChange = { settingsStore.setProvisionalThreshold(it) },
                            onAutoConfirmThresholdChange = { settingsStore.setAutoConfirmThreshold(it) },
                            onAskBeforeSchedulingChange = { settingsStore.setAskBeforeScheduling(it) },
                            onUseOnDeviceModelChange = { settingsStore.setUseOnDeviceModel(it) },
                            onTogglePackage = { pkg, enabled ->
                                scope.launch(Dispatchers.IO) {
                                    db.allowedPackageDao().setEnabled(pkg, enabled)
                                }
                            },
                            onAddPackage = { pkg, label ->
                                scope.launch(Dispatchers.IO) {
                                    db.allowedPackageDao().upsert(
                                        AllowedPackageEntity(
                                            packageName = pkg,
                                            label = label,
                                            enabled = true,
                                        ),
                                    )
                                }
                            },
                            onOpenDiagnostics = { onItemClick(Diagnostics) },
                            onOpenDebugSignals = { onItemClick(DebugSignals) },
                            onTriggerBriefingNow = { DailyBriefingScheduler.triggerNow(context) },
                        )
                    }
                }
            }

            val editing = entryBeingRescheduled
            if (editing != null) {
                EntryTimePickerDialog(
                    entry = editing,
                    onDismiss = { entryBeingRescheduled = null },
                    onConfirmNewTime = { newMillis ->
                        entryBeingRescheduled = null
                        scope.launch(Dispatchers.IO) {
                            coordinator.rescheduleAndConfirm(editing.id, newMillis)
                        }
                    },
                )
            }
        }
    }
}

/**
 * Lightweight preview/test overload retained for instrumented test compatibility.
 */
@Composable
internal fun MainScreen(data: List<String>, modifier: Modifier = Modifier) {
    Column(modifier = modifier.padding(16.dp)) {
        data.forEach { Greeting(it) }
    }
}

@Composable
fun Greeting(name: String, modifier: Modifier = Modifier) {
    Text(
        text = "Hello $name!",
        modifier = modifier.padding(horizontal = 4.dp, vertical = 4.dp),
        style = MaterialTheme.typography.bodyLarge,
    )
}
