package com.macbernardsoft.handled

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.macbernardsoft.handled.data.ExtractionLogExporter
import com.macbernardsoft.handled.data.HandledDatabase
import com.macbernardsoft.handled.data.HandledSettingsStore
import com.macbernardsoft.handled.data.OnboardingPreferences
import com.macbernardsoft.handled.data.ScheduledEntryEntity
import com.macbernardsoft.handled.extract.PrecisionAnalytics
import com.macbernardsoft.handled.schedule.ScheduleCoordinator
import com.macbernardsoft.handled.ui.components.EntryTimePickerDialog
import com.macbernardsoft.handled.ui.components.QuickCaptureDialog
import com.macbernardsoft.handled.ui.debug.DebugSignalsScreen
import com.macbernardsoft.handled.ui.diagnostics.DiagnosticsScreen
import com.macbernardsoft.handled.ui.main.MainScreen
import com.macbernardsoft.handled.ui.onboarding.OnboardingScreen
import com.macbernardsoft.handled.ui.tabs.PrecisionSummaryCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun MainNavigation(
    pendingEditEntryId: Long? = null,
    onClearPendingEdit: () -> Unit = {},
    openQuickCapture: Boolean = false,
    onClearQuickCapture: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember(context) { HandledDatabase.getInstance(context) }
    val settingsStore = remember(context) { HandledSettingsStore(context) }
    val settings by settingsStore.settings.collectAsStateWithLifecycle()

    val initialKey = remember(context) {
        if (OnboardingPreferences(context).isOnboardingCompleted()) Main else Onboarding
    }
    val backStack = rememberNavBackStack(initialKey)
    var entryBeingEdited by remember { mutableStateOf<ScheduledEntryEntity?>(null) }
    var showQuickCaptureDialog by remember { mutableStateOf(false) }
    var lastExportStatus by remember { mutableStateOf<String?>(null) }

    val weeklyCutoff = remember { System.currentTimeMillis() - PrecisionAnalytics.SEVEN_DAYS_MS }
    val weeklyLogs by remember(db, weeklyCutoff) { db.extractionLogDao().observeSince(weeklyCutoff) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val weeklySummary = remember(weeklyLogs, settings) {
        PrecisionAnalytics.computeWeeklySummary(
            logs = weeklyLogs,
            currentSettings = settings,
        )
    }

    LaunchedEffect(pendingEditEntryId) {
        if (pendingEditEntryId != null && pendingEditEntryId > 0L) {
            entryBeingEdited = withContext(Dispatchers.IO) {
                db.scheduledEntryDao().getById(pendingEditEntryId)
            }
        }
    }

    LaunchedEffect(openQuickCapture) {
        if (openQuickCapture) {
            showQuickCaptureDialog = true
        }
    }

    NavDisplay(
        backStack = backStack,
        onBack = {
            if (backStack.size > 1) {
                backStack.removeLastOrNull()
            }
        },
        entryProvider = entryProvider {
            entry<Onboarding> {
                OnboardingScreen(
                    onFinished = {
                        backStack.clear()
                        backStack.add(Main)
                    },
                )
            }
            entry<Main> {
                MainScreen(
                    onItemClick = { navKey ->
                        if (backStack.lastOrNull() != navKey) {
                            backStack.add(navKey)
                        }
                    },
                    historyHeaderContent = {
                        PrecisionSummaryCard(
                            summary = weeklySummary,
                            lastExportStatus = lastExportStatus,
                            onExportJsonl = {
                                scope.launch {
                                    val result = withContext(Dispatchers.IO) {
                                        val allLogs = db.extractionLogDao().getAll()
                                        ExtractionLogExporter.exportToDownloads(context, allLogs)
                                    }
                                    lastExportStatus = if (result.success) {
                                        "Exported ${result.recordCount} row(s) to ${result.displayLocation}"
                                    } else {
                                        "Export failed: ${result.errorMessage}"
                                    }
                                }
                            },
                            onOpenQuickCapture = { showQuickCaptureDialog = true },
                        )
                    },
                )
            }
            entry<Diagnostics> {
                DiagnosticsScreen(
                    onBack = {
                        if (backStack.size > 1) {
                            backStack.removeLastOrNull()
                        }
                    },
                    onRestartOnboarding = {
                        backStack.clear()
                        backStack.add(Onboarding)
                    },
                )
            }
            entry<DebugSignals> {
                DebugSignalsScreen(
                    onBack = {
                        if (backStack.size > 1) {
                            backStack.removeLastOrNull()
                        }
                    },
                )
            }
        },
    )

    val editing = entryBeingEdited
    if (editing != null) {
        EntryTimePickerDialog(
            entry = editing,
            onDismiss = {
                entryBeingEdited = null
                onClearPendingEdit()
            },
            onConfirmNewTime = { newMillis ->
                entryBeingEdited = null
                onClearPendingEdit()
                scope.launch(Dispatchers.IO) {
                    ScheduleCoordinator(context, database = db).rescheduleAndConfirm(editing.id, newMillis)
                }
            },
        )
    }

    if (showQuickCaptureDialog) {
        QuickCaptureDialog(
            onDismiss = {
                showQuickCaptureDialog = false
                onClearQuickCapture()
            },
            onSave = { title, person, scheduledForMillis, linkedSignal ->
                showQuickCaptureDialog = false
                onClearQuickCapture()
                scope.launch(Dispatchers.IO) {
                    ScheduleCoordinator(context, database = db).addManualQuickCapture(
                        title = title,
                        person = person,
                        scheduledForMillis = scheduledForMillis,
                        linkedSignal = linkedSignal,
                    )
                }
            },
        )
    }
}
