package com.macbernardsoft.handled.ui.tabs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.macbernardsoft.handled.extract.WeeklyPrecisionSummary
import com.macbernardsoft.handled.ui.components.HandledCard
import com.macbernardsoft.handled.ui.components.HandledPrimaryButton
import com.macbernardsoft.handled.ui.components.HandledSecondaryButton
import com.macbernardsoft.handled.ui.components.TabularStatItem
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

    HandledCard(modifier = modifier) {
        Text(
            text = "Trailing 7-day precision",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TabularStatItem(label = "precision", value = precisionLabel, accentValue = true)
            TabularStatItem(label = "raised", value = summary.raisedCount.toString().padStart(2, '0'))
            TabularStatItem(label = "vetoes", value = summary.vetoedCount.toString().padStart(2, '0'))
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "${summary.acceptedCount} confirmed/done of ${summary.raisedCount} raised · ${summary.manualCaptureCount} manual (${summary.linkedManualCount} linked) · ${summary.ignoredCount} ignored",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = "Weekly threshold advice",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = summary.recommendation,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (summary.suggestedProvisionalThreshold != null || summary.suggestedAutoConfirmThreshold != null) {
            Spacer(modifier = Modifier.height(6.dp))
            val hint = buildList {
                summary.suggestedProvisionalThreshold?.let {
                    add(String.format(Locale.US, "Suggested Provisional: %.2f", it))
                }
                summary.suggestedAutoConfirmThreshold?.let {
                    add(String.format(Locale.US, "Suggested Auto-confirm: %.2f", it))
                }
            }.joinToString(" · ")
            Text(
                text = "$hint (manual adjustment only)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HandledPrimaryButton(
                text = "Export JSONL",
                onClick = onExportJsonl,
                modifier = Modifier.weight(1f),
            )
            HandledSecondaryButton(
                text = "+ Quick capture",
                onClick = onOpenQuickCapture,
                modifier = Modifier.weight(1f),
            )
        }

        if (!lastExportStatus.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = lastExportStatus,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
