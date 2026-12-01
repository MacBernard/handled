package com.macbernardsoft.handled.ui.onboarding

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.macbernardsoft.handled.data.OnboardingPreferences
import com.macbernardsoft.handled.signals.ExactAlarmMode
import com.macbernardsoft.handled.signals.HandledPermission
import com.macbernardsoft.handled.signals.HandledPermissionInspector
import com.macbernardsoft.handled.signals.PRIVACY_PROMISE_VERBATIM
import com.macbernardsoft.handled.signals.PermissionsSnapshot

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
        // Clear skipped marker automatically if user later granted the permission.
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

    Scaffold(
        modifier = modifier.fillMaxSize(),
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
                        text = "Step ${currentStep + 1} of $TOTAL_STEPS",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (currentStep > 0) {
                        TextButton(onClick = { currentStep = (currentStep - 1).coerceAtLeast(0) }) {
                            Text("Back")
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                LinearProgressIndicator(
                    progress = { (currentStep + 1).toFloat() / TOTAL_STEPS.toFloat() },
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
                    Button(
                        onClick = { currentStep = 1 },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Get started")
                    }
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
                    Button(
                        onClick = {
                            preferences.setOnboardingCompleted(true)
                            onFinished()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Enter Handled")
                    }
                }
            }
        }
    }
}

@Composable
private fun WelcomeStepContent() {
    Text(
        text = "Welcome to Handled",
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.SemiBold,
    )
    Spacer(modifier = Modifier.height(16.dp))
    Text(
        text = "Handled reads incoming message notifications, your calendar, and (later) email, then schedules commitments and reminds you automatically — without asking you to type.",
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurface,
    )
    Spacer(modifier = Modifier.height(24.dp))
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "What we will ask next",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            HandledPermission.onboardingOrder.forEachIndexed { index, permission ->
                Text(
                    text = "${index + 1}. ${permission.title}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = "Every permission is optional to skip, though skipping runs Handled in degraded mode and shows what is affected in Diagnostics.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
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
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (isGranted) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.secondaryContainer
        },
    ) {
        Text(
            text = if (isGranted) "Permission $stepIndex of 5 · Verified" else "Permission $stepIndex of 5",
            style = MaterialTheme.typography.labelMedium,
            color = if (isGranted) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSecondaryContainer
            },
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }

    Spacer(modifier = Modifier.height(16.dp))

    Text(
        text = permission.title,
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.SemiBold,
    )

    Spacer(modifier = Modifier.height(12.dp))

    Text(
        text = permission.oneSentenceReason,
        style = MaterialTheme.typography.bodyLarge,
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

        Button(
            onClick = onPrimaryAction,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(primaryLabel)
        }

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
                Text(skipLabel)
            }
        }
    }
}

@Composable
private fun PrivacyPromiseStepContent(snapshot: PermissionsSnapshot) {
    Text(
        text = "Your privacy promise",
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.SemiBold,
    )

    Spacer(modifier = Modifier.height(20.dp))

    Card(
        modifier = Modifier.fillMaxWidth(),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
        ),
    ) {
        Text(
            text = PRIVACY_PROMISE_VERBATIM,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(20.dp),
        )
    }

    Spacer(modifier = Modifier.height(20.dp))

    if (snapshot.isDegraded) {
        StatusNoticeCard(
            title = "Starting in degraded mode (${snapshot.missingCount} permission(s) missing)",
            body = "You can inspect every permission and grant any missing ones anytime from Diagnostics.",
            isPositive = false,
        )
    } else {
        StatusNoticeCard(
            title = "All permissions granted",
            body = "Handled is ready to watch signals and schedule reminders locally on this phone.",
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
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (isPositive) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.errorContainer
            },
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (isPositive) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onErrorContainer
                },
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isPositive) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onErrorContainer
                },
            )
        }
    }
}
