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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.macbernardsoft.handled.data.ExtractionLogEntity
import com.macbernardsoft.handled.data.ScheduledEntryEntity
import com.macbernardsoft.handled.schedule.HandledNotifier
import com.macbernardsoft.handled.ui.components.EchoLimePillButton
import com.macbernardsoft.handled.ui.components.EchoSourcePill
import com.macbernardsoft.handled.ui.components.FoldableReasoningDisclosure
import com.macbernardsoft.handled.ui.components.InlineStatusLine
import com.macbernardsoft.handled.ui.components.LiquidGlassCard
import com.macbernardsoft.handled.ui.components.StreamingExplanationText
import com.macbernardsoft.handled.ui.theme.EchoAmber
import com.macbernardsoft.handled.ui.theme.EchoLime
import com.macbernardsoft.handled.ui.theme.EchoMuted
import com.macbernardsoft.handled.ui.theme.EchoPaper
import kotlin.math.roundToInt

@Composable
fun ReviewTab(
    provisionalEntries: List<ScheduledEntryEntity>,
    logByEntryId: Map<Long, ExtractionLogEntity>,
    onConfirm: (ScheduledEntryEntity) -> Unit,
    onChangeTime: (ScheduledEntryEntity) -> Unit,
    onDismissVeto: (ScheduledEntryEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "review_status") {
            InlineStatusLine(
                text = if (provisionalEntries.isEmpty()) {
                    "one-tap review queue clear"
                } else {
                    "${provisionalEntries.size} ambiguous commitment(s) waiting for one tap"
                },
                dotColor = if (provisionalEntries.isEmpty()) EchoLime else EchoAmber,
            )
        }

        if (provisionalEntries.isEmpty()) {
            item(key = "empty_review") {
                LiquidGlassCard {
                    Text(
                        text = "Nothing waiting for review",
                        style = MaterialTheme.typography.titleLarge,
                        color = EchoPaper,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "When a message lands between your provisional and auto-confirm thresholds, Handled streams a quick one-tap question here so you can confirm, change time, or veto.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = EchoMuted,
                    )
                }
            }
        } else {
            items(provisionalEntries, key = { it.id }) { entry ->
                ProvisionalEntryCard(
                    entry = entry,
                    log = logByEntryId[entry.id],
                    onConfirm = { onConfirm(entry) },
                    onChangeTime = { onChangeTime(entry) },
                    onDismissVeto = { onDismissVeto(entry) },
                )
            }
        }
    }
}

@Composable
private fun ProvisionalEntryCard(
    entry: ScheduledEntryEntity,
    log: ExtractionLogEntity?,
    onConfirm: () -> Unit,
    onChangeTime: () -> Unit,
    onDismissVeto: () -> Unit,
) {
    val timeLabel = remember(entry.scheduledFor) {
        HandledNotifier.formatHumanTime(entry.scheduledFor)
    }
    val pct = (entry.confidence * 100f).roundToInt()
    val sourceApp = when (log?.packageName) {
        "com.whatsapp" -> "WhatsApp"
        "com.whatsapp.w4b" -> "WhatsApp Business"
        "org.telegram.messenger" -> "Telegram"
        "com.facebook.orca" -> "Messenger"
        else -> "Message"
    }

    val explanation = remember(entry.person, timeLabel, entry.title) {
        "Schedule ${entry.person} for $timeLabel based on \"${entry.title}\"?"
    }

    LiquidGlassCard(accentGlow = true) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EchoSourcePill(primary = sourceApp, secondary = "$pct% confidence", accentColor = EchoLime)
            EchoSourcePill(primary = timeLabel, accentColor = EchoAmber)
        }

        Spacer(modifier = Modifier.height(10.dp))

        StreamingExplanationText(
            fullText = explanation,
            focusWords = listOf(entry.person, timeLabel),
            streamKey = entry.id,
            style = MaterialTheme.typography.titleMedium,
            wordDelayMs = 30L,
        )

        if (log != null && log.reasoning.isNotBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            FoldableReasoningDisclosure(
                reasoning = log.reasoning,
                sourceLabel = "$sourceApp · ${log.engineName}",
                confidencePct = pct,
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EchoLimePillButton(
                text = "Yes",
                onClick = onConfirm,
            )
            OutlinedButton(onClick = onChangeTime) {
                Text("Change", color = EchoPaper)
            }
            TextButton(onClick = onDismissVeto) {
                Text("Dismiss", color = EchoMuted)
            }
        }
    }
}
