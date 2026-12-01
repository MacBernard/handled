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
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.macbernardsoft.handled.data.AllowedPackageEntity
import com.macbernardsoft.handled.data.HandledSettings
import com.macbernardsoft.handled.ui.components.EchoLimePillButton
import com.macbernardsoft.handled.ui.components.LiquidGlassCard
import com.macbernardsoft.handled.ui.theme.EchoLime
import com.macbernardsoft.handled.ui.theme.EchoLine
import com.macbernardsoft.handled.ui.theme.EchoMuted
import com.macbernardsoft.handled.ui.theme.EchoPaper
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
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "thresholds_card") {
            LiquidGlassCard(accentGlow = true) {
                Text(
                    text = "Autonomy confidence tiers",
                    style = MaterialTheme.typography.titleLarge,
                    color = EchoPaper,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = String.format(
                        Locale.US,
                        "Ignore < %.2f  ·  Ask %.2f–%.2f  ·  Auto ≥ %.2f",
                        settings.provisionalThreshold,
                        settings.provisionalThreshold,
                        (settings.autoConfirmThreshold - 0.01f).coerceAtLeast(settings.provisionalThreshold),
                        settings.autoConfirmThreshold,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = EchoLime,
                )

                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = String.format(
                        Locale.US,
                        "Provisional threshold: %.2f (default 0.40)",
                        settings.provisionalThreshold,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = EchoPaper,
                )
                Slider(
                    value = settings.provisionalThreshold,
                    onValueChange = onProvisionalThresholdChange,
                    valueRange = 0.15f..0.75f,
                    steps = 11,
                    colors = SliderDefaults.colors(
                        thumbColor = EchoLime,
                        activeTrackColor = EchoLime,
                    ),
                )

                Text(
                    text = String.format(
                        Locale.US,
                        "Auto-confirm threshold: %.2f (default 0.80)",
                        settings.autoConfirmThreshold,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = EchoPaper,
                )
                Slider(
                    value = settings.autoConfirmThreshold,
                    onValueChange = onAutoConfirmThresholdChange,
                    valueRange = 0.50f..0.95f,
                    steps = 8,
                    colors = SliderDefaults.colors(
                        thumbColor = EchoLime,
                        activeTrackColor = EchoLime,
                    ),
                )
            }
        }

        item(key = "modes_card") {
            LiquidGlassCard {
                Text(
                    text = "Scheduling & engine",
                    style = MaterialTheme.typography.titleLarge,
                    color = EchoPaper,
                )
                Spacer(modifier = Modifier.height(12.dp))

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
                            color = EchoPaper,
                        )
                        Text(
                            text = if (settings.askBeforeScheduling) {
                                "On (default): ambiguous items send a one-tap Yes/Change/Dismiss prompt."
                            } else {
                                "Silent mode: all items above the provisional threshold schedule silently."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = EchoMuted,
                        )
                    }
                    Switch(
                        checked = settings.askBeforeScheduling,
                        onCheckedChange = onAskBeforeSchedulingChange,
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = EchoLine)
                Spacer(modifier = Modifier.height(10.dp))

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
                            color = EchoPaper,
                        )
                        Text(
                            text = "Feature flag for MediaPipe LLM Inference; falls back to RuleBasedExtractor until model is installed.",
                            style = MaterialTheme.typography.bodySmall,
                            color = EchoMuted,
                        )
                    }
                    Switch(
                        checked = settings.useOnDeviceModel,
                        onCheckedChange = onUseOnDeviceModelChange,
                    )
                }
            }
        }

        item(key = "allowlist_header") {
            Text(
                text = "NOTIFICATION ALLOWLIST",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = EchoLime,
            )
        }

        items(allowedPackages, key = { it.packageName }) { pkg ->
            LiquidGlassCard(contentPadding = 12.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = if (pkg.isDefaultSms) "${pkg.label} (Default SMS)" else pkg.label,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            color = EchoPaper,
                        )
                        Text(
                            text = pkg.packageName,
                            style = MaterialTheme.typography.bodySmall,
                            color = EchoMuted,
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
            LiquidGlassCard {
                Text(
                    text = "Add custom app package",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = EchoPaper,
                )
                Spacer(modifier = Modifier.height(8.dp))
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
                Spacer(modifier = Modifier.height(10.dp))
                EchoLimePillButton(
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
            LiquidGlassCard {
                Text(
                    text = "Diagnostics & utilities",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = EchoPaper,
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onTriggerBriefingNow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Send 7 AM morning briefing now (preview)", color = EchoLime)
                }
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedButton(
                    onClick = onOpenDiagnostics,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Permission Diagnostics", color = EchoPaper)
                }
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedButton(
                    onClick = onOpenDebugSignals,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Debug: Last 50 Captured Signals", color = EchoPaper)
                }
            }
        }
    }
}
