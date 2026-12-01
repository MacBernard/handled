package com.macbernardsoft.handled.ui.tabs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.macbernardsoft.handled.data.ExtractionLogEntity
import com.macbernardsoft.handled.data.ScheduledEntryEntity
import com.macbernardsoft.handled.schedule.HandledNotifier
import com.macbernardsoft.handled.schedule.ScheduleGrouping
import com.macbernardsoft.handled.ui.components.EchoLimePillButton
import com.macbernardsoft.handled.ui.components.EchoSourcePill
import com.macbernardsoft.handled.ui.components.FoldableReasoningDisclosure
import com.macbernardsoft.handled.ui.components.InlineStatusLine
import com.macbernardsoft.handled.ui.components.LiquidGlassCard
import com.macbernardsoft.handled.ui.components.OdometerStat
import com.macbernardsoft.handled.ui.components.StreamingExplanationText
import com.macbernardsoft.handled.ui.theme.EchoAmber
import com.macbernardsoft.handled.ui.theme.EchoCoral
import com.macbernardsoft.handled.ui.theme.EchoLime
import com.macbernardsoft.handled.ui.theme.EchoMuted
import com.macbernardsoft.handled.ui.theme.EchoPaper
import kotlin.math.roundToInt

@Composable
fun HomeTab(
    confirmedEntries: List<ScheduledEntryEntity>,
    provisionalCount: Int,
    weeklyCaughtCount: Int,
    enabledAppCount: Int,
    logByEntryId: Map<Long, ExtractionLogEntity>,
    isDegraded: Boolean,
    missingPermissionsCount: Int,
    onOpenDiagnostics: () -> Unit,
    onOpenReviewTab: () -> Unit,
    onMarkDone: (ScheduledEntryEntity) -> Unit,
    onChangeTime: (ScheduledEntryEntity) -> Unit,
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
        item(key = "pulse_hero") {
            LiquidGlassCard(accentGlow = !isDegraded, warningGlow = isDegraded) {
                InlineStatusLine(
                    text = when {
                        isDegraded -> "degraded · $missingPermissionsCount permission(s) missing"
                        provisionalCount > 0 -> "watching $enabledAppCount apps · $provisionalCount awaiting tap"
                        else -> "watching $enabledAppCount apps locally · zero cloud"
                    },
                    dotColor = when {
                        isDegraded -> EchoCoral
                        provisionalCount > 0 -> EchoAmber
                        else -> EchoLime
                    },
                )

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    OdometerStat(
                        valueText = weeklyCaughtCount.toString().padStart(2, '0'),
                        label = "caught (7d)",
                        accentColor = EchoLime,
                    )
                    OdometerStat(
                        valueText = confirmedEntries.size.toString().padStart(2, '0'),
                        label = "scheduled",
                        accentColor = EchoPaper,
                    )
                    OdometerStat(
                        valueText = provisionalCount.toString().padStart(2, '0'),
                        label = "to review",
                        accentColor = if (provisionalCount > 0) EchoAmber else EchoMuted,
                    )
                }

                if (isDegraded) {
                    Spacer(modifier = Modifier.height(10.dp))
                    TextButton(onClick = onOpenDiagnostics) {
                        Text("Inspect missing permissions in Diagnostics →", color = EchoCoral)
                    }
                } else if (provisionalCount > 0) {
                    Spacer(modifier = Modifier.height(10.dp))
                    TextButton(onClick = onOpenReviewTab) {
                        Text("Open Review queue ($provisionalCount waiting) →", color = EchoLime)
                    }
                }
            }
        }

        if (sections.isEmpty()) {
            item(key = "empty_home") {
                LiquidGlassCard {
                    Text(
                        text = "Your schedule is clear",
                        style = MaterialTheme.typography.titleLarge,
                        color = EchoPaper,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Handled watches allowed message notifications on-device and schedules commitments automatically — zero typing required.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = EchoMuted,
                    )
                }
            }
        } else {
            sections.forEach { section ->
                item(key = "header_${section.title}") {
                    Text(
                        text = section.title.uppercase(),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = EchoLime,
                    )
                }
                items(section.entries, key = { it.id }) { entry ->
                    val log = logByEntryId[entry.id]
                    ConfirmedEntryCard(
                        entry = entry,
                        log = log,
                        onMarkDone = { onMarkDone(entry) },
                        onChangeTime = { onChangeTime(entry) },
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
    onDismiss: () -> Unit,
) {
    val timeLabel = remember(entry.scheduledFor) {
        HandledNotifier.formatHumanTime(entry.scheduledFor)
    }
    val pct = (entry.confidence * 100f).roundToInt()
    val sourceLabel = remember(log?.packageName, entry.isManualCapture) {
        when {
            entry.isManualCapture -> "Quick Capture"
            log?.packageName == "com.whatsapp" -> "WhatsApp"
            log?.packageName == "com.whatsapp.w4b" -> "WhatsApp Business"
            log?.packageName == "org.telegram.messenger" -> "Telegram"
            log?.packageName == "com.facebook.orca" -> "Messenger"
            !log?.packageName.isNullOrBlank() -> log!!.packageName.substringAfterLast('.')
            else -> "Local signal"
        }
    }

    LiquidGlassCard(accentGlow = pct >= 80) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EchoSourcePill(
                primary = entry.person,
                secondary = sourceLabel,
                accentColor = EchoPaper,
            )
            EchoSourcePill(
                primary = timeLabel,
                accentColor = EchoLime,
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        StreamingExplanationText(
            fullText = entry.title,
            focusWords = listOf(entry.person, "tomorrow", "today", "tonight", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday", "am", "pm", "meeting", "call"),
            streamKey = entry.id,
            style = MaterialTheme.typography.titleMedium,
            wordDelayMs = 24L,
        )

        if (log != null && log.reasoning.isNotBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            FoldableReasoningDisclosure(
                reasoning = log.reasoning,
                sourceLabel = "$sourceLabel · ${log.engineName}",
                confidencePct = pct,
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EchoLimePillButton(
                text = "Done",
                onClick = onMarkDone,
            )
            OutlinedButton(onClick = onChangeTime) {
                Text("Change", color = EchoPaper)
            }
            TextButton(onClick = onDismiss) {
                Text("Dismiss", color = EchoMuted)
            }
        }
    }
}
