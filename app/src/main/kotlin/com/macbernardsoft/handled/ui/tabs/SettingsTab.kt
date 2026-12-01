package com.macbernardsoft.handled.ui.tabs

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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
    onUseOnDeviceModelChange: (Boolean) -> Unit,
    onTogglePackage: (String, Boolean) -> Unit,
    onAddPackage: (String, String) -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenDebugSignals: () -> Unit,
    onTriggerBriefingNow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var newPackageInput by remember { mutableStateOf("") }
    var newLabelInput by remember { mutableStateOf("") }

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
                    text = "Scheduling & lock screen",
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
