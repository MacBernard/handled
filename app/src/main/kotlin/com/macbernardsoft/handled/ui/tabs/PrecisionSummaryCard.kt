package com.macbernardsoft.handled.ui.tabs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.macbernardsoft.handled.extract.WeeklyPrecisionSummary
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun PrecisionSummaryCard(
    summary: WeeklyPrecisionSummary,
    lastExportStatus: String?,
    onExportJsonl: () -> Unit,
    onOpenQuickCapture: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val precisionLabel = summary.precision?.let { "${(it * 100f).roundToInt()}%" } ?: "—"

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Trailing 7-day precision",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "${summary.acceptedCount} confirmed/done of ${summary.raisedCount} raised · ${summary.vetoedCount} veto(es)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = precisionLabel,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            Text(
                text = "Manual quick captures: ${summary.manualCaptureCount} (${summary.linkedManualCount} linked to a captured signal) · Ignored: ${summary.ignoredCount}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            HorizontalDivider()

            Text(
                text = "Weekly threshold advice (manual only)",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = summary.recommendation,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )

            if (summary.suggestedProvisionalThreshold != null || summary.suggestedAutoConfirmThreshold != null) {
                val hint = buildList {
                    summary.suggestedProvisionalThreshold?.let {
                        add(String.format(Locale.US, "Suggested Provisional: %.2f", it))
                    }
                    summary.suggestedAutoConfirmThreshold?.let {
                        add(String.format(Locale.US, "Suggested Auto-confirm: %.2f", it))
                    }
                }.joinToString("  ·  ")
                Text(
                    text = "$hint (thresholds are never changed automatically)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onExportJsonl,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Export JSONL")
                }
                OutlinedButton(
                    onClick = onOpenQuickCapture,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("+ Quick capture")
                }
            }

            if (!lastExportStatus.isNullOrBlank()) {
                Text(
                    text = lastExportStatus,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}
