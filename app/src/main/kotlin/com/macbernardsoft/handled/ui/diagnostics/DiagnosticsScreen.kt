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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.macbernardsoft.handled.data.OnboardingPreferences
import com.macbernardsoft.handled.signals.HandledPermission
import com.macbernardsoft.handled.signals.HandledPermissionInspector
import com.macbernardsoft.handled.signals.PRIVACY_PROMISE_VERBATIM
import com.macbernardsoft.handled.signals.PermissionDiagnostic
import com.macbernardsoft.handled.signals.PermissionGrantState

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
        topBar = {
            TopAppBar(
                title = { Text("Diagnostics") },
                navigationIcon = {
                    TextButton(onClick = onBack) {
                        Text("Back")
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = if (snapshot.isDegraded) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                ),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = if (snapshot.isDegraded) {
                            "Running in degraded mode"
                        } else {
                            "All permissions granted"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (snapshot.isDegraded) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        },
                    )
                    Text(
                        text = if (snapshot.isDegraded) {
                            "${snapshot.missingCount} of ${snapshot.diagnostics.size} permissions are not active. Grant any item below to restore full zero-entry scheduling."
                        } else {
                            "All 5 permissions are active. Signal capture and exact reminders are ready."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (snapshot.isDegraded) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        },
                    )
                }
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

            Spacer(modifier = Modifier.height(4.dp))

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                ),
            ) {
                Text(
                    text = PRIVACY_PROMISE_VERBATIM,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }

            OutlinedButton(
                onClick = {
                    preferences.setOnboardingCompleted(false)
                    onRestartOnboarding()
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Run onboarding flow again")
            }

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

    Card(
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = diagnostic.permission.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (diagnostic.isGranted) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.errorContainer
                    },
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (diagnostic.isGranted) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onErrorContainer
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            Text(
                text = diagnostic.permission.oneSentenceReason,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text(
                text = diagnostic.detail,
                style = MaterialTheme.typography.bodySmall,
                color = if (diagnostic.isGranted) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.error
                },
            )

            if (!diagnostic.isGranted) {
                Button(
                    onClick = onFix,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    val label = when (diagnostic.permission) {
                        HandledPermission.NOTIFICATION_LISTENER,
                        HandledPermission.SCHEDULE_EXACT_ALARM,
                        -> "Open Settings"
                        else -> "Grant Permission"
                    }
                    Text(label)
                }
            }
        }
    }
}
