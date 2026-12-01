package com.macbernardsoft.handled.ui.tabs

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.macbernardsoft.handled.comm.DraftChannel
import com.macbernardsoft.handled.comm.OutboundDraftSeed
import com.macbernardsoft.handled.data.ExtractionLogEntity
import com.macbernardsoft.handled.data.ScheduledEntryEntity
import com.macbernardsoft.handled.schedule.HandledNotifier
import com.macbernardsoft.handled.ui.components.HandledCard
import com.macbernardsoft.handled.ui.components.HandledChip
import com.macbernardsoft.handled.ui.components.HandledPrimaryButton
import com.macbernardsoft.handled.ui.components.HandledSecondaryButton
import com.macbernardsoft.handled.ui.components.ReasoningDisclosureChip
import com.macbernardsoft.handled.ui.theme.ConfidenceLowDot
import kotlin.math.roundToInt

@Composable
fun ReviewTab(
    provisionalEntries: List<ScheduledEntryEntity>,
    logByEntryId: Map<Long, ExtractionLogEntity>,
    onConfirm: (ScheduledEntryEntity) -> Unit,
    onChangeTime: (ScheduledEntryEntity) -> Unit,
    onDismissVeto: (ScheduledEntryEntity) -> Unit,
    onDraftMessage: (OutboundDraftSeed) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (provisionalEntries.isEmpty()) {
            item(key = "empty_review") {
                HandledCard {
                    Text(
                        text = "Nothing waiting for review",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Ambiguous messages between your provisional and auto-confirm thresholds appear here for one-tap confirmation.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            items(provisionalEntries, key = { it.id }) { entry ->
                val linkedLog = logByEntryId[entry.id]
                ProvisionalEntryCard(
                    entry = entry,
                    log = linkedLog,
                    onConfirm = { onConfirm(entry) },
                    onChangeTime = { onChangeTime(entry) },
                    onDismissVeto = { onDismissVeto(entry) },
                    onDraftMessage = {
                        onDraftMessage(
                            OutboundDraftSeed(
                                activityId = entry.id,
                                activityTitle = entry.title,
                                person = entry.person,
                                startMillis = entry.scheduledFor,
                                location = entry.location,
                                originalSignalText = linkedLog?.inputText,
                                sourcePackage = linkedLog?.packageName,
                                defaultChannel = DraftChannel.REPLY,
                            ),
                        )
                    },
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
    onDraftMessage: () -> Unit,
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

    HandledCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HandledChip(text = "${entry.person}, $sourceApp", dotColor = ConfidenceLowDot)
            HandledChip(text = timeLabel)
        }

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = "${entry.person}, $timeLabel?",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = entry.title,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (log != null && log.reasoning.isNotBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            ReasoningDisclosureChip(
                reasoning = log.reasoning,
                sourceLabel = "$sourceApp · ${log.engineName}",
                confidencePct = pct,
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HandledPrimaryButton(text = "Yes", onClick = onConfirm)
            HandledSecondaryButton(text = "Change", onClick = onChangeTime)
            HandledSecondaryButton(text = "Reply", onClick = onDraftMessage)
            TextButton(onClick = onDismissVeto) {
                Text("Dismiss", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
