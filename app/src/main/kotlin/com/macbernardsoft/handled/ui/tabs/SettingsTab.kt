package com.macbernardsoft.handled.ui.tabs

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.macbernardsoft.handled.BuildConfig
import com.macbernardsoft.handled.data.AllowedPackageEntity
import com.macbernardsoft.handled.data.EmailAccountEntity
import com.macbernardsoft.handled.data.EmailDeadlineLeadMode
import com.macbernardsoft.handled.data.HandledSettings
import com.macbernardsoft.handled.data.PreActivityAlertMode
import com.macbernardsoft.handled.email.ImapCredentialPayload
import com.macbernardsoft.handled.email.OAuthTokenPayload
import com.macbernardsoft.handled.extract.GemmaModelManager
import com.macbernardsoft.handled.schedule.GateRuleKind
import com.macbernardsoft.handled.schedule.GateRuleMatchType
import com.macbernardsoft.handled.schedule.GatekeeperRule
import com.macbernardsoft.handled.schedule.HandledNotifier
import com.macbernardsoft.handled.schedule.PreActivityAlarmScheduler
import com.macbernardsoft.handled.ui.components.AddEmailAccountSheet
import com.macbernardsoft.handled.ui.components.HandledCard
import com.macbernardsoft.handled.ui.components.HandledChip
import com.macbernardsoft.handled.ui.components.HandledPrimaryButton
import com.macbernardsoft.handled.ui.components.HandledSecondaryButton
import com.macbernardsoft.handled.ui.theme.ConfidenceHighDot
import com.macbernardsoft.handled.ui.theme.FlagshipError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsTab(
    settings: HandledSettings,
    allowedPackages: List<AllowedPackageEntity>,
    onProvisionalThresholdChange: (Float) -> Unit,
    onAutoConfirmThresholdChange: (Float) -> Unit,
    onAskBeforeSchedulingChange: (Boolean) -> Unit,
    onLockScreenTodayChange: (Boolean) -> Unit,
    onPreActivityAlertModeChange: (PreActivityAlertMode) -> Unit = {},
    emailAccounts: List<EmailAccountEntity> = emptyList(),
    onAddEmailAccountOAuth: (address: String, displayName: String, provider: String, token: OAuthTokenPayload) -> Unit = { _, _, _, _ -> },
    onAddEmailAccountImap: (address: String, displayName: String, creds: ImapCredentialPayload) -> Unit = { _, _, _ -> },
    onSyncEmailAccountNow: (Long) -> Unit = {},
    onUpdateEmailAccountToggles: (accountId: Long, deadlineAlarms: Boolean, digest: Boolean) -> Unit = { _, _, _ -> },
    onRemoveEmailAccount: (EmailAccountEntity) -> Unit = {},
    onEmailDeadlineLeadModeChange: (EmailDeadlineLeadMode) -> Unit = {},
    onEmailDigestHourChange: (Int) -> Unit = {},
    onSmsIngestionChange: (Boolean) -> Unit,
    onUseOnDeviceModelChange: (Boolean) -> Unit,
    onTogglePackage: (String, Boolean) -> Unit,
    onAddPackage: (String, String) -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenDebugSignals: () -> Unit,
    onOpenCorrections: () -> Unit = {},
    gatekeeperRules: List<GatekeeperRule> = emptyList(),
    onAddGatekeeperRule: (GateRuleKind, GateRuleMatchType, String) -> Unit = { _, _, _ -> },
    onRemoveGatekeeperRule: (String) -> Unit = {},
    onTriggerBriefingNow: () -> Unit,
    onExplicitResetLocalData: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var newPackageInput by remember { mutableStateOf("") }
    var newLabelInput by remember { mutableStateOf("") }
    var showSmsRationaleDialog by remember { mutableStateOf(false) }
    var showResetConfirmDialog by remember { mutableStateOf(false) }
    var showAddEmailSheet by remember { mutableStateOf(false) }
    var accountPendingRemoval by remember { mutableStateOf<EmailAccountEntity?>(null) }
    var gateRuleKind by remember { mutableStateOf(GateRuleKind.ALWAYS_INTERRUPT) }
    var gateMatchType by remember { mutableStateOf(GateRuleMatchType.SENDER) }
    var gateRuleValue by remember { mutableStateOf("") }

    val ramCheck = remember(context) { GemmaModelManager.checkDeviceRam(context) }
    var installedModel by remember(context) { mutableStateOf(GemmaModelManager.getInstalledModel(context)) }
    var expectedShaInput by remember { mutableStateOf("") }
    var modelStatusNote by remember { mutableStateOf(GemmaModelManager.getLastAutoDisableReason(context)) }
    var isImportingModel by remember { mutableStateOf(false) }

    val modelPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            isImportingModel = true
            modelStatusNote = "Copying & verifying SHA-256 checksum on-device…"
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    GemmaModelManager.importAndVerifyModel(
                        context = context,
                        sourceUri = uri,
                        expectedSha256Hex = expectedShaInput.takeIf { it.isNotBlank() },
                    )
                }
                isImportingModel = false
                if (res.success && res.installedModel != null) {
                    installedModel = res.installedModel
                    onUseOnDeviceModelChange(true)
                    modelStatusNote = "Verified Gemma 2 2B IT (${res.installedModel.sizeBytes / (1024 * 1024)} MB, SHA-256 ${res.installedModel.sha256Hex.take(12)}…)."
                } else {
                    modelStatusNote = res.errorMessage ?: "Model import failed."
                }
            }
        }
    }

    val smsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        onSmsIngestionChange(granted)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "thresholds_card") {
            HandledCard {
                Text(
                    text = "Autonomy confidence tiers",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = String.format(
                        Locale.US,
                        "Ignore < %.2f · Ask %.2f–%.2f · Auto ≥ %.2f",
                        settings.provisionalThreshold,
                        settings.provisionalThreshold,
                        (settings.autoConfirmThreshold - 0.01f).coerceAtLeast(settings.provisionalThreshold),
                        settings.autoConfirmThreshold,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )

                Spacer(modifier = Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Provisional threshold",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = String.format(Locale.US, "%.2f", settings.provisionalThreshold),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                ClassicThresholdSlider(
                    value = settings.provisionalThreshold,
                    onValueChange = onProvisionalThresholdChange,
                    valueRange = 0.15f..0.75f,
                    steps = 11,
                )

                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Auto-confirm threshold",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = String.format(Locale.US, "%.2f", settings.autoConfirmThreshold),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                ClassicThresholdSlider(
                    value = settings.autoConfirmThreshold,
                    onValueChange = onAutoConfirmThresholdChange,
                    valueRange = 0.50f..0.95f,
                    steps = 8,
                )
            }
        }

        // Prompt P1 #4 & P2 #3: Corrections screen + Attention Gatekeeper rule builder
        item(key = "pa_learning_and_gatekeeper_card") {
            HandledCard {
                Text(
                    text = "Personalization & attention gatekeeper",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Handled learns from every Done, Change, and Dismiss action, and lets you set hard rules for who can interrupt you.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(10.dp))
                HandledSecondaryButton(
                    text = "Open Corrections (teach Handled)",
                    onClick = onOpenCorrections,
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = "Always / Never interrupt rules",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    GateRuleKind.entries.forEach { k ->
                        HandledChip(
                            text = if (k == GateRuleKind.ALWAYS_INTERRUPT) "Always interrupt me for" else "Never interrupt me for",
                            dotColor = if (gateRuleKind == k) ConfidenceHighDot else null,
                            onClick = { gateRuleKind = k },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    GateRuleMatchType.entries.forEach { mt ->
                        HandledChip(
                            text = mt.label,
                            dotColor = if (gateMatchType == mt) ConfidenceHighDot else null,
                            onClick = { gateMatchType = mt },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = gateRuleValue,
                    onValueChange = { gateRuleValue = it },
                    label = {
                        Text(
                            when (gateMatchType) {
                                GateRuleMatchType.SENDER -> "Sender name or email (e.g. Wife, Boss)"
                                GateRuleMatchType.APP -> "App package or label (e.g. whatsapp)"
                                GateRuleMatchType.KEYWORD -> "Keyword (e.g. urgent, flight, promo)"
                            },
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(8.dp))
                HandledPrimaryButton(
                    text = "Add gatekeeper rule",
                    enabled = gateRuleValue.trim().isNotEmpty(),
                    onClick = {
                        onAddGatekeeperRule(gateRuleKind, gateMatchType, gateRuleValue.trim())
                        gateRuleValue = ""
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                if (gatekeeperRules.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        gatekeeperRules.forEach { rule ->
                            val prefix = if (rule.kind == GateRuleKind.ALWAYS_INTERRUPT) "Always" else "Never"
                            HandledChip(
                                text = "$prefix · ${rule.matchType.label}: ${rule.value} ×",
                                dotColor = if (rule.kind == GateRuleKind.ALWAYS_INTERRUPT) ConfidenceHighDot else FlagshipError,
                                onClick = { onRemoveGatekeeperRule(rule.id) },
                            )
                        }
                    }
                }
            }
        }

        item(key = "email_accounts_card") {
            HandledCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Email accounts",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    HandledChip(
                        text = "${emailAccounts.size} / ${EmailAccountEntity.MAX_ACCOUNTS}",
                        dotColor = if (emailAccounts.isNotEmpty()) ConfidenceHighDot else null,
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Handled reads your mail on-device to catch what needs you. Credentials never leave this phone. Handled can watch your email accounts on-device for deadlines and messages awaiting your reply.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (emailAccounts.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    emailAccounts.forEachIndexed { idx, acc ->
                        val syncLabel = acc.lastSyncAt?.let { HandledNotifier.formatHumanTime(it) } ?: "Not synced yet"
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = acc.address,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = "${EmailAccountEntity.providerLabel(acc.provider)} · Last sync: $syncLabel",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    if (!acc.lastSyncError.isNullOrBlank()) {
                                        Text(
                                            text = acc.lastSyncError,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = FlagshipError,
                                        )
                                    }
                                }
                                TextButton(onClick = { onSyncEmailAccountNow(acc.id) }) {
                                    Text("Sync", maxLines = 1, softWrap = false)
                                }
                                TextButton(onClick = { accountPendingRemoval = acc }) {
                                    Text("Remove", color = FlagshipError, maxLines = 1, softWrap = false)
                                }
                            }
                            SettingsToggleRow(
                                title = "Deadline alarms",
                                subtitle = "Ring alarm-grade alerts before email deadlines from this account.",
                                checked = acc.deadlineAlarmsEnabled,
                                onCheckedChange = { enabled ->
                                    onUpdateEmailAccountToggles(acc.id, enabled, acc.digestEnabled)
                                },
                            )
                            SettingsToggleRow(
                                title = "Daily mail digest",
                                subtitle = "Include awaiting-reply threads from this account in the daily digest.",
                                checked = acc.digestEnabled,
                                onCheckedChange = { enabled ->
                                    onUpdateEmailAccountToggles(acc.id, acc.deadlineAlarmsEnabled, enabled)
                                },
                            )
                        }
                        if (idx < emailAccounts.lastIndex) {
                            Spacer(modifier = Modifier.height(8.dp))
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                HandledPrimaryButton(
                    text = if (emailAccounts.size >= EmailAccountEntity.MAX_ACCOUNTS) {
                        "Maximum 5 accounts connected"
                    } else {
                        "+ Add account (Gmail, Outlook, IMAP)"
                    },
                    enabled = emailAccounts.size < EmailAccountEntity.MAX_ACCOUNTS,
                    onClick = { showAddEmailSheet = true },
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = "Deadline lead time",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    EmailDeadlineLeadMode.entries.forEach { mode ->
                        HandledChip(
                            text = mode.label,
                            dotColor = if (settings.emailDeadlineLeadMode == mode) ConfidenceHighDot else null,
                            onClick = { onEmailDeadlineLeadModeChange(mode) },
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Daily mail digest time",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(9 to "9:00 AM", 17 to "5:00 PM", 18 to "6:00 PM", 19 to "7:00 PM", 20 to "8:00 PM").forEach { (hour, label) ->
                        HandledChip(
                            text = label,
                            dotColor = if (settings.emailDigestHour == hour) ConfidenceHighDot else null,
                            onClick = { onEmailDigestHourChange(hour) },
                        )
                    }
                }
            }
        }

        item(key = "pre_activity_alarm_card") {
            HandledCard {
                Text(
                    text = "Pre-activity alert (alarm ring)",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Separate from your gentle T-1h / T-15m reminders. Fires an insistent alarm ring on Android's ALARM stream with a full-screen card over a locked screen until you tap Done, Snooze 10 min, or Open source.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PreActivityAlertMode.entries.forEach { mode ->
                        val selected = settings.preActivityAlertMode == mode
                        HandledChip(
                            text = mode.label,
                            dotColor = if (selected) ConfidenceHighDot else null,
                            onClick = { onPreActivityAlertModeChange(mode) },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Do Not Disturb: Android may mute alarms unless alarms are allowed to interrupt DND. Verify \"Override Do Not Disturb\" on the Activity alarms channel below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(8.dp))
                HandledSecondaryButton(
                    text = "Allow Activity alarms to bypass DND",
                    onClick = {
                        runCatching {
                            context.startActivity(
                                PreActivityAlarmScheduler.buildChannelDndSettingsIntent(context),
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        item(key = "modes_card") {
            HandledCard {
                Text(
                    text = "Scheduling, lock screen & capture",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(12.dp))

                // Prompt H2: updated copy explaining instant pop-up over any app and on lock screen
                SettingsToggleRow(
                    title = "Ask before scheduling",
                    subtitle = if (settings.askBeforeScheduling) {
                        "On (default): ambiguous items arrive as an instant heads-up pop-up over any app and on the lock screen (Yes, schedule / Change / Dismiss), not only inside Handled."
                    } else {
                        "Silent mode: items above the provisional threshold schedule silently without a pop-up."
                    },
                    checked = settings.askBeforeScheduling,
                    onCheckedChange = onAskBeforeSchedulingChange,
                )

                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(modifier = Modifier.height(10.dp))

                SettingsToggleRow(
                    title = "Today's plan on lock screen",
                    subtitle = "Persistent, silent notification listing remaining activities today (title, time, and location only).",
                    checked = settings.showLockScreenToday,
                    onCheckedChange = onLockScreenTodayChange,
                )

                if (BuildConfig.ENABLE_SIDELOAD_SMS_INGESTION) {
                    Spacer(modifier = Modifier.height(10.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(modifier = Modifier.height(10.dp))

                    SettingsToggleRow(
                        title = "Full SMS capture — inbox + outgoing sent (sideload)",
                        subtitle = "Optional READ_SMS observer for incoming AND your own outgoing sent SMS bodies on-device. Disabled in Google Play builds (Play restricts READ_SMS to the default SMS handler).",
                        checked = settings.smsIngestionEnabled,
                        onCheckedChange = { wantEnabled ->
                            if (!wantEnabled) {
                                onSmsIngestionChange(false)
                            } else {
                                val alreadyGranted = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.READ_SMS,
                                ) == PackageManager.PERMISSION_GRANTED
                                if (alreadyGranted) {
                                    onSmsIngestionChange(true)
                                } else {
                                    showSmsRationaleDialog = true
                                }
                            }
                        },
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(modifier = Modifier.height(10.dp))

                SettingsToggleRow(
                    title = "On-device Gemma 2 2B IT brain (R1)",
                    subtitle = when {
                        !ramCheck.eligible -> ramCheck.explanation
                        installedModel != null -> "MediaPipe LLM Inference (${installedModel!!.sizeBytes / (1024 * 1024)} MB · SHA-256 ${installedModel!!.sha256Hex.take(10)}…). Dual-runs with rules; 5s timeout & auto-fallback."
                        else -> "Import a Gemma 2 2B IT int4 .task/.bin model (~1.4 GB) below to activate MediaPipe on-device extraction."
                    },
                    checked = settings.useOnDeviceModel && installedModel != null,
                    onCheckedChange = { want ->
                        if (want && installedModel == null) {
                            modelStatusNote = "Import a verified .task / .bin model file first."
                        } else {
                            onUseOnDeviceModelChange(want)
                        }
                    },
                )
                if (ramCheck.eligible) {
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = expectedShaInput,
                        onValueChange = { expectedShaInput = it },
                        label = { Text("Optional expected SHA-256 checksum") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        HandledSecondaryButton(
                            text = if (isImportingModel) "Verifying…" else "Import .task/.bin",
                            enabled = !isImportingModel,
                            onClick = { modelPickerLauncher.launch(arrayOf("*/*")) },
                            modifier = Modifier.weight(1f),
                        )
                        HandledSecondaryButton(
                            text = "Download page",
                            enabled = !isImportingModel,
                            onClick = { GemmaModelManager.openOfficialDownloadPage(context) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (installedModel != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        TextButton(
                            onClick = {
                                GemmaModelManager.deleteInstalledModel(context)
                                installedModel = null
                                onUseOnDeviceModelChange(false)
                                modelStatusNote = "Removed local Gemma model; rules engine active."
                            },
                        ) {
                            Text("Remove installed Gemma model", color = FlagshipError)
                        }
                    }
                }
                if (!modelStatusNote.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = modelStatusNote.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        item(key = "preview_tip_card") {
            HandledCard {
                Text(
                    text = "Message & self-message coverage",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Allow full notification previews (not silent or minimized) for WhatsApp, Telegram, Messenger, Google Messages, and Signal so Android delivers full message bodies on-device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Outgoing self-messages: Handled captures your own commitments (+0.10 confidence boost) in every app that surfaces self-messages in notifications (most do in group chats) plus all outgoing SMS when enabled. Apps that never post your own outgoing messages as notifications cannot be read by any sanctioned Android route.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item(key = "allowlist_header") {
            Text(
                text = "Notification allowlist",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        items(allowedPackages, key = { it.packageName }) { pkg ->
            HandledCard(contentPadding = 14.dp) {
                SettingsToggleRow(
                    title = if (pkg.isDefaultSms) "${pkg.label} (Default SMS)" else pkg.label,
                    subtitle = pkg.packageName,
                    checked = pkg.enabled,
                    onCheckedChange = { enabled -> onTogglePackage(pkg.packageName, enabled) },
                )
            }
        }

        item(key = "add_package_card") {
            HandledCard {
                Text(
                    text = "Add custom app package",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = newPackageInput,
                    onValueChange = { newPackageInput = it },
                    label = { Text("Package name (e.g. com.slack)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = newLabelInput,
                    onValueChange = { newLabelInput = it },
                    label = { Text("Display name (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(12.dp))
                HandledPrimaryButton(
                    text = "Add to allowlist",
                    enabled = newPackageInput.trim().contains('.'),
                    onClick = {
                        val trimmedPkg = newPackageInput.trim()
                        if (trimmedPkg.contains('.')) {
                            val label = newLabelInput.trim().ifEmpty { trimmedPkg }
                            onAddPackage(trimmedPkg, label)
                            newPackageInput = ""
                            newLabelInput = ""
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        item(key = "tools_card") {
            HandledCard {
                Text(
                    text = "Diagnostics & storage",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(10.dp))
                HandledSecondaryButton(
                    text = "Send 7 AM morning briefing now",
                    onClick = onTriggerBriefingNow,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(8.dp))
                HandledSecondaryButton(
                    text = "Permission, Calendar & Self-Capture Diagnostics",
                    onClick = onOpenDiagnostics,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(8.dp))
                HandledSecondaryButton(
                    text = "Debug: Last 50 Captured Signals",
                    onClick = onOpenDebugSignals,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(modifier = Modifier.height(8.dp))
                TextButton(
                    onClick = { showResetConfirmDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Reset all local Handled data…", color = FlagshipError)
                }
            }
        }
    }

    if (showAddEmailSheet) {
        AddEmailAccountSheet(
            onDismiss = { showAddEmailSheet = false },
            onSaveOAuthAccount = { address, displayName, provider, token ->
                showAddEmailSheet = false
                onAddEmailAccountOAuth(address, displayName, provider, token)
            },
            onSaveImapAccount = { address, displayName, creds ->
                showAddEmailSheet = false
                onAddEmailAccountImap(address, displayName, creds)
            },
        )
    }

    val removingAccount = accountPendingRemoval
    if (removingAccount != null) {
        AlertDialog(
            onDismissRequest = { accountPendingRemoval = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text("Remove email account?") },
            text = {
                Text(
                    text = "Removing ${removingAccount.address} immediately deletes its encrypted credentials from this phone, stops its sync worker, and clears its fetched mail records.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        accountPendingRemoval = null
                        onRemoveEmailAccount(removingAccount)
                    },
                ) {
                    Text("Remove account", color = FlagshipError)
                }
            },
            dismissButton = {
                TextButton(onClick = { accountPendingRemoval = null }) {
                    Text("Cancel")
                }
            },
        )
    }

    if (showSmsRationaleDialog) {
        AlertDialog(
            onDismissRequest = { showSmsRationaleDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text("Allow SMS inbox & sent access?") },
            text = {
                Text(
                    "Handled can read incoming and outgoing sent SMS bodies strictly on-device so commitments in text messages aren't truncated or missed. Nothing ever leaves this phone. Note: this optional toggle is available only in sideloaded builds because Google Play restricts READ_SMS to the default SMS app.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSmsRationaleDialog = false
                        smsPermissionLauncher.launch(Manifest.permission.READ_SMS)
                    },
                ) {
                    Text("Allow READ_SMS")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSmsRationaleDialog = false }) {
                    Text("Not now")
                }
            },
        )
    }

    if (showResetConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showResetConfirmDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text("Reset all local data?") },
            text = {
                Text(
                    "This permanently deletes your local encrypted schedule, captured signals, expenses, contacts, and travel itineraries. Handled never wipes data on app updates — only when you explicitly confirm here.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetConfirmDialog = false
                        onExplicitResetLocalData()
                    },
                ) {
                    Text("Reset data", color = FlagshipError)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirmDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

/**
 * Prompt H4: Classic draggable Material 3 slider with a clearly recognizable circular thumb
 * and tick marks retained (replacing the segmented vertical-divider bar look).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ClassicThresholdSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val inactiveColor = MaterialTheme.colorScheme.outlineVariant
    val tickActiveColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.65f)
    val tickInactiveColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
    val thumbBorderColor = MaterialTheme.colorScheme.surfaceContainer

    Slider(
        value = value,
        onValueChange = onValueChange,
        valueRange = valueRange,
        steps = steps,
        thumb = {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(activeColor)
                    .border(2.dp, thumbBorderColor, CircleShape),
            )
        },
        track = { sliderState: SliderState ->
            val rangeSpan = (sliderState.valueRange.endInclusive - sliderState.valueRange.start).coerceAtLeast(0.0001f)
            val fraction = ((sliderState.value - sliderState.valueRange.start) / rangeSpan).coerceIn(0f, 1f)
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(20.dp),
            ) {
                val y = size.height / 2f
                val stroke = 4.dp.toPx()
                val startX = 4.dp.toPx()
                val endX = size.width - 4.dp.toPx()
                val activeEndX = startX + (endX - startX) * fraction

                // Inactive track
                drawLine(
                    color = inactiveColor,
                    start = Offset(startX, y),
                    end = Offset(endX, y),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
                // Active track
                drawLine(
                    color = activeColor,
                    start = Offset(startX, y),
                    end = Offset(activeEndX, y),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
                // Tick marks retained
                val tickCount = steps + 2
                for (i in 0 until tickCount) {
                    val t = i.toFloat() / (tickCount - 1).coerceAtLeast(1)
                    val tx = startX + (endX - startX) * t
                    drawCircle(
                        color = if (t <= fraction) tickActiveColor else tickInactiveColor,
                        radius = 1.6.dp.toPx(),
                        center = Offset(tx, y),
                    )
                }
            }
        },
    )
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}
