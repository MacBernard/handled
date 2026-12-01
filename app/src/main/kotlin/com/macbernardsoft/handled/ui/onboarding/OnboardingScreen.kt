package com.macbernardsoft.handled.ui.onboarding

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.macbernardsoft.handled.data.OnboardingPreferences
import com.macbernardsoft.handled.signals.ExactAlarmMode
import com.macbernardsoft.handled.signals.HandledPermission
import com.macbernardsoft.handled.signals.HandledPermissionInspector
import com.macbernardsoft.handled.signals.PRIVACY_PROMISE_VERBATIM
import com.macbernardsoft.handled.signals.PermissionsSnapshot
import com.macbernardsoft.handled.ui.components.EchoFluidOrbBackdrop
import com.macbernardsoft.handled.ui.components.EchoLimePillButton
import com.macbernardsoft.handled.ui.components.EchoSourcePill
import com.macbernardsoft.handled.ui.components.HoldToConfirmRingButton
import com.macbernardsoft.handled.ui.components.LiquidGlassCard
import com.macbernardsoft.handled.ui.theme.CoddyRoundFontFamily
import com.macbernardsoft.handled.ui.theme.EchoAmber
import com.macbernardsoft.handled.ui.theme.EchoCoral
import com.macbernardsoft.handled.ui.theme.EchoInk
import com.macbernardsoft.handled.ui.theme.EchoLime
import com.macbernardsoft.handled.ui.theme.EchoMuted
import com.macbernardsoft.handled.ui.theme.EchoPaper

private const val TOTAL_STEPS = 7 // 0 = Welcome, 1..5 = Permissions, 6 = Privacy Promise

@Composable
fun OnboardingScreen(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val preferences = remember(context) { OnboardingPreferences(context) }

    var currentStep by rememberSaveable { mutableIntStateOf(0) }
    var skippedPermissions by remember { mutableStateOf(preferences.getSkippedPermissions()) }
    var snapshot by remember {
        mutableStateOf(HandledPermissionInspector.inspect(context, skippedPermissions))
    }
    var lastRequestedPermission by remember { mutableStateOf<HandledPermission?>(null) }
    var listenerNeedsConfirmation by rememberSaveable { mutableStateOf(false) }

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
            if (granted && currentStep in 1..5) {
                currentStep += 1
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(EchoInk),
    ) {
        EchoFluidOrbBackdrop(
            modifier = Modifier
                .fillMaxWidth()
                .height(300.dp)
                .align(Alignment.TopEnd),
        )

        Scaffold(
            containerColor = Color.Transparent,
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 24.dp, vertical = 20.dp),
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
                            fontFamily = CoddyRoundFontFamily,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 20.sp,
                            color = EchoLime,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Step ${currentStep + 1} / $TOTAL_STEPS",
                                style = MaterialTheme.typography.labelMedium,
                                color = EchoMuted,
                            )
                            if (currentStep > 0) {
                                TextButton(onClick = { currentStep = (currentStep - 1).coerceAtLeast(0) }) {
                                    Text("Back", color = EchoPaper)
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    LinearProgressIndicator(
                        progress = { (currentStep + 1).toFloat() / TOTAL_STEPS.toFloat() },
                        color = EchoLime,
                        trackColor = Color.White.copy(alpha = 0.08f),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Spacer(modifier = Modifier.height(28.dp))

                    when (currentStep) {
                        0 -> WelcomeStepContent()
                        in 1..5 -> {
                            val permission = HandledPermission.onboardingOrder[currentStep - 1]
                            val diagnostic = snapshot.diagnosticFor(permission)
                            PermissionStepContent(
                                stepIndex = currentStep,
                                permission = permission,
                                isGranted = diagnostic.isGranted,
                                exactAlarmMode = snapshot.exactAlarmMode,
                                listenerNeedsConfirmation =
                                    permission == HandledPermission.NOTIFICATION_LISTENER &&
                                        listenerNeedsConfirmation &&
                                        !diagnostic.isGranted,
                            )
                        }
                        else -> PrivacyPromiseStepContent(snapshot = snapshot)
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                when (currentStep) {
                    0 -> {
                        EchoLimePillButton(
                            text = "Get started",
                            onClick = { currentStep = 1 },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    in 1..5 -> {
                        val permission = HandledPermission.onboardingOrder[currentStep - 1]
                        val isGranted = snapshot.diagnosticFor(permission).isGranted

                        PermissionStepActions(
                            permission = permission,
                            isGranted = isGranted,
                            onPrimaryAction = {
                                if (isGranted) {
                                    preferences.clearSkipped(permission)
                                    refreshSnapshot()
                                    currentStep += 1
                                } else {
                                    when (permission) {
                                        HandledPermission.POST_NOTIFICATIONS -> {
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                                lastRequestedPermission = permission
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
                                            lastRequestedPermission = permission
                                            runtimePermissionLauncher.launch(Manifest.permission.READ_CALL_LOG)
                                        }
                                        HandledPermission.READ_CALENDAR -> {
                                            lastRequestedPermission = permission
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
                                preferences.markSkipped(permission)
                                listenerNeedsConfirmation = false
                                refreshSnapshot()
                                currentStep += 1
                            },
                        )
                    }
                    else -> {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            HoldToConfirmRingButton(
                                idleLabel = "HOLD",
                                onConfirmed = {
                                    preferences.setOnboardingCompleted(true)
                                    onFinished()
                                },
                            )
                            TextButton(
                                onClick = {
                                    preferences.setOnboardingCompleted(true)
                                    onFinished()
                                },
                            ) {
                                Text("Or tap to enter Handled immediately", color = EchoMuted)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WelcomeStepContent() {
    Text(
        text = "Zero-entry scheduling.",
        style = MaterialTheme.typography.headlineLarge,
        color = EchoPaper,
    )
    Spacer(modifier = Modifier.height(14.dp))
    Text(
        text = "Handled reads incoming message notifications, your calendar, and (later) email, then schedules commitments and reminds you automatically — without asking you to type.",
        style = MaterialTheme.typography.bodyLarge,
        color = EchoMuted,
    )
    Spacer(modifier = Modifier.height(22.dp))
    LiquidGlassCard(accentGlow = true) {
        Text(
            text = "What we will ask next",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = EchoLime,
        )
        Spacer(modifier = Modifier.height(10.dp))
        HandledPermission.onboardingOrder.forEachIndexed { index, permission ->
            Text(
                text = "0${index + 1} · ${permission.title}",
                style = MaterialTheme.typography.bodyMedium,
                color = EchoPaper,
            )
            Spacer(modifier = Modifier.height(6.dp))
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Any permission can be skipped; skipped items run in degraded mode and stay visible in Diagnostics.",
            style = MaterialTheme.typography.bodySmall,
            color = EchoMuted,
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
    EchoSourcePill(
        primary = "Permission $stepIndex of 5",
        secondary = if (isGranted) "verified" else "required for full mode",
        accentColor = if (isGranted) EchoLime else EchoAmber,
    )

    Spacer(modifier = Modifier.height(16.dp))

    Text(
        text = permission.title,
        style = MaterialTheme.typography.headlineMedium,
        color = EchoPaper,
    )

    Spacer(modifier = Modifier.height(12.dp))

    Text(
        text = permission.oneSentenceReason,
        style = MaterialTheme.typography.bodyLarge,
        color = EchoMuted,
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

        EchoLimePillButton(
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
            OutlinedButton(
                onClick = onSkip,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(skipLabel, color = EchoMuted)
            }
        }
    }
}

@Composable
private fun PrivacyPromiseStepContent(snapshot: PermissionsSnapshot) {
    Text(
        text = "Your privacy promise",
        style = MaterialTheme.typography.headlineMedium,
        color = EchoPaper,
    )

    Spacer(modifier = Modifier.height(18.dp))

    LiquidGlassCard(accentGlow = true) {
        Text(
            text = PRIVACY_PROMISE_VERBATIM,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = EchoLime,
        )
    }

    Spacer(modifier = Modifier.height(16.dp))

    if (snapshot.isDegraded) {
        StatusNoticeCard(
            title = "Starting in degraded mode (${snapshot.missingCount} permission(s) missing)",
            body = "You can inspect every permission and grant missing ones anytime from Diagnostics.",
            isPositive = false,
        )
    } else {
        StatusNoticeCard(
            title = "All 5 permissions verified",
            body = "Hold the depth ring below to seal local consent and enter Handled.",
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
    LiquidGlassCard(
        accentGlow = isPositive,
        warningGlow = !isPositive,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = if (isPositive) EchoLime else EchoCoral,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = EchoPaper,
        )
    }
}
