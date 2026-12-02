package com.macbernardsoft.handled

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.macbernardsoft.handled.comm.DraftChannel
import com.macbernardsoft.handled.comm.DraftLogRecorder
import com.macbernardsoft.handled.comm.DraftOutcome
import com.macbernardsoft.handled.comm.OutboundDraftSeed
import com.macbernardsoft.handled.comm.OutboundIntentLauncher
import com.macbernardsoft.handled.data.ExpenseEntity
import com.macbernardsoft.handled.data.ExtractionLogExporter
import com.macbernardsoft.handled.data.HandledDatabase
import com.macbernardsoft.handled.data.HandledSettingsStore
import com.macbernardsoft.handled.data.OnboardingPreferences
import com.macbernardsoft.handled.data.ScheduledEntryEntity
import com.macbernardsoft.handled.data.TravelItineraryEntity
import com.macbernardsoft.handled.extract.PrecisionAnalytics
import com.macbernardsoft.handled.records.VaultStorageManager
import com.macbernardsoft.handled.schedule.ConflictAdvice
import com.macbernardsoft.handled.schedule.ConflictOption
import com.macbernardsoft.handled.schedule.HandledNotifier
import com.macbernardsoft.handled.schedule.LockScreenTodayNotifier
import com.macbernardsoft.handled.schedule.ScheduleCoordinator
import com.macbernardsoft.handled.travel.TravelBookingLauncher
import com.macbernardsoft.handled.travel.TravelCoordinator
import com.macbernardsoft.handled.travel.TravelExtractor
import com.macbernardsoft.handled.ui.components.CommunicationDraftSheet
import com.macbernardsoft.handled.ui.components.ConflictResolutionSheet
import com.macbernardsoft.handled.ui.components.EntryTimePickerDialog
import com.macbernardsoft.handled.ui.components.QuickCaptureDialog
import com.macbernardsoft.handled.ui.components.TravelLogisticsSheet
import com.macbernardsoft.handled.ui.components.TravelSheetTab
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
    pendingConflictEntryId: Long? = null,
    onClearPendingConflict: () -> Unit = {},
    pendingDetailEntryId: Long? = null,
    onClearPendingDetail: () -> Unit = {},
    pendingConfirmProvisionalEntryId: Long? = null,
    onClearPendingConfirmProvisional: () -> Unit = {},
    openQuickCapture: Boolean = false,
    onClearQuickCapture: () -> Unit = {},
    openRecordsDigest: Boolean = false,
    onClearOpenRecordsDigest: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember(context) { HandledDatabase.getInstance(context) }
    val settingsStore = remember(context) { HandledSettingsStore(context) }
    val coordinator = remember(context, db) { ScheduleCoordinator(context, database = db) }
    val travelCoordinator = remember(context, db) { TravelCoordinator(context, database = db) }
    val vaultManager = remember(context) { VaultStorageManager(context) }
    val settings by settingsStore.settings.collectAsStateWithLifecycle()

    val initialKey = remember(context) {
        if (OnboardingPreferences(context).isOnboardingCompleted()) Main else Onboarding
    }
    val backStack = rememberNavBackStack(initialKey)
    var entryBeingEdited by remember { mutableStateOf<ScheduledEntryEntity?>(null) }
    var activeConflict by remember { mutableStateOf<Pair<ScheduledEntryEntity, ConflictAdvice>?>(null) }
    var activeDraftSeed by remember { mutableStateOf<OutboundDraftSeed?>(null) }
    var activeTravelSheet by remember { mutableStateOf<Pair<TravelItineraryEntity, TravelSheetTab>?>(null) }
    var entryDetail by remember { mutableStateOf<ScheduledEntryEntity?>(null) }
    var provisionalConfirmEntry by remember { mutableStateOf<ScheduledEntryEntity?>(null) }
    var showQuickCaptureDialog by remember { mutableStateOf(false) }
    var quickCaptureReceiptMode by remember { mutableStateOf(false) }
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

    fun launchConflictSheet(entry: ScheduledEntryEntity, cantMakeIt: Boolean) {
        scope.launch {
            val advice = withContext(Dispatchers.IO) {
                coordinator.evaluateConflictAdvice(entry, userSignaledCantMakeIt = cantMakeIt)
            }
            activeConflict = entry to advice
        }
    }

    LaunchedEffect(pendingEditEntryId) {
        if (pendingEditEntryId != null && pendingEditEntryId > 0L) {
            entryBeingEdited = withContext(Dispatchers.IO) {
                db.scheduledEntryDao().getById(pendingEditEntryId)
            }
        }
    }

    LaunchedEffect(pendingConflictEntryId) {
        if (pendingConflictEntryId != null && pendingConflictEntryId > 0L) {
            val entry = withContext(Dispatchers.IO) {
                db.scheduledEntryDao().getById(pendingConflictEntryId)
            }
            if (entry != null) {
                launchConflictSheet(entry, cantMakeIt = !entry.hasConflict)
            }
            onClearPendingConflict()
        }
    }

    LaunchedEffect(pendingDetailEntryId) {
        if (pendingDetailEntryId != null && pendingDetailEntryId > 0L) {
            entryDetail = withContext(Dispatchers.IO) {
                db.scheduledEntryDao().getById(pendingDetailEntryId)
            }
            onClearPendingDetail()
        }
    }

    LaunchedEffect(pendingConfirmProvisionalEntryId) {
        if (pendingConfirmProvisionalEntryId != null && pendingConfirmProvisionalEntryId > 0L) {
            provisionalConfirmEntry = withContext(Dispatchers.IO) {
                db.scheduledEntryDao().getById(pendingConfirmProvisionalEntryId)
            }
            onClearPendingConfirmProvisional()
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
                        scope.launch(Dispatchers.IO) { LockScreenTodayNotifier.refresh(context) }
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
                    onOpenConflictSheet = { entry ->
                        launchConflictSheet(entry, cantMakeIt = true)
                    },
                    onOpenDraftSheet = { seed ->
                        activeDraftSeed = seed
                    },
                    onOpenTravelSheet = { item, rawText, tab ->
                        scope.launch {
                            val itin = item.travelItinerary ?: withContext(Dispatchers.IO) {
                                travelCoordinator.getOrBuildItinerary(
                                    linkedActivityId = item.scheduledEntry?.id,
                                    title = item.title,
                                    location = item.location,
                                    rawSignalText = rawText,
                                    startMillis = item.startMillis,
                                )
                            }
                            activeTravelSheet = itin to tab
                        }
                    },
                    onBookTravel = { item, rawText ->
                        val existing = item.travelItinerary
                        if (existing != null) {
                            TravelBookingLauncher.openExternalBookingSite(
                                context = context,
                                origin = existing.origin,
                                destination = existing.destination,
                                departMillis = existing.departureMillis,
                                isFlight = existing.isFlight,
                            )
                        } else {
                            val draft = TravelExtractor.extractItineraryDraft(
                                title = item.title,
                                location = item.location,
                                rawSignalText = rawText,
                                startMillis = item.startMillis,
                            )
                            TravelBookingLauncher.openExternalBookingSite(
                                context = context,
                                origin = draft.origin,
                                destination = draft.destination,
                                departMillis = draft.departureMillis,
                                isFlight = draft.isFlight,
                            )
                        }
                    },
                    onOpenReceiptQuickCapture = {
                        quickCaptureReceiptMode = true
                        showQuickCaptureDialog = true
                    },
                    openRecordsDigest = openRecordsDigest,
                    onClearOpenRecordsDigest = onClearOpenRecordsDigest,
                    onToggleLockScreenPlan = { enabled ->
                        scope.launch(Dispatchers.IO) {
                            if (enabled) {
                                LockScreenTodayNotifier.refresh(context)
                            } else {
                                LockScreenTodayNotifier.dismiss(context)
                            }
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
                            onOpenQuickCapture = {
                                quickCaptureReceiptMode = false
                                showQuickCaptureDialog = true
                            },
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
                    coordinator.rescheduleAndConfirm(editing.id, newMillis)
                }
            },
        )
    }

    val conflictPair = activeConflict
    if (conflictPair != null) {
        val (entry, advice) = conflictPair
        ConflictResolutionSheet(
            entry = entry,
            advice = advice,
            onDismissSheet = { activeConflict = null },
            onKeepAsIs = {
                activeConflict = null
                scope.launch(Dispatchers.IO) {
                    coordinator.resolveConflictChoice(
                        entry = entry,
                        chosenOption = ConflictOption.KEEP_AS_IS,
                        aiRecommendation = advice.recommendedOption,
                    )
                }
            },
            onReschedule = { newMillis ->
                activeConflict = null
                scope.launch(Dispatchers.IO) {
                    coordinator.resolveConflictChoice(
                        entry = entry,
                        chosenOption = ConflictOption.RESCHEDULE,
                        aiRecommendation = advice.recommendedOption,
                        newStartMillis = newMillis,
                    )
                }
            },
            onCancelEntry = { _ ->
                activeConflict = null
                scope.launch(Dispatchers.IO) {
                    coordinator.resolveConflictChoice(
                        entry = entry,
                        chosenOption = ConflictOption.CANCEL,
                        aiRecommendation = advice.recommendedOption,
                    )
                }
            },
            onSnoozeIgnore = {
                activeConflict = null
                scope.launch(Dispatchers.IO) {
                    coordinator.resolveConflictChoice(
                        entry = entry,
                        chosenOption = ConflictOption.SNOOZE_IGNORE,
                        aiRecommendation = advice.recommendedOption,
                    )
                }
            },
        )
    }

    val confirmProvisional = provisionalConfirmEntry
    if (confirmProvisional != null) {
        AlertDialog(
            onDismissRequest = { provisionalConfirmEntry = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text("Confirm: ${confirmProvisional.title}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "${confirmProvisional.person} · ${HandledNotifier.formatHumanTime(confirmProvisional.scheduledFor)}",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Confirm to schedule reminders, Change to pick another time, or Dismiss to veto.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(
                        onClick = {
                            provisionalConfirmEntry = null
                            entryBeingEdited = confirmProvisional
                        },
                    ) {
                        Text("Change time")
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        provisionalConfirmEntry = null
                        scope.launch(Dispatchers.IO) { coordinator.confirmEntry(confirmProvisional.id) }
                    },
                ) {
                    Text("Yes, schedule")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        provisionalConfirmEntry = null
                        scope.launch(Dispatchers.IO) { coordinator.dismissAndVeto(confirmProvisional.id) }
                    },
                ) {
                    Text("Dismiss")
                }
            },
        )
    }

    val detail = entryDetail
    if (detail != null) {
        AlertDialog(
            onDismissRequest = { entryDetail = null },
            title = { Text(detail.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = HandledNotifier.formatHumanTime(detail.scheduledFor),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (!detail.location.isNullOrBlank()) {
                        Text(
                            text = "Location: ${detail.location}",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    Text(
                        text = "Status: ${detail.status.lowercase()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(
                        onClick = {
                            entryDetail = null
                            activeDraftSeed = OutboundDraftSeed(
                                activityId = detail.id,
                                activityTitle = detail.title,
                                person = detail.person,
                                startMillis = detail.scheduledFor,
                                location = detail.location,
                                defaultChannel = DraftChannel.REPLY,
                            )
                        },
                    ) {
                        Text("Draft / Reply to ${detail.person.ifBlank { "contact" }}")
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        entryDetail = null
                        scope.launch(Dispatchers.IO) { coordinator.markDone(detail.id) }
                    },
                ) {
                    Text("Mark done")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        entryDetail = null
                        launchConflictSheet(detail, cantMakeIt = true)
                    },
                ) {
                    Text("Can't make it")
                }
            },
        )
    }

    val draftSeed = activeDraftSeed
    if (draftSeed != null) {
        CommunicationDraftSheet(
            seed = draftSeed,
            onDismissWithoutLogging = { activeDraftSeed = null },
            onHandOffAndLog = { channel, recipient, subject, body, outcome ->
                activeDraftSeed = null
                OutboundIntentLauncher.launch(
                    context = context,
                    channel = channel,
                    recipient = recipient,
                    subject = subject,
                    body = body,
                    sourcePackage = draftSeed.sourcePackage,
                )
                scope.launch(Dispatchers.IO) {
                    DraftLogRecorder.record(
                        database = db,
                        seed = draftSeed,
                        channel = channel,
                        finalRecipient = recipient,
                        finalBody = body,
                        outcome = outcome,
                    )
                }
            },
            onDiscardAndLog = { channel, recipient, body ->
                activeDraftSeed = null
                scope.launch(Dispatchers.IO) {
                    DraftLogRecorder.record(
                        database = db,
                        seed = draftSeed,
                        channel = channel,
                        finalRecipient = recipient,
                        finalBody = body,
                        outcome = DraftOutcome.DISCARDED,
                    )
                }
            },
        )
    }

    val travelState = activeTravelSheet
    if (travelState != null) {
        val (itin, initialTab) = travelState
        val liveLegs by remember(db, itin.id) { db.travelDao().observeLegs(itin.id) }
            .collectAsStateWithLifecycle(initialValue = emptyList())
        val liveChecklist by remember(db, itin.id) { db.travelDao().observeChecklist(itin.id) }
            .collectAsStateWithLifecycle(initialValue = emptyList())
        val allItineraries by remember(db) { db.travelDao().observeItineraries() }
            .collectAsStateWithLifecycle(initialValue = listOf(itin))
        val liveItin = allItineraries.firstOrNull { it.id == itin.id } ?: itin

        TravelLogisticsSheet(
            itinerary = liveItin,
            legs = liveLegs,
            checklist = liveChecklist,
            initialTab = initialTab,
            hasLinkedEntryForF1Reschedule = liveItin.linkedActivityId != null,
            onDismiss = { activeTravelSheet = null },
            onSaveDetails = { origin, destination, isFlight ->
                scope.launch(Dispatchers.IO) {
                    travelCoordinator.updateItineraryDetails(
                        itineraryId = liveItin.id,
                        origin = origin,
                        destination = destination,
                        departureMillis = liveItin.departureMillis,
                        returnMillis = liveItin.returnMillis,
                        isFlight = isFlight,
                    )
                }
            },
            onToggleHolds = { enable ->
                scope.launch(Dispatchers.IO) {
                    travelCoordinator.toggleTravelHolds(liveItin.id, enable)
                }
            },
            onToggleChecklistItem = { itemId, checked ->
                scope.launch(Dispatchers.IO) {
                    db.travelDao().setChecklistChecked(itemId, checked)
                }
            },
            onOpenBookingSite = {
                TravelBookingLauncher.openExternalBookingSite(
                    context = context,
                    origin = liveItin.origin,
                    destination = liveItin.destination,
                    departMillis = liveItin.departureMillis,
                    isFlight = liveItin.isFlight,
                )
            },
            onOpenF1Reschedule = {
                val linkedId = liveItin.linkedActivityId
                activeTravelSheet = null
                if (linkedId != null) {
                    scope.launch {
                        val linkedEntry = withContext(Dispatchers.IO) {
                            db.scheduledEntryDao().getById(linkedId)
                        }
                        if (linkedEntry != null) {
                            launchConflictSheet(linkedEntry, cantMakeIt = true)
                        }
                    }
                }
            },
        )
    }

    if (showQuickCaptureDialog) {
        QuickCaptureDialog(
            initialReceiptMode = quickCaptureReceiptMode,
            onDismiss = {
                showQuickCaptureDialog = false
                quickCaptureReceiptMode = false
                onClearQuickCapture()
            },
            onSave = { title, person, scheduledForMillis, linkedSignal ->
                showQuickCaptureDialog = false
                quickCaptureReceiptMode = false
                onClearQuickCapture()
                scope.launch(Dispatchers.IO) {
                    coordinator.addManualQuickCapture(
                        title = title,
                        person = person,
                        scheduledForMillis = scheduledForMillis,
                        linkedSignal = linkedSignal,
                    )
                }
            },
            onSaveReceipt = { submission ->
                showQuickCaptureDialog = false
                quickCaptureReceiptMode = false
                onClearQuickCapture()
                scope.launch(Dispatchers.IO) {
                    val vaultFileId = if (submission.saveToVault && submission.receiptImageUri != null) {
                        vaultManager.importAndEncrypt(
                            sourceUri = submission.receiptImageUri,
                            category = "Receipt",
                            fallbackName = "receipt_${submission.merchant.replace(Regex("[^a-zA-Z0-9]"), "_")}.jpg",
                        )?.id
                    } else {
                        null
                    }
                    db.expenseDao().insert(
                        ExpenseEntity(
                            merchant = submission.merchant,
                            amountCents = submission.amountCents,
                            currency = submission.currency,
                            expenseDateMillis = submission.expenseDateMillis,
                            category = submission.category,
                            rawOcrText = submission.rawOcrText,
                            receiptVaultFileId = vaultFileId,
                            notes = submission.notes.takeIf { it.isNotBlank() },
                            createdAt = System.currentTimeMillis(),
                        ),
                    )
                }
            },
        )
    }
}
