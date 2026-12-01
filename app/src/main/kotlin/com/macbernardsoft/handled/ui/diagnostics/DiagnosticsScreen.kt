package com.macbernardsoft.handled.ui.diagnostics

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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.macbernardsoft.handled.data.OnboardingPreferences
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(
    onBack: () -> Unit,
    onRestartOnboarding: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val preferences = remember(context) { OnboardingPreferences(context) }

    var snapshot by remember {
        mutableStateOf(
            HandledPermissionInspector.inspect(context, preferences.getSkippedPermissions()),
        )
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
