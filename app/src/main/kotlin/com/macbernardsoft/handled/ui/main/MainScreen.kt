package com.macbernardsoft.handled.ui.main

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import com.macbernardsoft.handled.DebugSignals
import com.macbernardsoft.handled.Diagnostics
import com.macbernardsoft.handled.data.AllowedPackageEntity
import com.macbernardsoft.handled.data.DefaultDataRepository
import com.macbernardsoft.handled.data.ExtractionLogEntity
import com.macbernardsoft.handled.data.HandledDatabase
import com.macbernardsoft.handled.data.HandledSettingsStore
import com.macbernardsoft.handled.data.OnboardingPreferences
import com.macbernardsoft.handled.data.ScheduledEntryEntity
import com.macbernardsoft.handled.extract.PrecisionAnalytics
import com.macbernardsoft.handled.schedule.DailyBriefingScheduler
import com.macbernardsoft.handled.schedule.ScheduleCoordinator
import com.macbernardsoft.handled.signals.HandledPermissionInspector
import com.macbernardsoft.handled.ui.components.EchoFluidOrbBackdrop
import com.macbernardsoft.handled.ui.components.EntryTimePickerDialog
import com.macbernardsoft.handled.ui.components.GooeyBottomNavBar
import com.macbernardsoft.handled.ui.components.GooeyNavTab
import com.macbernardsoft.handled.ui.theme.CoddyRoundFontFamily
import com.macbernardsoft.handled.ui.theme.EchoCoral
import com.macbernardsoft.handled.ui.theme.EchoGlassBottomShade
import com.macbernardsoft.handled.ui.theme.EchoGlassFill
import com.macbernardsoft.handled.ui.theme.EchoGlassMidSheen
import com.macbernardsoft.handled.ui.theme.EchoGlassRim
import com.macbernardsoft.handled.ui.theme.EchoGlassTopSheen
import com.macbernardsoft.handled.ui.theme.EchoInk
import com.macbernardsoft.handled.ui.theme.EchoLime
import com.macbernardsoft.handled.ui.theme.EchoLimeDim
import com.macbernardsoft.handled.ui.theme.EchoPaper
import com.macbernardsoft.handled.ui.tabs.HistoryTab
import com.macbernardsoft.handled.ui.tabs.HomeTab
import com.macbernardsoft.handled.ui.tabs.ReviewTab
import com.macbernardsoft.handled.ui.tabs.SettingsTab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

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

    val weeklyCutoff = remember { System.currentTimeMillis() - PrecisionAnalytics.SEVEN_DAYS_MS }
    val weeklyCaughtCount = remember(extractionLogs, weeklyCutoff) {
        extractionLogs.count {
            it.createdAt >= weeklyCutoff &&
                it.outcome in setOf(
                    ExtractionLogEntity.OUTCOME_CONFIRMED,
                    ExtractionLogEntity.OUTCOME_COMPLETED,
                    ExtractionLogEntity.OUTCOME_PROVISIONAL,
                )
        }
    }
    val logByEntryId = remember(extractionLogs) {
        extractionLogs.mapNotNull { log ->
            log.scheduledEntryId?.let { id -> id to log }
        }.toMap()
    }
    val enabledAppCount = remember(allowedPackages) { allowedPackages.count { it.enabled } }

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var entryBeingRescheduled by remember { mutableStateOf<ScheduledEntryEntity?>(null) }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    when (val state = uiState) {
        MainScreenUiState.Loading -> {
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .background(EchoInk),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = EchoLime)
            }
        }
        is MainScreenUiState.Error -> {
            Text("Error loading data: ${state.throwable.message}")
        }
        is MainScreenUiState.Success -> {
            val navTabs = listOf(
                GooeyNavTab("Home"),
                GooeyNavTab("Review", badgeCount = provisionalEntries.size),
                GooeyNavTab("History"),
                GooeyNavTab("Settings"),
            )

            Box(
                modifier = modifier
                    .fillMaxSize()
                    .background(EchoInk),
            ) {
                // Ambient drifting fluid lime orb behind top chrome (echo)
                EchoFluidOrbBackdrop(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp)
                        .align(Alignment.TopEnd),
                )

                Scaffold(
                    containerColor = Color.Transparent,
                    topBar = {
                        FloatingGlassTopBar(
                            title = if (selectedTab == 0) "handled" else navTabs[selectedTab].label.lowercase(),
                            isDegraded = snapshot.isDegraded,
                            missingCount = snapshot.missingCount,
                            onStatusClick = { onItemClick(Diagnostics) },
                        )
                    },
                    bottomBar = {
                        Box(modifier = Modifier.navigationBarsPadding()) {
                            GooeyBottomNavBar(
                                tabs = navTabs,
                                selectedIndex = selectedTab,
                                onSelect = { selectedTab = it },
                            )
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
                                weeklyCaughtCount = weeklyCaughtCount,
                                enabledAppCount = enabledAppCount,
                                logByEntryId = logByEntryId,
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
                                logByEntryId = logByEntryId,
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

@Composable
private fun FloatingGlassTopBar(
    title: String,
    isDegraded: Boolean,
    missingCount: Int,
    onStatusClick: () -> Unit,
) {
    val shape = RoundedCornerShape(999.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(EchoGlassFill)
                .background(
                    Brush.verticalGradient(
                        listOf(EchoGlassTopSheen, EchoGlassMidSheen, EchoGlassBottomShade),
                    ),
                )
                .border(1.dp, EchoGlassRim, shape)
                .padding(horizontal = 18.dp, vertical = 11.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                fontFamily = CoddyRoundFontFamily,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 20.sp,
                letterSpacing = 0.4.sp,
                color = EchoLime,
            )

            Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (isDegraded) EchoCoral.copy(alpha = 0.18f) else EchoLimeDim,
                border = BorderStroke(
                    1.dp,
                    if (isDegraded) EchoCoral.copy(alpha = 0.55f) else EchoLime.copy(alpha = 0.35f),
                ),
                modifier = Modifier.clickable(onClick = onStatusClick),
            ) {
                Text(
                    text = if (isDegraded) "degraded ($missingCount)" else "offline · ready",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isDegraded) EchoCoral else EchoPaper,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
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
