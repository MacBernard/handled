package com.macbernardsoft.handled.ui.tabs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.macbernardsoft.handled.data.AllowedPackageEntity
import com.macbernardsoft.handled.data.HandledSettings
import java.util.Locale

@Composable
fun SettingsTab(
    settings: HandledSettings,
    allowedPackages: List<AllowedPackageEntity>,
    onProvisionalThresholdChange: (Float) -> Unit,
    onAutoConfirmThresholdChange: (Float) -> Unit,
    onAskBeforeSchedulingChange: (Boolean) -> Unit,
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
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "thresholds_card") {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Autonomy confidence tiers",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = String.format(
                            Locale.US,
                            "Ignore < %.2f  ·  Ask %.2f–%.2f  ·  Auto ≥ %.2f",
                            settings.provisionalThreshold,
                            settings.provisionalThreshold,
                            (settings.autoConfirmThreshold - 0.01f).coerceAtLeast(settings.provisionalThreshold),
                            settings.autoConfirmThreshold,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )

                    Text(
                        text = String.format(
                            Locale.US,
                            "Provisional threshold: %.2f (default 0.40)",
                            settings.provisionalThreshold,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Slider(
                        value = settings.provisionalThreshold,
                        onValueChange = onProvisionalThresholdChange,
                        valueRange = 0.15f..0.75f,
                        steps = 11,
                    )

                    Text(
                        text = String.format(
                            Locale.US,
                            "Auto-confirm threshold: %.2f (default 0.80)",
                            settings.autoConfirmThreshold,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Slider(
                        value = settings.autoConfirmThreshold,
                        onValueChange = onAutoConfirmThresholdChange,
                        valueRange = 0.50f..0.95f,
                        steps = 8,
                    )
                }
            }
        }

        item(key = "modes_card") {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "Scheduling & engine",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = "Ask before scheduling",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = if (settings.askBeforeScheduling) {
                                    "On (default): ambiguous items send a one-tap Yes/Change/Dismiss prompt."
                                } else {
                                    "Silent mode: all items above the provisional threshold schedule silently."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = settings.askBeforeScheduling,
                            onCheckedChange = onAskBeforeSchedulingChange,
                        )
                    }

                    HorizontalDivider()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = "On-device Gemma extractor (Phase 2 stub)",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = "Feature flag for MediaPipe LLM Inference; safely falls back to RuleBasedExtractor until model is installed.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = settings.useOnDeviceModel,
                            onCheckedChange = onUseOnDeviceModelChange,
                        )
                    }
                }
            }
        }

        item(key = "allowlist_header") {
            Text(
                text = "Notification package allowlist",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }

        items(allowedPackages, key = { it.packageName }) { pkg ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = if (pkg.isDefaultSms) "${pkg.label} (Default SMS)" else pkg.label,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = pkg.packageName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = pkg.enabled,
                        onCheckedChange = { enabled -> onTogglePackage(pkg.packageName, enabled) },
                    )
                }
            }
        }

        item(key = "add_package_card") {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Add custom app package",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    OutlinedTextField(
                        value = newPackageInput,
                        onValueChange = { newPackageInput = it },
                        label = { Text("Package name (e.g. com.slack)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = newLabelInput,
                        onValueChange = { newLabelInput = it },
                        label = { Text("Display name (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = {
                            val trimmedPkg = newPackageInput.trim()
                            if (trimmedPkg.contains('.')) {
                                val label = newLabelInput.trim().ifEmpty { trimmedPkg }
                                onAddPackage(trimmedPkg, label)
                                newPackageInput = ""
                                newLabelInput = ""
                            }
                        },
                        enabled = newPackageInput.trim().contains('.'),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Add to allowlist")
                    }
                }
            }
        }

        item(key = "tools_card") {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Diagnostics & utilities",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    OutlinedButton(
                        onClick = onTriggerBriefingNow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Send 7 AM morning briefing now (preview)")
                    }
                    OutlinedButton(
                        onClick = onOpenDiagnostics,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Permission Diagnostics")
                    }
                    OutlinedButton(
                        onClick = onOpenDebugSignals,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Debug: Last 50 Captured Signals")
                    }
                }
            }
        }
    }
}
