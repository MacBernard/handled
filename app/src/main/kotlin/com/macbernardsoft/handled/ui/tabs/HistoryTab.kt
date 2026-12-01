package com.macbernardsoft.handled.ui.tabs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.macbernardsoft.handled.data.ExtractionLogEntity
import com.macbernardsoft.handled.ui.components.EchoSourcePill
import com.macbernardsoft.handled.ui.components.LiquidGlassCard
import com.macbernardsoft.handled.ui.theme.EchoAmber
import com.macbernardsoft.handled.ui.theme.EchoCoral
import com.macbernardsoft.handled.ui.theme.EchoLime
import com.macbernardsoft.handled.ui.theme.EchoMuted
import com.macbernardsoft.handled.ui.theme.EchoPaper
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

@Composable
fun HistoryTab(
    logs: List<ExtractionLogEntity>,
    headerContent: @Composable (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (headerContent != null) {
            item(key = "history_header") {
                headerContent()
            }
        }

        if (logs.isEmpty()) {
            item(key = "empty_history") {
                LiquidGlassCard {
                    Text(
                        text = "No extraction log entries yet",
                        style = MaterialTheme.typography.titleLarge,
                        color = EchoPaper,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Every notification Handled evaluates is logged locally with its confidence score, tier, and outcome so you can calibrate thresholds honestly.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = EchoMuted,
                    )
                }
            }
        } else {
            items(logs, key = { it.id }) { row ->
                ExtractionLogRow(row = row)
            }
        }
    }
}

@Composable
private fun ExtractionLogRow(row: ExtractionLogEntity) {
    val timeText = remember(row.createdAt) {
        DateTimeFormatter.ofPattern("MMM d, HH:mm")
            .withZone(ZoneId.systemDefault())
            .format(Instant.ofEpochMilli(row.createdAt))
    }
    val pct = (row.confidence * 100f).roundToInt()

    val outcomeAccent = when (row.outcome) {
        ExtractionLogEntity.OUTCOME_CONFIRMED,
        ExtractionLogEntity.OUTCOME_COMPLETED,
        -> EchoLime
        ExtractionLogEntity.OUTCOME_VETOED -> EchoCoral
        ExtractionLogEntity.OUTCOME_PROVISIONAL -> EchoAmber
        else -> EchoMuted
    }

    LiquidGlassCard(
        accentGlow = row.outcome == ExtractionLogEntity.OUTCOME_CONFIRMED ||
            row.outcome == ExtractionLogEntity.OUTCOME_COMPLETED,
        warningGlow = row.outcome == ExtractionLogEntity.OUTCOME_VETOED,
        contentPadding = 14.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${row.sender} · $timeText",
                style = MaterialTheme.typography.labelMedium,
                color = EchoMuted,
                modifier = Modifier.weight(1f),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                EchoSourcePill(primary = "$pct%", accentColor = EchoPaper)
                EchoSourcePill(primary = row.outcome, accentColor = outcomeAccent)
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = row.inputText,
            style = MaterialTheme.typography.bodyMedium,
            color = EchoPaper,
        )

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = row.reasoning,
            style = MaterialTheme.typography.bodySmall,
            color = EchoMuted,
        )
    }
}
