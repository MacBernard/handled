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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import com.macbernardsoft.handled.data.ExtractionLogEntity
import com.macbernardsoft.handled.data.ScheduledEntryEntity
import com.macbernardsoft.handled.schedule.HandledNotifier
import com.macbernardsoft.handled.schedule.ScheduleGrouping
import com.macbernardsoft.handled.ui.components.HandledCard
import com.macbernardsoft.handled.ui.components.HandledChip
import com.macbernardsoft.handled.ui.components.HandledPrimaryButton
import com.macbernardsoft.handled.ui.components.HandledSecondaryButton
import com.macbernardsoft.handled.ui.components.ReasoningDisclosureChip
import com.macbernardsoft.handled.ui.components.TabularStatItem
import com.macbernardsoft.handled.ui.theme.ConfidenceHighDot
import com.macbernardsoft.handled.ui.theme.ConfidenceLowDot
import com.macbernardsoft.handled.ui.theme.FlagshipError
import kotlin.math.roundToInt

@Composable
fun HomeTab(
    confirmedEntries: List<ScheduledEntryEntity>,
    provisionalCount: Int,
    weeklyCaughtCount: Int,
    logByEntryId: Map<Long, ExtractionLogEntity>,
    isDegraded: Boolean,
    missingPermissionsCount: Int,
    onOpenDiagnostics: () -> Unit,
    onOpenReviewTab: () -> Unit,
    onMarkDone: (ScheduledEntryEntity) -> Unit,
    onChangeTime: (ScheduledEntryEntity) -> Unit,
    onCantMakeIt: (ScheduledEntryEntity) -> Unit,
    onDismiss: (ScheduledEntryEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val sections = remember(confirmedEntries) {
        ScheduleGrouping.groupConfirmedEntries(
            entries = confirmedEntries,
            nowMillis = System.currentTimeMillis(),
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "stats_strip") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TabularStatItem(
                    label = "caught",
                    value = weeklyCaughtCount.toString().padStart(2, '0'),
                    accentValue = false,
                )
                TabularStatItem(
                    label = "scheduled",
                    value = confirmedEntries.size.toString().padStart(2, '0'),
                    accentValue = true,
                )
                TabularStatItem(
                    label = "to review",
                    value = provisionalCount.toString().padStart(2, '0'),
                    accentValue = provisionalCount > 0,
                )
            }
        }

        if (isDegraded) {
            item(key = "degraded_notice") {
                HandledCard(borderColor = FlagshipError.copy(alpha = 0.5f)) {
                    Text(
                        text = "Running in degraded mode ($missingPermissionsCount missing)",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Some signals or exact alarms are paused until permissions are granted.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    TextButton(onClick = onOpenDiagnostics) {
                        Text("Open Diagnostics", color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }

        if (provisionalCount > 0) {
            item(key = "review_callout") {
                HandledCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "$provisionalCount item(s) waiting in Review",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        TextButton(onClick = onOpenReviewTab) {
                            Text("Review", color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }

        if (sections.isEmpty()) {
            item(key = "empty_home") {
                HandledCard {
                    Text(
                        text = "Your schedule is clear",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Handled watches allowed message notifications locally and schedules commitments automatically — zero typing required.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            sections.forEach { section ->
                item(key = "header_${section.title}") {
                    Text(
                        text = section.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                items(section.entries, key = { it.id }) { entry ->
                    ConfirmedEntryCard(
                        entry = entry,
                        log = logByEntryId[entry.id],
                        onMarkDone = { onMarkDone(entry) },
                        onChangeTime = { onChangeTime(entry) },
                        onCantMakeIt = { onCantMakeIt(entry) },
                        onDismiss = { onDismiss(entry) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ConfirmedEntryCard(
    entry: ScheduledEntryEntity,
    log: ExtractionLogEntity?,
    onMarkDone: () -> Unit,
    onChangeTime: () -> Unit,
    onCantMakeIt: () -> Unit,
    onDismiss: () -> Unit,
) {
    val timeLabel = remember(entry.scheduledFor) {
        HandledNotifier.formatHumanTime(entry.scheduledFor)
    }
    val pct = (entry.confidence * 100f).roundToInt()
    val isSnoozedGreyed = entry.reminderState == ScheduledEntryEntity.REMINDER_SNOOZED_IGNORED
    val sourceLabel = remember(log?.packageName, entry.isManualCapture) {
        when {
            entry.isManualCapture -> "Quick Capture"
            log?.packageName == "com.whatsapp" -> "WhatsApp"
            log?.packageName == "com.whatsapp.w4b" -> "WhatsApp Business"
            log?.packageName == "org.telegram.messenger" -> "Telegram"
            log?.packageName == "com.facebook.orca" -> "Messenger"
            !log?.packageName.isNullOrBlank() -> log.packageName.substringAfterLast('.')
            else -> "Local"
        }
    }
    val dotColor = if (pct >= 80) ConfidenceHighDot else ConfidenceLowDot

    HandledCard(
        modifier = Modifier.alpha(if (isSnoozedGreyed) 0.55f else 1f),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HandledChip(
                text = "${entry.person}, $sourceLabel",
                dotColor = dotColor,
            )
            HandledChip(text = timeLabel)
        }

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = entry.title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )

        if (isSnoozedGreyed) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Snoozed · drops silently at start time if untouched",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (log != null && log.reasoning.isNotBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            ReasoningDisclosureChip(
                reasoning = log.reasoning,
                sourceLabel = "$sourceLabel · ${log.engineName}",
                confidencePct = pct,
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HandledPrimaryButton(
                text = "Done",
                onClick = onMarkDone,
            )
            HandledSecondaryButton(
                text = "Change",
                onClick = onChangeTime,
            )
            TextButton(onClick = onCantMakeIt) {
                Text("Can't make it", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = onDismiss) {
                Text("Dismiss", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
