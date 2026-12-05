package com.macbernardsoft.handled.ui.main

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import com.macbernardsoft.handled.Corrections
import com.macbernardsoft.handled.DebugSignals
import com.macbernardsoft.handled.Diagnostics
import com.macbernardsoft.handled.HandledApplication
import com.macbernardsoft.handled.comm.OutboundDraftSeed
import com.macbernardsoft.handled.data.AllowedPackageEntity
import com.macbernardsoft.handled.data.DefaultDataRepository
import com.macbernardsoft.handled.data.ExtractionLogEntity
import com.macbernardsoft.handled.data.HandledDatabase
import com.macbernardsoft.handled.data.HandledSettingsStore
import com.macbernardsoft.handled.data.OnboardingPreferences
import com.macbernardsoft.handled.data.ScheduledEntryEntity
import com.macbernardsoft.handled.extract.PrecisionAnalytics
import com.macbernardsoft.handled.records.ContactDirectorySync
import com.macbernardsoft.handled.records.RecordsExporter
import com.macbernardsoft.handled.records.VaultStorageManager
import com.macbernardsoft.handled.records.WeeklyDigestAnalyzer
import com.macbernardsoft.handled.records.WeeklyDigestScheduler
import com.macbernardsoft.handled.schedule.CalendarSyncRepository
import com.macbernardsoft.handled.schedule.DailyBriefingScheduler
import com.macbernardsoft.handled.schedule.ScheduleCoordinator
import com.macbernardsoft.handled.schedule.SurfaceRefreshReceiver
import com.macbernardsoft.handled.schedule.UnifiedActivity
import com.macbernardsoft.handled.signals.HandledPermissionInspector
import com.macbernardsoft.handled.ui.components.EntryTimePickerDialog
import com.macbernardsoft.handled.ui.components.HandledBottomNavBar
import com.macbernardsoft.handled.ui.components.HandledChip
import com.macbernardsoft.handled.ui.components.HandledNavTab
import com.macbernardsoft.handled.ui.components.TravelSheetTab
import com.macbernardsoft.handled.ui.tabs.HistoryTab
import com.macbernardsoft.handled.ui.tabs.HomeTab
import com.macbernardsoft.handled.ui.tabs.RecordsTab
import com.macbernardsoft.handled.ui.tabs.ReviewTab
import com.macbernardsoft.handled.ui.tabs.SettingsTab
import com.macbernardsoft.handled.ui.theme.ConfidenceHighDot
import com.macbernardsoft.handled.ui.theme.FlagshipError
import com.macbernardsoft.handled.ui.theme.WordmarkTextStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

@Composable
fun MainScreen(
    onItemClick: (NavKey) -> Unit,
    modifier: Modifier = Modifier,
    historyHeaderContent: @Composable (() -> Unit)? = null,
    onOpenConflictSheet: (ScheduledEntryEntity) -> Unit = {},
    onOpenDraftSheet: (OutboundDraftSeed) -> Unit = {},
    onOpenTravelSheet: (item: UnifiedActivity, rawSignalText: String?, initialTab: TravelSheetTab) -> Unit = { _, _, _ -> },
    onBookTravel: (item: UnifiedActivity, rawSignalText: String?) -> Unit = { _, _ -> },
    onOpenReceiptQuickCapture: () -> Unit = {},
    openRecordsDigest: Boolean = false,
    onClearOpenRecordsDigest: () -> Unit = {},
    onToggleLockScreenPlan: (Boolean) -> Unit = {},
    viewModel: MainScreenViewModel = viewModel { MainScreenViewModel(DefaultDataRepository()) },
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember(context) { HandledDatabase.getInstance(context) }
    val settingsStore = remember(context) { HandledSettingsStore(context) }
    val onboardingPrefs = remember(context) { OnboardingPreferences(context) }
    val coordinator = remember(context, db) { ScheduleCoordinator(context, database = db) }
    val vaultManager = remember(context) { VaultStorageManager(context) }

    var snapshot by remember {
        mutableStateOf(
            HandledPermissionInspector.inspect(context, onboardingPrefs.getSkippedPermissions()),
        )
    }

    val calendarPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        snapshot = HandledPermissionInspector.inspect(context, onboardingPrefs.getSkippedPermissions())
        if (granted) {
            val app = context.applicationContext as? HandledApplication
            app?.calendarObserver?.registerIfPermitted()
            scope.launch(Dispatchers.IO) {
                CalendarSyncRepository.syncReadOnly(context)
                SurfaceRefreshReceiver.sendBroadcast(context)
            }
        }
    }

    val hasCalendarPermission = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.READ_CALENDAR,
    ) == PackageManager.PERMISSION_GRANTED

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        snapshot = HandledPermissionInspector.inspect(context, onboardingPrefs.getSkippedPermissions())
        val app = context.applicationContext as? HandledApplication
        app?.calendarObserver?.registerIfPermitted()
        app?.smsInboxObserver?.syncRegistration()
        scope.launch(Dispatchers.IO) {
            ContactDirectorySync.backfillFromSignals(db)
            CalendarSyncRepository.syncReadOnly(context)
            SurfaceRefreshReceiver.sendBroadcast(context)
        }
    }

    val startOfToday = remember {
        LocalDate.now(ZoneId.systemDefault())
            .atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
    }
    val confirmedEntries by remember(db) { db.scheduledEntryDao().observeConfirmed() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val calendarEvents by remember(db, startOfToday) { db.calendarEventDao().observeFrom(startOfToday) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val travelItineraries by remember(db) { db.travelDao().observeItineraries() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val provisionalEntries by remember(db) { db.scheduledEntryDao().observeProvisional() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val extractionLogs by remember(db) { db.extractionLogDao().observeLatest(200) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val recentSignals by remember(db) { db.capturedSignalDao().observeLatest(200) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val expenses by remember(db) { db.expenseDao().observeAll() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val vaultFiles by remember(db) { db.vaultFileDao().observeAll() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val contacts by remember(db) { db.contactDao().observeAll() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val allowedPackages by remember(db) { db.allowedPackageDao().observeAll() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val emailAccounts by remember(db) { db.emailDao().observeAccounts() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val awaitingReplyEmails by remember(db) { db.emailDao().observeAwaitingReply() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val emailAccountsById = remember(emailAccounts) { emailAccounts.associateBy { it.id } }
    val gatekeeperStore = remember(context) { com.macbernardsoft.handled.schedule.AttentionGatekeeperStore(context) }
    val gatekeeperRules by gatekeeperStore.rules.collectAsStateWithLifecycle()
    val dailyLedger = remember(extractionLogs) {
        PrecisionAnalytics.buildDailyAuditLedger(extractionLogs)
    }
    val settings by settingsStore.settings.collectAsStateWithLifecycle()

    val weeklyDigest = remember(confirmedEntries, provisionalEntries, extractionLogs, recentSignals) {
        WeeklyDigestAnalyzer.buildDigest(
            scheduledEntries = confirmedEntries + provisionalEntries,
            extractionLogs = extractionLogs,
            recentSignals = recentSignals,
        )
    }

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
    var recordsSubSection by rememberSaveable { mutableIntStateOf(0) }
    var entryBeingRescheduled by remember { mutableStateOf<ScheduledEntryEntity?>(null) }
    var lastExpenseExportStatus by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(openRecordsDigest) {
        if (openRecordsDigest) {
            selectedTab = 2
            recordsSubSection = 0
            onClearOpenRecordsDigest()
        }
    }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    when (val state = uiState) {
        MainScreenUiState.Loading -> {
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        }
        is MainScreenUiState.Error -> {
            Text("Error loading data: ${state.throwable.message}")
        }
        is MainScreenUiState.Success -> {
            val navTabs = listOf(
                HandledNavTab("Home"),
                HandledNavTab("Review", badgeCount = provisionalEntries.size),
                HandledNavTab("Records", badgeCount = weeklyDigest.billFlags.size + weeklyDigest.unsentDrafts.size),
                HandledNavTab("History"),
                HandledNavTab("Settings"),
            )

            Scaffold(
                modifier = modifier.fillMaxSize(),
                containerColor = MaterialTheme.colorScheme.background,
                topBar = {
                    FlagshipTopBar(
                        selectedTab = selectedTab,
                        tabLabel = navTabs[selectedTab].label,
                        isDegraded = snapshot.isDegraded,
                        missingCount = snapshot.missingCount,
                        enabledAppCount = enabledAppCount,
                        onStatusClick = { onItemClick(Diagnostics) },
                    )
                },
                bottomBar = {
                    Box(modifier = Modifier.navigationBarsPadding()) {
                        HandledBottomNavBar(
                            tabs = navTabs,
                            selectedIndex = selectedTab,
                            onSelect = { selectedTab = it },
                        )
                    }
                },
            ) { innerPadding ->
                Crossfade(
                    targetState = selectedTab,
                    animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    label = "tab_crossfade",
                ) { tab ->
                    when (tab) {
                        0 -> HomeTab(
                            confirmedEntries = confirmedEntries,
                            calendarEvents = calendarEvents,
                            travelItineraries = travelItineraries,
                            recentSignals = recentSignals,
                            awaitingReplyEmails = awaitingReplyEmails,
                            emailAccountsById = emailAccountsById,
                            autoThreshold = settings.autoConfirmThreshold,
                            provisionalCount = provisionalEntries.size,
                            weeklyCaughtCount = weeklyCaughtCount,
                            logByEntryId = logByEntryId,
                            isDegraded = snapshot.isDegraded,
                            missingPermissionsCount = snapshot.missingCount,
                            hasCalendarPermission = hasCalendarPermission,
                            totalCachedCalendarCount = calendarEvents.size,
                            onRequestCalendarPermission = {
                                calendarPermissionLauncher.launch(Manifest.permission.READ_CALENDAR)
                            },
                            onOpenDiagnostics = { onItemClick(Diagnostics) },
                            onOpenReviewTab = { selectedTab = 1 },
                            onMarkDone = { entry ->
                                scope.launch(Dispatchers.IO) { coordinator.markDone(entry.id) }
                            },
                            onChangeTime = { entry -> entryBeingRescheduled = entry },
                            onCantMakeIt = { entry -> onOpenConflictSheet(entry) },
                            onDismiss = { entry ->
                                scope.launch(Dispatchers.IO) { coordinator.dismissAndVeto(entry.id) }
                            },
                            onDraftMessage = onOpenDraftSheet,
                            onMarkEmailHandled = { mail ->
                                scope.launch(Dispatchers.IO) {
                                    com.macbernardsoft.handled.email.EmailReminderCoordinator
                                        .markMessageOrThreadHandled(context, db, mail)
                                }
                            },
                            onOpenTravelAction = onOpenTravelSheet,
                            onBookTravel = onBookTravel,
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
                            onDraftMessage = onOpenDraftSheet,
                        )
                        2 -> RecordsTab(
                            initialSectionIndex = recordsSubSection,
                            digest = weeklyDigest,
                            dailyLedger = dailyLedger,
                            expenses = expenses,
                            vaultFiles = vaultFiles,
                            contacts = contacts,
                            linkableActivities = confirmedEntries + provisionalEntries,
                            lastExportStatus = lastExpenseExportStatus,
                            onOpenReceiptCapture = onOpenReceiptQuickCapture,
                            onExportExpensesCsv = {
                                scope.launch {
                                    val result = withContext(Dispatchers.IO) {
                                        RecordsExporter.exportCsvToDownloads(context, db.expenseDao().getAll())
                                    }
                                    lastExpenseExportStatus = if (result.success) {
                                        "Exported ${result.recordCount} expense(s) to ${result.displayLocation}"
                                    } else {
                                        "CSV export failed: ${result.errorMessage}"
                                    }
                                }
                            },
                            onExportExpensesJson = {
                                scope.launch {
                                    val result = withContext(Dispatchers.IO) {
                                        RecordsExporter.exportJsonToDownloads(context, db.expenseDao().getAll())
                                    }
                                    lastExpenseExportStatus = if (result.success) {
                                        "Exported ${result.recordCount} expense(s) to ${result.displayLocation}"
                                    } else {
                                        "JSON export failed: ${result.errorMessage}"
                                    }
                                }
                            },
                            onDeleteExpense = { id ->
                                scope.launch(Dispatchers.IO) { db.expenseDao().deleteById(id) }
                            },
                            onImportVaultFile = { uri ->
                                scope.launch(Dispatchers.IO) {
                                    vaultManager.importAndEncrypt(uri)
                                }
                            },
                            onOpenVaultFile = { file ->
                                scope.launch(Dispatchers.IO) {
                                    vaultManager.openDecryptedPreview(file)
                                }
                            },
                            onLinkVaultFile = { file, activity ->
                                scope.launch(Dispatchers.IO) {
                                    db.vaultFileDao().updateLink(
                                        id = file.id,
                                        activityId = activity?.id,
                                        activityTitle = activity?.title,
                                    )
                                }
                            },
                            onDeleteVaultFile = { file ->
                                scope.launch(Dispatchers.IO) { vaultManager.deleteVaultFile(file) }
                            },
                            onUpdateContactNotes = { key, notes ->
                                scope.launch(Dispatchers.IO) { db.contactDao().updateNotes(key, notes) }
                            },
                            onDraftMessage = onOpenDraftSheet,
                            onConfirmDigestEntry = { entry ->
                                scope.launch(Dispatchers.IO) { coordinator.confirmEntry(entry.id) }
                            },
                            onMarkDigestEntryDone = { entry ->
                                scope.launch(Dispatchers.IO) { coordinator.markDone(entry.id) }
                            },
                            onMarkDraftSent = { log ->
                                scope.launch(Dispatchers.IO) {
                                    val ch = com.macbernardsoft.handled.comm.DraftChannel.entries
                                        .firstOrNull { it.key == log.draftChannel }
                                        ?: com.macbernardsoft.handled.comm.DraftChannel.REPLY
                                    com.macbernardsoft.handled.comm.DraftLogRecorder.record(
                                        database = db,
                                        seed = OutboundDraftSeed(
                                            activityId = log.scheduledEntryId,
                                            activityTitle = log.candidateAction,
                                            person = log.sender,
                                            startMillis = log.candidateDateTime ?: System.currentTimeMillis(),
                                            sourcePackage = log.packageName,
                                            defaultChannel = ch,
                                        ),
                                        channel = ch,
                                        finalRecipient = log.sender,
                                        finalBody = log.inputText,
                                        outcome = com.macbernardsoft.handled.comm.DraftOutcome.SENT,
                                    )
                                }
                            },
                            onPreviewSundayDigestNotification = {
                                WeeklyDigestScheduler.triggerNow(context)
                            },
                        )
                        3 -> HistoryTab(
                            logs = extractionLogs,
                            headerContent = historyHeaderContent,
                        )
                        else -> SettingsTab(
                            settings = settings,
                            allowedPackages = allowedPackages,
                            onProvisionalThresholdChange = { settingsStore.setProvisionalThreshold(it) },
                            onAutoConfirmThresholdChange = { settingsStore.setAutoConfirmThreshold(it) },
                            onAskBeforeSchedulingChange = { settingsStore.setAskBeforeScheduling(it) },
                            onLockScreenTodayChange = { enabled ->
                                settingsStore.setShowLockScreenToday(enabled)
                                onToggleLockScreenPlan(enabled)
                            },
                            onPreActivityAlertModeChange = { mode ->
                                settingsStore.setPreActivityAlertMode(mode)
                                scope.launch(Dispatchers.IO) {
                                    com.macbernardsoft.handled.schedule.PreActivityAlarmScheduler(context)
                                        .rescheduleAllFutureConfirmed(db)
                                }
                            },
                            emailAccounts = emailAccounts,
                            onAddEmailAccountOAuth = { address, displayName, provider, token ->
                                scope.launch(Dispatchers.IO) {
                                    val refKey = "acct_${System.currentTimeMillis()}_${address.hashCode()}"
                                    com.macbernardsoft.handled.email.EmailCredentialStore(context)
                                        .saveOAuthTokens(refKey, token)
                                    val account = com.macbernardsoft.handled.data.EmailAccountEntity(
                                        address = address,
                                        provider = provider,
                                        displayName = displayName,
                                        credentialRefKey = refKey,
                                    )
                                    val id = db.emailDao().insertAccount(account)
                                    val saved = account.copy(id = id)
                                    com.macbernardsoft.handled.email.EmailSyncScheduler.scheduleAccount(context, saved)
                                    com.macbernardsoft.handled.email.EmailSyncScheduler.triggerImmediateSync(context, id)
                                    com.macbernardsoft.handled.email.EmailDigestScheduler.scheduleDailyDigest(context)
                                }
                            },
                            onAddEmailAccountImap = { address, displayName, creds ->
                                scope.launch(Dispatchers.IO) {
                                    val refKey = "imap_${System.currentTimeMillis()}_${address.hashCode()}"
                                    com.macbernardsoft.handled.email.EmailCredentialStore(context)
                                        .saveImapCredentials(refKey, creds)
                                    val account = com.macbernardsoft.handled.data.EmailAccountEntity(
                                        address = address,
                                        provider = com.macbernardsoft.handled.data.EmailAccountEntity.PROVIDER_IMAP,
                                        displayName = displayName,
                                        credentialRefKey = refKey,
                                    )
                                    val id = db.emailDao().insertAccount(account)
                                    val saved = account.copy(id = id)
                                    com.macbernardsoft.handled.email.EmailSyncScheduler.scheduleAccount(context, saved)
                                    com.macbernardsoft.handled.email.EmailSyncScheduler.triggerImmediateSync(context, id)
                                    com.macbernardsoft.handled.email.EmailDigestScheduler.scheduleDailyDigest(context)
                                }
                            },
                            onSyncEmailAccountNow = { accountId ->
                                com.macbernardsoft.handled.email.EmailSyncScheduler.triggerImmediateSync(context, accountId)
                            },
                            onUpdateEmailAccountToggles = { accountId, deadlineAlarms, digest ->
                                scope.launch(Dispatchers.IO) {
                                    db.emailDao().updateAccountNotificationToggles(accountId, deadlineAlarms, digest)
                                }
                            },
                            onRemoveEmailAccount = { account ->
                                scope.launch(Dispatchers.IO) {
                                    com.macbernardsoft.handled.email.EmailSyncScheduler.cancelAccount(context, account.id)
                                    com.macbernardsoft.handled.email.EmailCredentialStore(context)
                                        .deleteCredentials(account.credentialRefKey)
                                    db.emailDao().deleteMessagesForAccount(account.id)
                                    db.emailDao().deleteAccountById(account.id)
                                }
                            },
                            onEmailDeadlineLeadModeChange = { mode ->
                                settingsStore.setEmailDeadlineLeadMode(mode)
                            },
                            onEmailDigestHourChange = { hour ->
                                settingsStore.setEmailDigestHour(hour)
                                com.macbernardsoft.handled.email.EmailDigestScheduler.scheduleDailyDigest(context)
                            },
                            onSmsIngestionChange = { enabled ->
                                settingsStore.setSmsIngestionEnabled(enabled)
                                (context.applicationContext as? HandledApplication)?.smsInboxObserver?.syncRegistration()
                            },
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
                            onOpenCorrections = { onItemClick(Corrections) },
                            gatekeeperRules = gatekeeperRules,
                            onAddGatekeeperRule = { kind, matchType, value ->
                                gatekeeperStore.addRule(kind, matchType, value)
                            },
                            onRemoveGatekeeperRule = { ruleId ->
                                gatekeeperStore.removeRule(ruleId)
                            },
                            onTriggerBriefingNow = { DailyBriefingScheduler.triggerNow(context) },
                            onExplicitResetLocalData = {
                                scope.launch(Dispatchers.IO) {
                                    HandledDatabase.resetLocalDatabaseExplicitly(context)
                                }
                            },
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

@Composable
private fun FlagshipTopBar(
    selectedTab: Int,
    tabLabel: String,
    isDegraded: Boolean,
    missingCount: Int,
    enabledAppCount: Int,
    onStatusClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selectedTab == 0) {
                Text(
                    text = "handled",
                    style = WordmarkTextStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            } else {
                Text(
                    text = tabLabel,
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HandledChip(
                    text = if (isDegraded) "degraded ($missingCount)" else "offline ready",
                    dotColor = if (isDegraded) FlagshipError else ConfidenceHighDot,
                    onClick = onStatusClick,
                )
                if (selectedTab == 0) {
                    HandledChip(
                        text = "watching $enabledAppCount apps",
                        dotColor = ConfidenceHighDot,
                    )
                }
            }
        }
    }
}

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
