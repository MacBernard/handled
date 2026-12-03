package com.macbernardsoft.handled.ui.components

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.macbernardsoft.handled.data.ScheduledEntryEntity
import com.macbernardsoft.handled.schedule.ConflictAdvice
import com.macbernardsoft.handled.schedule.ConflictOption
import com.macbernardsoft.handled.schedule.HandledNotifier
import com.macbernardsoft.handled.ui.theme.ConfidenceHighDot

/**
 * Prompt F1 — Conflict Resolution Action Sheet (The Counselor).
 * Offers options in strict order:
 * 1) Keep as is
 * 2) Reschedule (2–3 calendar-gap slots with one-clause reasons)
 * 3) Cancel (with user-approved polite cancellation draft; never auto-sends)
 * 4) Snooze / Ignore (greys out; drops silently at start time if untouched)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConflictResolutionSheet(
    entry: ScheduledEntryEntity,
    advice: ConflictAdvice,
    onDismissSheet: () -> Unit,
    onKeepAsIs: () -> Unit,
    onReschedule: (newStartMillis: Long) -> Unit,
    onCancelEntry: (approvedDraftToShare: String?) -> Unit,
    onSnoozeIgnore: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var cancelDraftText by remember(advice.politeCancelDraft) {
        mutableStateOf(advice.politeCancelDraft.orEmpty())
    }
    var showCancelComposer by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismissSheet,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header + AI recommendation with 1-sentence reasoning
            Text(
                text = if (advice.hasOverlapConflict) "Schedule conflict" else "Can't make it?",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "${entry.title} · ${HandledNotifier.formatHumanTime(entry.scheduledFor)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            HandledCard(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                contentPadding = 14.dp,
            ) {
                HandledChip(
                    text = "Recommended · ${advice.recommendedOption.label}",
                    dotColor = ConfidenceHighDot,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = advice.reasoningOneSentence,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }

            // 1) Keep as is
            OptionCard(
                number = "1",
                title = ConflictOption.KEEP_AS_IS.label,
                subtitle = "Keep this commitment at its current time.",
                isRecommended = advice.recommendedOption == ConflictOption.KEEP_AS_IS,
            ) {
                if (advice.recommendedOption == ConflictOption.KEEP_AS_IS) {
                    HandledPrimaryButton(
                        text = "Keep as is",
                        onClick = onKeepAsIs,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    HandledSecondaryButton(
                        text = "Keep as is",
                        onClick = onKeepAsIs,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // 2) Reschedule (2–3 calendar gap proposals)
            OptionCard(
                number = "2",
                title = ConflictOption.RESCHEDULE.label,
                subtitle = "Alternative openings from your calendar gaps (same day first).",
                isRecommended = advice.recommendedOption == ConflictOption.RESCHEDULE,
            ) {
                if (advice.rescheduleProposals.isEmpty()) {
                    Text(
                        text = "No open daytime gaps found in the next few days.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        advice.rescheduleProposals.forEachIndexed { idx, proposal ->
                            val slotText = HandledNotifier.formatHumanTime(proposal.startMillis)
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                if (idx == 0 && advice.recommendedOption == ConflictOption.RESCHEDULE) {
                                    HandledPrimaryButton(
                                        text = "Move to $slotText",
                                        onClick = { onReschedule(proposal.startMillis) },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                } else {
                                    HandledSecondaryButton(
                                        text = "Move to $slotText",
                                        onClick = { onReschedule(proposal.startMillis) },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                                Text(
                                    text = proposal.reasonClause,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 6.dp),
                                )
                            }
                        }
                    }
                }
            }

            // 3) Cancel (S3: straight to channel on approval; F4 calendar entries stay strictly read-only)
            val isCalendarReadOnly = entry.sourcePackage.equals("calendar", ignoreCase = true)
            OptionCard(
                number = "3",
                title = ConflictOption.CANCEL.label,
                subtitle = when {
                    isCalendarReadOnly ->
                        "Calendar-sourced events are strictly read-only in Handled — no calendar changes or chat messages are sent."
                    advice.politeCancelDraft != null ->
                        "Remove this commitment and send or open the exact source chat with your approved cancellation message."
                    else ->
                        "Remove this commitment from your schedule."
                },
                isRecommended = advice.recommendedOption == ConflictOption.CANCEL,
            ) {
                if (isCalendarReadOnly) {
                    HandledCard(contentPadding = 12.dp, cornerRadius = 16.dp) {
                        Text(
                            text = "Action summary only: edit or cancel \"${entry.title}\" directly in your Calendar app.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else if (advice.politeCancelDraft != null) {
                    if (!showCancelComposer) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            HandledSecondaryButton(
                                text = "Review cancel message",
                                onClick = { showCancelComposer = true },
                                modifier = Modifier.weight(1f),
                            )
                            HandledSecondaryButton(
                                text = "Cancel only",
                                onClick = { onCancelEntry(null) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    } else {
                        OutlinedTextField(
                            value = cancelDraftText,
                            onValueChange = { cancelDraftText = it },
                            label = { Text("Polite message (sent or opened straight to channel)") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        HandledPrimaryButton(
                            text = "Approve & send cancellation",
                            onClick = {
                                val textToSend = cancelDraftText.trim()
                                onCancelEntry(textToSend.ifEmpty { null })
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                } else {
                    HandledSecondaryButton(
                        text = "Cancel commitment",
                        onClick = { onCancelEntry(null) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // 4) Snooze / Ignore
            OptionCard(
                number = "4",
                title = ConflictOption.SNOOZE_IGNORE.label,
                subtitle = "Keep on your list greyed out; drops silently at start time if untouched.",
                isRecommended = advice.recommendedOption == ConflictOption.SNOOZE_IGNORE,
            ) {
                if (advice.recommendedOption == ConflictOption.SNOOZE_IGNORE) {
                    HandledPrimaryButton(
                        text = "Snooze / Ignore",
                        onClick = onSnoozeIgnore,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    HandledSecondaryButton(
                        text = "Snooze / Ignore",
                        onClick = onSnoozeIgnore,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}

@Composable
private fun OptionCard(
    number: String,
    title: String,
    subtitle: String,
    isRecommended: Boolean,
    content: @Composable () -> Unit,
) {
    HandledCard(
        borderColor = if (isRecommended) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.outlineVariant
        },
        contentPadding = 14.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "$number. $title",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (isRecommended) {
                HandledChip(text = "Suggested", dotColor = ConfidenceHighDot)
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(10.dp))
        content()
    }
}
