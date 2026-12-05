package com.macbernardsoft.handled.ui.diagnostics

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.macbernardsoft.handled.data.ContactEntity
import com.macbernardsoft.handled.data.EmailAccountEntity
import com.macbernardsoft.handled.data.HandledDatabase
import com.macbernardsoft.handled.data.HandledSettingsStore
import com.macbernardsoft.handled.data.OnboardingPreferences
import com.macbernardsoft.handled.email.EmailSyncScheduler
import com.macbernardsoft.handled.extract.GemmaModelManager
import com.macbernardsoft.handled.schedule.CalendarSyncRepository
import com.macbernardsoft.handled.schedule.HandledNotifier
import com.macbernardsoft.handled.schedule.SurfaceRefreshReceiver
import com.macbernardsoft.handled.signals.HandledPermission
import com.macbernardsoft.handled.signals.HandledPermissionInspector
import com.macbernardsoft.handled.signals.PRIVACY_PROMISE_VERBATIM
import com.macbernardsoft.handled.signals.PermissionDiagnostic
import com.macbernardsoft.handled.signals.PermissionGrantState
import com.macbernardsoft.handled.ui.components.HandledCard
import com.macbernardsoft.handled.ui.components.HandledChip
import com.macbernardsoft.handled.ui.components.HandledPrimaryButton
import com.macbernardsoft.handled.ui.components.HandledSecondaryButton
import com.macbernardsoft.handled.ui.theme.ConfidenceHighDot
import com.macbernardsoft.handled.ui.theme.ConfidenceLowDot
import com.macbernardsoft.handled.ui.theme.FlagshipError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(
    onBack: () -> Unit,
    onRestartOnboarding: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val preferences = remember(context) { OnboardingPreferences(context) }
    val db = remember(context) { HandledDatabase.tryGetInstance(context) }

    val selfCountTotal by remember(db) {
        db?.capturedSignalDao()?.observeSelfCount()
    }?.collectAsStateWithLifecycle(initialValue = 0) ?: remember { mutableStateOf(0) }
    val selfCountsByApp by remember(db) {
        db?.capturedSignalDao()?.observeSelfCountsByPackage()
    }?.collectAsStateWithLifecycle(initialValue = emptyList()) ?: remember { mutableStateOf(emptyList()) }
    val cachedCalendarEvents by remember(db) {
        db?.calendarEventDao()?.observeFrom(0L)
    }?.collectAsStateWithLifecycle(initialValue = emptyList()) ?: remember { mutableStateOf(emptyList()) }
    val engineCounts by remember(db) {
        db?.extractionLogDao()?.observeCountsByEngine()
    }?.collectAsStateWithLifecycle(initialValue = emptyList()) ?: remember { mutableStateOf(emptyList()) }
    val activeEntries by remember(db) {
        db?.scheduledEntryDao()?.observeActive()
    }?.collectAsStateWithLifecycle(initialValue = emptyList()) ?: remember { mutableStateOf(emptyList()) }
    val emailAccounts by remember(db) {
        db?.emailDao()?.observeAccounts()
    }?.collectAsStateWithLifecycle(initialValue = emptyList()) ?: remember { mutableStateOf(emptyList()) }
    val emailStats by remember(db) {
        db?.emailDao()?.observeAccountStats()
    }?.collectAsStateWithLifecycle(initialValue = emptyList()) ?: remember { mutableStateOf(emptyList()) }
    var hasContactsPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val contactsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasContactsPermission = granted
    }
    val ramCheck = remember(context) { GemmaModelManager.checkDeviceRam(context) }
    val installedGemma = remember(context) { GemmaModelManager.getInstalledModel(context) }
    val gemmaEnabled = remember(context) { HandledSettingsStore(context).current().useOnDeviceModel }

    var lastCalendarSyncNote by remember { mutableStateOf<String?>(null) }

    var snapshot by remember {
        mutableStateOf(
            HandledPermissionInspector.inspect(context, preferences.getSkippedPermissions()),
        )
    }
    var batteryExempt by remember {
        mutableStateOf(HandledPermissionInspector.isBatteryOptimizationExempt(context))
    }
    var pendingRuntimePermission by remember { mutableStateOf<HandledPermission?>(null) }

    fun refresh() {
        val skipped = preferences.getSkippedPermissions()
        val updated = HandledPermissionInspector.inspect(context, skipped)
        updated.diagnostics.filter { it.isGranted }.forEach { diag ->
            if (diag.permission in skipped) {
                preferences.clearSkipped(diag.permission)
            }
        }
        snapshot = HandledPermissionInspector.inspect(context, preferences.getSkippedPermissions())
        batteryExempt = HandledPermissionInspector.isBatteryOptimizationExempt(context)
        hasContactsPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        refresh()
    }

    val runtimeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val requested = pendingRuntimePermission
        if (requested != null && granted) {
            preferences.clearSkipped(requested)
        }
        refresh()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Diagnostics", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    TextButton(onClick = onBack) {
                        Text("Back", color = MaterialTheme.colorScheme.onSurface)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            HandledCard(
                borderColor = if (snapshot.isDegraded) {
                    FlagshipError.copy(alpha = 0.5f)
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                },
            ) {
                Text(
                    text = if (snapshot.isDegraded) "Running in degraded mode" else "All permissions granted",
                    style = MaterialTheme.typography.titleMedium,
                    color = if (snapshot.isDegraded) FlagshipError else MaterialTheme.colorScheme.primary,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (snapshot.isDegraded) {
                        "${snapshot.missingCount} of ${snapshot.diagnostics.size} permissions are not active. Grant any item below to restore full scheduling."
                    } else {
                        "All 5 permissions are active. Signal capture, calendar merging, and exact reminders are ready."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            snapshot.diagnostics.forEach { diagnostic ->
                PermissionDiagnosticCard(
                    diagnostic = diagnostic,
                    onFix = {
                        when (diagnostic.permission) {
                            HandledPermission.POST_NOTIFICATIONS -> {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    pendingRuntimePermission = diagnostic.permission
                                    runtimeLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    context.startActivity(
                                        HandledPermissionInspector.buildAppDetailsSettingsIntent(context),
                                    )
                                }
                            }
                            HandledPermission.NOTIFICATION_LISTENER -> {
                                context.startActivity(
                                    HandledPermissionInspector.buildNotificationListenerSettingsIntent(),
                                )
                            }
                            HandledPermission.READ_CALL_LOG -> {
                                pendingRuntimePermission = diagnostic.permission
                                runtimeLauncher.launch(Manifest.permission.READ_CALL_LOG)
                            }
                            HandledPermission.READ_CALENDAR -> {
                                pendingRuntimePermission = diagnostic.permission
                                runtimeLauncher.launch(Manifest.permission.READ_CALENDAR)
                            }
                            HandledPermission.SCHEDULE_EXACT_ALARM -> {
                                context.startActivity(
                                    HandledPermissionInspector.buildExactAlarmSettingsIntent(context),
                                )
                            }
                        }
                    },
                )
            }

            // Prompt R2: Explicit battery optimization exemption status card
            HandledCard(
                contentPadding = 16.dp,
                borderColor = if (batteryExempt) {
                    MaterialTheme.colorScheme.outlineVariant
                } else {
                    FlagshipError.copy(alpha = 0.5f)
                },
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Battery optimization exemption",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    HandledChip(
                        text = if (batteryExempt) "Exempt" else "Restricted",
                        dotColor = if (batteryExempt) ConfidenceHighDot else FlagshipError,
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (batteryExempt) {
                        "Handled is exempt from battery restrictions so Android and OEM managers (such as XOS / MIUI) will not silently kill the notification listener."
                    } else {
                        "Battery optimization is active for Handled. Aggressive OEM battery managers can silently kill notification capture until Handled is exempted."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!batteryExempt) {
                    Spacer(modifier = Modifier.height(10.dp))
                    HandledPrimaryButton(
                        text = "Allow unrestricted background use",
                        onClick = {
                            context.startActivity(
                                HandledPermissionInspector.buildBatteryExemptionIntent(context),
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // Prompt H4 #4: Calendar sync diagnostics section
            HandledCard {
                val calGranted = snapshot.diagnostics.any {
                    it.permission == HandledPermission.READ_CALENDAR && it.isGranted
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Calendar sync (read-only)",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    HandledChip(
                        text = if (calGranted) "${cachedCalendarEvents.size} cached" else "Permission needed",
                        dotColor = if (calGranted) ConfidenceHighDot else FlagshipError,
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (!calGranted) {
                        "READ_CALENDAR is not granted yet, so device calendar events cannot be merged into Home."
                    } else if (cachedCalendarEvents.isEmpty()) {
                        "Calendar permission is granted, and 0 events were found in the next 14 days across visible device calendars."
                    } else {
                        "${cachedCalendarEvents.size} event(s) cached in SQLCipher from device calendars (14-day window)."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!lastCalendarSyncNote.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = lastCalendarSyncNote.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                HandledSecondaryButton(
                    text = "Sync calendar now",
                    onClick = {
                        scope.launch {
                            val synced = withContext(Dispatchers.IO) {
                                val count = CalendarSyncRepository.syncReadOnly(context)
                                SurfaceRefreshReceiver.sendBroadcast(context)
                                count
                            }
                            lastCalendarSyncNote = "Synced $synced event(s) from CalendarContract."
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // Prompt R1: Extraction brain breakdown (Gemma 2 2B IT vs RuleBasedExtractor)
            HandledCard {
                val activeBrain = if (gemmaEnabled && installedGemma != null) {
                    "Gemma 2 2B IT + Rules"
                } else {
                    "RuleBasedExtractor"
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Extraction brain (R1)",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    HandledChip(
                        text = activeBrain,
                        dotColor = if (installedGemma != null && gemmaEnabled) ConfidenceHighDot else ConfidenceLowDot,
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = ramCheck.explanation,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (installedGemma != null) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Installed: ${installedGemma.sizeBytes / (1024 * 1024)} MB · SHA-256 ${installedGemma.sha256Hex.take(12)}…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                val lastDisable = GemmaModelManager.getLastAutoDisableReason(context)
                if (!lastDisable.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Last auto-disable: $lastDisable",
                        style = MaterialTheme.typography.bodySmall,
                        color = FlagshipError,
                    )
                }
                if (engineCounts.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    engineCounts.forEach { row ->
                        Text(
                            text = "• ${row.engineName}: ${row.count} extraction(s)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            // Prompt E1 + E2: Per-account email sync & classification diagnostics
            HandledCard {
                val statsByAccountId = remember(emailStats) { emailStats.associateBy { it.accountId } }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Email tracking (E1–E4)",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    HandledChip(
                        text = "${emailAccounts.size} account(s)",
                        dotColor = if (emailAccounts.isNotEmpty()) ConfidenceHighDot else ConfidenceLowDot,
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                if (emailAccounts.isEmpty()) {
                    Text(
                        text = "No email accounts connected yet. Add up to 5 accounts in Settings → Email accounts to track unanswered mail and deadlines on-device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    emailAccounts.forEach { acc ->
                        val st = statsByAccountId[acc.id]
                        val lastSyncLabel = acc.lastSyncAt?.let { HandledNotifier.formatHumanTime(it) } ?: "never"
                        Text(
                            text = "• ${acc.address} (${EmailAccountEntity.providerLabel(acc.provider)})",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "  Last sync: $lastSyncLabel · Fetched ${st?.totalFetched ?: 0} · Unanswered ${st?.unansweredCount ?: 0} · Action ${st?.actionNeededCount ?: 0} · Deadlines ${st?.deadlineCount ?: 0}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (!acc.lastSyncError.isNullOrBlank()) {
                            Text(
                                text = "  Last error: ${acc.lastSyncError}",
                                style = MaterialTheme.typography.bodySmall,
                                color = FlagshipError,
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                    HandledSecondaryButton(
                        text = "Sync connected email accounts now",
                        onClick = {
                            emailAccounts.forEach { acc ->
                                EmailSyncScheduler.triggerImmediateSync(context, acc.id)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // Prompt S2: Source deep-link coverage & optional Contacts lookup
            HandledCard {
                val linkedCount = activeEntries.count {
                    !it.sourcePackage.isNullOrBlank() || !it.sourceUri.isNullOrBlank()
                }
                val totalActive = activeEntries.size
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Source deep links (S2)",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    HandledChip(
                        text = "$linkedCount / $totalActive linked",
                        dotColor = if (totalActive == 0 || linkedCount == totalActive) ConfidenceHighDot else ConfidenceLowDot,
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (hasContactsPermission) {
                        "Contacts lookup granted — ${com.macbernardsoft.handled.comm.SourceDeepLinkResolver.CONTACTS_PERMISSION_RATIONALE}"
                    } else {
                        com.macbernardsoft.handled.comm.SourceDeepLinkResolver.CONTACTS_PERMISSION_RATIONALE
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!hasContactsPermission) {
                    Spacer(modifier = Modifier.height(10.dp))
                    HandledSecondaryButton(
                        text = "Allow Contacts lookup for deep links",
                        onClick = {
                            contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // Prompt H1 #4: Self-captured outgoing signal counts per app
            HandledCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Self-captured messages (H1)",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    HandledChip(
                        text = "$selfCountTotal total",
                        dotColor = if (selfCountTotal > 0) ConfidenceHighDot else ConfidenceLowDot,
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                if (selfCountsByApp.isEmpty()) {
                    Text(
                        text = "No self-sent commitments captured yet. Handled detects self-messages inside MessagingStyle/ConversationStyle notifications (e.g. group chats) plus outgoing SMS when enabled.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    selfCountsByApp.forEach { row ->
                        val label = if (row.packageName == "sms.sent.observer") {
                            "Outgoing SMS"
                        } else {
                            ContactEntity.appLabelForPackage(row.packageName)
                        }
                        Text(
                            text = "• $label (${row.packageName}): ${row.count}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            HandledCard {
                Text(
                    text = PRIVACY_PROMISE_VERBATIM,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            HandledSecondaryButton(
                text = "Run onboarding flow again",
                onClick = {
                    preferences.setOnboardingCompleted(false)
                    onRestartOnboarding()
                },
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun PermissionDiagnosticCard(
    diagnostic: PermissionDiagnostic,
    onFix: () -> Unit,
) {
    val badgeText = when (diagnostic.state) {
        PermissionGrantState.GRANTED -> "Granted"
        PermissionGrantState.SKIPPED -> "Skipped"
        PermissionGrantState.DENIED_OR_MISSING -> "Missing"
        PermissionGrantState.INEXACT_FALLBACK -> "Inexact fallback"
    }
    val dot = when (diagnostic.state) {
        PermissionGrantState.GRANTED -> ConfidenceHighDot
        PermissionGrantState.INEXACT_FALLBACK -> ConfidenceLowDot
        else -> FlagshipError
    }

    HandledCard(contentPadding = 16.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = diagnostic.permission.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            HandledChip(text = badgeText, dotColor = dot)
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = diagnostic.permission.oneSentenceReason,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = diagnostic.detail,
            style = MaterialTheme.typography.bodySmall,
            color = if (diagnostic.isGranted) MaterialTheme.colorScheme.primary else FlagshipError,
        )

        if (!diagnostic.isGranted) {
            Spacer(modifier = Modifier.height(10.dp))
            val label = when (diagnostic.permission) {
                HandledPermission.NOTIFICATION_LISTENER,
                HandledPermission.SCHEDULE_EXACT_ALARM,
                -> "Open Settings"
                else -> "Grant Permission"
            }
            HandledPrimaryButton(
                text = label,
                onClick = onFix,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
