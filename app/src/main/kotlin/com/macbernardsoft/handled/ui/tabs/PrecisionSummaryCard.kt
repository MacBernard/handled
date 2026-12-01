package com.macbernardsoft.handled.ui.tabs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.macbernardsoft.handled.extract.WeeklyPrecisionSummary
import com.macbernardsoft.handled.ui.components.EchoLimePillButton
import com.macbernardsoft.handled.ui.components.InlineStatusLine
import com.macbernardsoft.handled.ui.components.LiquidGlassCard
import com.macbernardsoft.handled.ui.components.OdometerStat
import com.macbernardsoft.handled.ui.theme.EchoAmber
import com.macbernardsoft.handled.ui.theme.EchoCoral
import com.macbernardsoft.handled.ui.theme.EchoLime
import com.macbernardsoft.handled.ui.theme.EchoLine
import com.macbernardsoft.handled.ui.theme.EchoMuted
import com.macbernardsoft.handled.ui.theme.EchoPaper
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

    LiquidGlassCard(
        modifier = modifier.fillMaxWidth(),
        accentGlow = true,
    ) {
        InlineStatusLine(
            text = "trailing 7-day precision loop · local log only",
            dotColor = EchoLime,
        )

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            OdometerStat(
                valueText = precisionLabel,
                label = "precision",
                accentColor = EchoLime,
            )
            OdometerStat(
                valueText = summary.raisedCount.toString().padStart(2, '0'),
                label = "raised (7d)",
                accentColor = EchoPaper,
            )
            OdometerStat(
                valueText = summary.vetoedCount.toString().padStart(2, '0'),
                label = "vetoes",
                accentColor = if (summary.vetoedCount > 0) EchoCoral else EchoMuted,
            )
            OdometerStat(
                valueText = summary.manualCaptureCount.toString().padStart(2, '0'),
                label = "manual",
                accentColor = if (summary.manualCaptureCount > 0) EchoAmber else EchoMuted,
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = "${summary.acceptedCount} confirmed/done of ${summary.raisedCount} raised · ${summary.linkedManualCount} manual linked to signals · ${summary.ignoredCount} ignored",
            style = MaterialTheme.typography.bodySmall,
            color = EchoMuted,
        )

        Spacer(modifier = Modifier.height(10.dp))
        HorizontalDivider(color = EchoLine)
        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = "Weekly threshold advice (manual only)",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = EchoPaper,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = summary.recommendation,
            style = MaterialTheme.typography.bodySmall,
            color = EchoMuted,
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
            }.joinToString("  ·  ")
            Text(
                text = "$hint (never applied automatically)",
                style = MaterialTheme.typography.labelSmall,
                color = EchoLime,
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            EchoLimePillButton(
                text = "Export JSONL",
                onClick = onExportJsonl,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(
                onClick = onOpenQuickCapture,
                modifier = Modifier.weight(1f),
            ) {
                Text("+ Quick capture", color = EchoPaper)
            }
        }

        if (!lastExportStatus.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = lastExportStatus,
                style = MaterialTheme.typography.bodySmall,
                color = EchoLime,
            )
        }
    }
}
