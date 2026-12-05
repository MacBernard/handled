package com.macbernardsoft.handled.ui.onboarding

import android.Manifest
import android.os.Build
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.macbernardsoft.handled.data.OnboardingPreferences
import com.macbernardsoft.handled.extract.DeviceRamCheck
import com.macbernardsoft.handled.extract.GemmaModelManager
import com.macbernardsoft.handled.extract.InstalledGemmaModel
import com.macbernardsoft.handled.signals.ExactAlarmMode
import com.macbernardsoft.handled.signals.HandledPermission
import com.macbernardsoft.handled.signals.HandledPermissionInspector
import com.macbernardsoft.handled.signals.PRIVACY_PROMISE_VERBATIM
import com.macbernardsoft.handled.signals.PermissionsSnapshot
import com.macbernardsoft.handled.ui.components.HandledCard
import com.macbernardsoft.handled.ui.components.HandledChip
import com.macbernardsoft.handled.ui.components.HandledPrimaryButton
import com.macbernardsoft.handled.ui.components.HandledSecondaryButton
import com.macbernardsoft.handled.ui.theme.ConfidenceHighDot
import com.macbernardsoft.handled.ui.theme.ConfidenceLowDot
import com.macbernardsoft.handled.ui.theme.FlagshipError
import com.macbernardsoft.handled.ui.theme.WordmarkTextStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Steps: 0 = Welcome, 1 = POST_NOTIFICATIONS, 2 = NOTIFICATION_LISTENER,
// 3 = Battery Exemption (Prompt R2), 4 = READ_CALL_LOG, 5 = READ_CALENDAR,
// 6 = SCHEDULE_EXACT_ALARM, 7 = Smarter on-device brain (Prompt R1), 8 = Privacy Promise
private const val TOTAL_STEPS = 9
private const val STEP_BATTERY_EXEMPTION = 3
private const val STEP_ON_DEVICE_BRAIN = 7

private fun permissionForOnboardingStep(step: Int): HandledPermission? = when (step) {
    1 -> HandledPermission.POST_NOTIFICATIONS
    2 -> HandledPermission.NOTIFICATION_LISTENER
    4 -> HandledPermission.READ_CALL_LOG
    5 -> HandledPermission.READ_CALENDAR
    6 -> HandledPermission.SCHEDULE_EXACT_ALARM
    else -> null
}

private fun permissionOrdinalForStep(step: Int): Int = when (step) {
    1 -> 1
    2 -> 2
    4 -> 3
    5 -> 4
    6 -> 5
    else -> 0
}

@Composable
fun OnboardingScreen(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val preferences = remember(context) { OnboardingPreferences(context) }

    var currentStep by rememberSaveable { mutableIntStateOf(0) }
    var skippedPermissions by remember { mutableStateOf(preferences.getSkippedPermissions()) }
    var snapshot by remember {
        mutableStateOf(HandledPermissionInspector.inspect(context, skippedPermissions))
    }
    var batteryExempt by remember {
        mutableStateOf(HandledPermissionInspector.isBatteryOptimizationExempt(context))
    }
    val ramCheck = remember(context) { GemmaModelManager.checkDeviceRam(context) }
    var installedModel by remember(context) { mutableStateOf(GemmaModelManager.getInstalledModel(context)) }
    var modelImportStatus by remember { mutableStateOf<String?>(null) }
    var isImportingModel by remember { mutableStateOf(false) }
    var lastRequestedPermission by remember { mutableStateOf<HandledPermission?>(null) }
    var listenerNeedsConfirmation by rememberSaveable { mutableStateOf(false) }

    val modelPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            isImportingModel = true
            modelImportStatus = "Copying & verifying SHA-256 checksum on-device…"
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    GemmaModelManager.importAndVerifyModel(context, uri)
                }
                isImportingModel = false
                if (res.success && res.installedModel != null) {
                    installedModel = res.installedModel
                    modelImportStatus = "Verified & installed (SHA-256: ${res.installedModel.sha256Hex.take(12)}…)."
                } else {
                    modelImportStatus = res.errorMessage ?: "Model import failed."
                }
            }
        }
    }

    fun refreshSnapshot() {
        val currentSkipped = preferences.getSkippedPermissions()
        val updated = HandledPermissionInspector.inspect(context, currentSkipped)
        updated.diagnostics.filter { it.isGranted }.forEach { diag ->
            if (diag.permission in currentSkipped) {
                preferences.clearSkipped(diag.permission)
            }
        }
        skippedPermissions = preferences.getSkippedPermissions()
        snapshot = HandledPermissionInspector.inspect(context, skippedPermissions)
        batteryExempt = HandledPermissionInspector.isBatteryOptimizationExempt(context)
        if (snapshot.diagnosticFor(HandledPermission.NOTIFICATION_LISTENER).isGranted) {
            listenerNeedsConfirmation = false
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        refreshSnapshot()
    }

    val runtimePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val requested = lastRequestedPermission
        if (requested != null) {
            if (granted) {
                preferences.clearSkipped(requested)
            }
            refreshSnapshot()
            if (granted && permissionForOnboardingStep(currentStep) != null) {
                currentStep += 1
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "handled",
                        style = WordmarkTextStyle,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Step ${currentStep + 1} / $TOTAL_STEPS",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (currentStep > 0) {
                            TextButton(onClick = { currentStep = (currentStep - 1).coerceAtLeast(0) }) {
                                Text("Back", color = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                LinearProgressIndicator(
                    progress = { (currentStep + 1).toFloat() / TOTAL_STEPS.toFloat() },
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(modifier = Modifier.height(24.dp))

                val stepPermission = permissionForOnboardingStep(currentStep)
                when {
                    currentStep == 0 -> WelcomeStepContent()
                    currentStep == STEP_BATTERY_EXEMPTION -> BatteryExemptionStepContent(isExempt = batteryExempt)
                    currentStep == STEP_ON_DEVICE_BRAIN -> SmarterOnDeviceBrainStepContent(
                        ramCheck = ramCheck,
                        installedModel = installedModel,
                        importStatus = modelImportStatus,
                        isImporting = isImportingModel,
                    )
                    stepPermission != null -> {
                        val diagnostic = snapshot.diagnosticFor(stepPermission)
                        PermissionStepContent(
                            stepIndex = permissionOrdinalForStep(currentStep),
                            permission = stepPermission,
                            isGranted = diagnostic.isGranted,
                            exactAlarmMode = snapshot.exactAlarmMode,
                            listenerNeedsConfirmation =
                                stepPermission == HandledPermission.NOTIFICATION_LISTENER &&
                                    listenerNeedsConfirmation &&
                                    !diagnostic.isGranted,
                        )
                    }
                    else -> PrivacyPromiseStepContent(snapshot = snapshot)
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            val actionPermission = permissionForOnboardingStep(currentStep)
            when {
                currentStep == 0 -> {
                    HandledPrimaryButton(
                        text = "Get started",
                        onClick = { currentStep = 1 },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                currentStep == STEP_BATTERY_EXEMPTION -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        HandledPrimaryButton(
                            text = if (batteryExempt) "Continue" else "Keep Handled unrestricted",
                            onClick = {
                                if (batteryExempt) {
                                    currentStep += 1
                                } else {
                                    context.startActivity(
                                        HandledPermissionInspector.buildBatteryExemptionIntent(context),
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (!batteryExempt) {
                            HandledSecondaryButton(
                                text = "Skip for now",
                                onClick = { currentStep += 1 },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
                currentStep == STEP_ON_DEVICE_BRAIN -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (!ramCheck.eligible) {
                            HandledPrimaryButton(
                                text = "Continue with rules engine",
                                onClick = { currentStep += 1 },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else if (installedModel != null) {
                            HandledPrimaryButton(
                                text = "Continue with Gemma 2 2B IT",
                                onClick = { currentStep += 1 },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            HandledPrimaryButton(
                                text = if (isImportingModel) "Verifying model…" else "Import downloaded .task / .bin file",
                                enabled = !isImportingModel,
                                onClick = { modelPickerLauncher.launch(arrayOf("*/*")) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            HandledSecondaryButton(
                                text = "Open official Gemma 2 2B download page",
                                enabled = !isImportingModel,
                                onClick = { GemmaModelManager.openOfficialDownloadPage(context) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            TextButton(
                                onClick = { currentStep += 1 },
                                enabled = !isImportingModel,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Skip for now (keep rules engine)", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                actionPermission != null -> {
                    val isGranted = snapshot.diagnosticFor(actionPermission).isGranted

                    PermissionStepActions(
                        permission = actionPermission,
                        isGranted = isGranted,
                        onPrimaryAction = {
                            if (isGranted) {
                                preferences.clearSkipped(actionPermission)
                                refreshSnapshot()
                                currentStep += 1
                            } else {
                                when (actionPermission) {
                                    HandledPermission.POST_NOTIFICATIONS -> {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            lastRequestedPermission = actionPermission
                                            runtimePermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        } else {
                                            context.startActivity(
                                                HandledPermissionInspector.buildAppDetailsSettingsIntent(context),
                                            )
                                        }
                                    }
                                    HandledPermission.NOTIFICATION_LISTENER -> {
                                        listenerNeedsConfirmation = true
                                        context.startActivity(
                                            HandledPermissionInspector.buildNotificationListenerSettingsIntent(),
                                        )
                                    }
                                    HandledPermission.READ_CALL_LOG -> {
                                        lastRequestedPermission = actionPermission
                                        runtimePermissionLauncher.launch(Manifest.permission.READ_CALL_LOG)
                                    }
                                    HandledPermission.READ_CALENDAR -> {
                                        lastRequestedPermission = actionPermission
                                        runtimePermissionLauncher.launch(Manifest.permission.READ_CALENDAR)
                                    }
                                    HandledPermission.SCHEDULE_EXACT_ALARM -> {
                                        context.startActivity(
                                            HandledPermissionInspector.buildExactAlarmSettingsIntent(context),
                                        )
                                    }
                                }
                            }
                        },
                        onSkip = {
                            preferences.markSkipped(actionPermission)
                            listenerNeedsConfirmation = false
                            refreshSnapshot()
                            currentStep += 1
                        },
                    )
                }
                else -> {
                    HandledPrimaryButton(
                        text = "Enter Handled",
                        onClick = {
                            preferences.setOnboardingCompleted(true)
                            onFinished()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun WelcomeStepContent() {
    Text(
        text = "Zero-entry scheduling",
        style = MaterialTheme.typography.headlineLarge,
        color = MaterialTheme.colorScheme.onSurface,
    )
    Spacer(modifier = Modifier.height(12.dp))
    Text(
        text = "Handled reads incoming message notifications, your calendar, and (later) email, then schedules commitments and reminds you automatically — without asking you to type.",
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(modifier = Modifier.height(20.dp))
    HandledCard {
        Text(
            text = "What we will ask next",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(10.dp))
        HandledPermission.onboardingOrder.forEachIndexed { index, permission ->
            Text(
                text = "0${index + 1} · ${permission.title}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(6.dp))
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Add Handled to your lock screen for your day at a glance.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Handled can watch your email accounts on-device for deadlines and messages awaiting your reply.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Any permission can be skipped; skipped items run in degraded mode and stay visible in Diagnostics.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PermissionStepContent(
    stepIndex: Int,
    permission: HandledPermission,
    isGranted: Boolean,
    exactAlarmMode: ExactAlarmMode,
    listenerNeedsConfirmation: Boolean,
) {
    HandledChip(
        text = if (isGranted) "Permission $stepIndex of 5 · Verified" else "Permission $stepIndex of 5",
        dotColor = if (isGranted) ConfidenceHighDot else ConfidenceLowDot,
    )

    Spacer(modifier = Modifier.height(16.dp))

    Text(
        text = permission.title,
        style = MaterialTheme.typography.headlineLarge,
        color = MaterialTheme.colorScheme.onSurface,
    )

    Spacer(modifier = Modifier.height(12.dp))

    Text(
        text = permission.oneSentenceReason,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Spacer(modifier = Modifier.height(20.dp))

    when {
        isGranted -> {
            StatusNoticeCard(
                title = "Enabled and verified",
                body = "You are ready to continue to the next step.",
                isPositive = true,
            )
        }
        permission == HandledPermission.NOTIFICATION_LISTENER -> {
            StatusNoticeCard(
                title = if (listenerNeedsConfirmation) {
                    "Listener still not enabled"
                } else {
                    "System settings verification required"
                },
                body = if (listenerNeedsConfirmation) {
                    "Turn on Handled in Notification Access and return here so Handled can verify the listener is active, or skip to run degraded."
                } else {
                    "Tap below to open Android's Notification Access settings, enable Handled, and return here to verify."
                },
                isPositive = false,
            )
        }
        permission == HandledPermission.SCHEDULE_EXACT_ALARM -> {
            val fallbackCopy = if (exactAlarmMode == ExactAlarmMode.ANDROID_14_INEXACT_FALLBACK) {
                "On Android 14 and newer, exact alarms must be allowed explicitly in system settings. If you skip, Handled falls back to inexact reminder scheduling and reports degraded mode in Diagnostics."
            } else {
                "If exact alarms are not granted, Handled falls back to inexact reminder scheduling and reports degraded mode in Diagnostics."
            }
            StatusNoticeCard(
                title = "Android 14+ fallback available",
                body = fallbackCopy,
                isPositive = false,
            )
        }
    }
}

@Composable
private fun PermissionStepActions(
    permission: HandledPermission,
    isGranted: Boolean,
    onPrimaryAction: () -> Unit,
    onSkip: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val primaryLabel = when {
            isGranted -> "Continue"
            permission == HandledPermission.NOTIFICATION_LISTENER -> "Open Notification Access"
            permission == HandledPermission.SCHEDULE_EXACT_ALARM -> "Allow Exact Alarms"
            else -> "Allow ${permission.title}"
        }

        HandledPrimaryButton(
            text = primaryLabel,
            onClick = onPrimaryAction,
            modifier = Modifier.fillMaxWidth(),
        )

        if (!isGranted) {
            val skipLabel = if (permission == HandledPermission.SCHEDULE_EXACT_ALARM) {
                "Skip — use inexact fallback"
            } else {
                "Skip for now (runs degraded)"
            }
            HandledSecondaryButton(
                text = skipLabel,
                onClick = onSkip,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun BatteryExemptionStepContent(isExempt: Boolean) {
    HandledChip(
        text = if (isExempt) "Background reliability · Exempt" else "Background reliability",
        dotColor = if (isExempt) ConfidenceHighDot else ConfidenceLowDot,
    )

    Spacer(modifier = Modifier.height(16.dp))

    Text(
        text = "Keep Handled awake",
        style = MaterialTheme.typography.headlineLarge,
        color = MaterialTheme.colorScheme.onSurface,
    )

    Spacer(modifier = Modifier.height(12.dp))

    Text(
        text = "Exempt Handled from battery optimization so Android and phone battery managers do not silently stop message capture in the background.",
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Spacer(modifier = Modifier.height(20.dp))

    StatusNoticeCard(
        title = if (isExempt) "Unrestricted background access active" else "Recommended on Infinix XOS, Samsung & Xiaomi",
        body = if (isExempt) {
            "Handled will stay bound to incoming message notifications without being killed in the background."
        } else {
            "Handled runs a lightweight listener with zero network traffic. Exempting it prevents silent battery kills while using negligible power."
        },
        isPositive = isExempt,
    )
}

@Composable
private fun SmarterOnDeviceBrainStepContent(
    ramCheck: DeviceRamCheck,
    installedModel: InstalledGemmaModel?,
    importStatus: String?,
    isImporting: Boolean,
) {
    HandledChip(
        text = when {
            installedModel != null -> "On-device AI · Installed"
            ramCheck.eligible -> "Optional upgrade · Eligible"
            else -> "Rules engine active"
        },
        dotColor = if (installedModel != null || ramCheck.eligible) ConfidenceHighDot else ConfidenceLowDot,
    )

    Spacer(modifier = Modifier.height(16.dp))

    Text(
        text = "Smarter on-device brain",
        style = MaterialTheme.typography.headlineLarge,
        color = MaterialTheme.colorScheme.onSurface,
    )

    Spacer(modifier = Modifier.height(12.dp))

    Text(
        text = "Add ${GemmaModelManager.MODEL_NAME} so Handled understands casual scheduling and Nigerian phrasing completely offline.",
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Spacer(modifier = Modifier.height(18.dp))

    HandledCard {
        Text(
            text = "Model requirements",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "• Model size: ${GemmaModelManager.MODEL_SIZE_LABEL} (stored in app-private storage)\n• Memory needed: ${GemmaModelManager.MODEL_RAM_REQUIREMENT_LABEL}\n• Your device: ${ramCheck.totalDeviceRamMb} MB RAM, ${ramCheck.maxHeapMb} MB app heap",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Handled itself has zero internet access. With your explicit consent, download the official Gemma 2 2B IT int4 .task/.bin file in your browser, then import it here so Handled verifies its SHA-256 checksum locally.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    Spacer(modifier = Modifier.height(12.dp))

    if (!ramCheck.eligible) {
        StatusNoticeCard(
            title = "Keeping fast rules engine",
            body = ramCheck.explanation,
            isPositive = false,
        )
    } else if (installedModel != null) {
        StatusNoticeCard(
            title = "Gemma 2 2B IT ready on-device",
            body = "${installedModel.sizeBytes / (1024 * 1024)} MB verified · SHA-256 ${installedModel.sha256Hex.take(12)}…",
            isPositive = true,
        )
    } else if (!importStatus.isNullOrBlank()) {
        StatusNoticeCard(
            title = if (isImporting) "Importing model…" else "Import status",
            body = importStatus,
            isPositive = isImporting,
        )
    }
}

@Composable
private fun PrivacyPromiseStepContent(snapshot: PermissionsSnapshot) {
    Text(
        text = "Your privacy promise",
        style = MaterialTheme.typography.headlineLarge,
        color = MaterialTheme.colorScheme.onSurface,
    )

    Spacer(modifier = Modifier.height(18.dp))

    HandledCard {
        Text(
            text = PRIVACY_PROMISE_VERBATIM,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Add Handled to your lock screen for your day at a glance.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    Spacer(modifier = Modifier.height(14.dp))

    if (snapshot.isDegraded) {
        StatusNoticeCard(
            title = "Starting in degraded mode (${snapshot.missingCount} missing)",
            body = "You can inspect every permission and grant missing ones anytime from Diagnostics.",
            isPositive = false,
        )
    } else {
        StatusNoticeCard(
            title = "All 5 permissions verified",
            body = "Handled is ready to watch signals and schedule reminders locally on this device.",
            isPositive = true,
        )
    }
}

@Composable
private fun StatusNoticeCard(
    title: String,
    body: String,
    isPositive: Boolean,
) {
    HandledCard(
        borderColor = if (isPositive) {
            MaterialTheme.colorScheme.outlineVariant
        } else {
            FlagshipError.copy(alpha = 0.5f)
        },
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = if (isPositive) MaterialTheme.colorScheme.primary else FlagshipError,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
