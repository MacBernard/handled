package com.macbernardsoft.handled.ui.tabs

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.macbernardsoft.handled.BuildConfig
import com.macbernardsoft.handled.data.AllowedPackageEntity
import com.macbernardsoft.handled.data.HandledSettings
import com.macbernardsoft.handled.ui.components.HandledCard
import com.macbernardsoft.handled.ui.components.HandledPrimaryButton
import com.macbernardsoft.handled.ui.components.HandledSecondaryButton
import java.util.Locale

@Composable
fun SettingsTab(
    settings: HandledSettings,
    allowedPackages: List<AllowedPackageEntity>,
    onProvisionalThresholdChange: (Float) -> Unit,
    onAutoConfirmThresholdChange: (Float) -> Unit,
    onAskBeforeSchedulingChange: (Boolean) -> Unit,
    onLockScreenTodayChange: (Boolean) -> Unit,
    onSmsIngestionChange: (Boolean) -> Unit,
    onUseOnDeviceModelChange: (Boolean) -> Unit,
    onTogglePackage: (String, Boolean) -> Unit,
    onAddPackage: (String, String) -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenDebugSignals: () -> Unit,
    onTriggerBriefingNow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var newPackageInput by remember { mutableStateOf("") }
    var newLabelInput by remember { mutableStateOf("") }
    var showSmsRationaleDialog by remember { mutableStateOf(false) }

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

                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = String.format(Locale.US, "Provisional threshold: %.2f", settings.provisionalThreshold),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Slider(
                    value = settings.provisionalThreshold,
                    onValueChange = onProvisionalThresholdChange,
                    valueRange = 0.15f..0.75f,
                    steps = 11,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                    ),
                )

                Text(
                    text = String.format(Locale.US, "Auto-confirm threshold: %.2f", settings.autoConfirmThreshold),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Slider(
                    value = settings.autoConfirmThreshold,
                    onValueChange = onAutoConfirmThresholdChange,
                    valueRange = 0.50f..0.95f,
                    steps = 8,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                    ),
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

                SettingsToggleRow(
                    title = "Ask before scheduling",
                    subtitle = if (settings.askBeforeScheduling) {
                        "On (default): ambiguous items send a one-tap Yes/Change/Dismiss prompt."
                    } else {
                        "Silent mode: items above the provisional threshold schedule silently."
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
                        title = "Full SMS inbox ingestion (sideload build)",
                        subtitle = "Optional READ_SMS content observer for complete SMS bodies on-device. Disabled in Google Play builds (Play restricts READ_SMS to the default SMS handler).",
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
                    title = "On-device Gemma extractor (Phase 2 stub)",
                    subtitle = "Feature flag for MediaPipe LLM Inference; safely falls back to RuleBasedExtractor.",
                    checked = settings.useOnDeviceModel,
                    onCheckedChange = onUseOnDeviceModelChange,
                )
            }
        }

        item(key = "preview_tip_card") {
            HandledCard {
                Text(
                    text = "Tip for full message capture",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Allow full notification previews (not silent or minimized) for WhatsApp, Telegram, Messenger, Google Messages, and Signal so Android delivers full message bodies to Handled on-device.",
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
                    text = "Diagnostics & utilities",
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
                    text = "Permission Diagnostics",
                    onClick = onOpenDiagnostics,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(8.dp))
                HandledSecondaryButton(
                    text = "Debug: Last 50 Captured Signals",
                    onClick = onOpenDebugSignals,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    if (showSmsRationaleDialog) {
        AlertDialog(
            onDismissRequest = { showSmsRationaleDialog = false },
            title = { Text("Allow SMS inbox access?") },
            text = {
                Text(
                    "Handled can read incoming SMS bodies strictly on-device so commitments in text messages aren't truncated by notification previews. Nothing ever leaves this phone. Note: this optional toggle is available only in sideloaded builds because Google Play restricts READ_SMS to the default SMS app.",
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
