package com.macbernardsoft.handled.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.macbernardsoft.handled.comm.DraftChannel
import com.macbernardsoft.handled.comm.DraftComposer
import com.macbernardsoft.handled.comm.DraftOutcome
import com.macbernardsoft.handled.comm.OutboundDraftSeed
import com.macbernardsoft.handled.ui.theme.ConfidenceHighDot

/**
 * Prompt G1: Single-screen outbound draft review and approval sheet.
 * Always displays the complete outbound text; Handled hands off via system intents/share sheets only.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommunicationDraftSheet(
    seed: OutboundDraftSeed,
    onDismissWithoutLogging: () -> Unit,
    onHandOffAndLog: (channel: DraftChannel, recipient: String, subject: String, body: String, outcome: DraftOutcome) -> Unit,
    onDiscardAndLog: (channel: DraftChannel, recipient: String, body: String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedChannel by remember(seed) { mutableStateOf(seed.defaultChannel) }
    val initialDraft = remember(seed, selectedChannel) {
        DraftComposer.compose(seed, selectedChannel)
    }

    var recipient by remember(seed, selectedChannel) { mutableStateOf(initialDraft.recipient) }
    var subject by remember(seed, selectedChannel) { mutableStateOf(initialDraft.subject) }
    var body by remember(seed, selectedChannel) { mutableStateOf(initialDraft.body) }

    ModalBottomSheet(
        onDismissRequest = onDismissWithoutLogging,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Draft & approve message",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "Handled never sends messages automatically. Review the complete text below, then tap to hand off to your app.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // Channel selector pills
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DraftChannel.entries.forEach { channel ->
                    HandledChip(
                        text = channel.label,
                        dotColor = if (channel == selectedChannel) ConfidenceHighDot else null,
                        onClick = { selectedChannel = channel },
                    )
                }
            }

            if (!seed.originalSignalText.isNullOrBlank()) {
                HandledCard(contentPadding = 12.dp, cornerRadius = 16.dp) {
                    Text(
                        text = "Caught message from ${seed.person}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = seed.originalSignalText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            OutlinedTextField(
                value = recipient,
                onValueChange = { recipient = it },
                label = {
                    Text(
                        when (selectedChannel) {
                            DraftChannel.EMAIL -> "To (email address)"
                            DraftChannel.SMS -> "Contact name or phone number"
                            else -> "Recipient"
                        },
                    )
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            if (selectedChannel == DraftChannel.EMAIL) {
                OutlinedTextField(
                    value = subject,
                    onValueChange = { subject = it },
                    label = { Text("Subject") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            OutlinedTextField(
                value = body,
                onValueChange = { body = it },
                label = { Text("Full message text (editable)") },
                minLines = 4,
                maxLines = 8,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HandledPrimaryButton(
                    text = selectedChannel.sendButtonLabel,
                    enabled = body.trim().isNotEmpty(),
                    onClick = {
                        val outcome = DraftComposer.determineOutcome(
                            initialSubject = initialDraft.subject,
                            finalSubject = subject,
                            initialBody = initialDraft.body,
                            finalBody = body,
                            handedOffToSystemIntent = true,
                        )
                        onHandOffAndLog(selectedChannel, recipient.trim(), subject.trim(), body.trim(), outcome)
                    },
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = {
                        onDiscardAndLog(selectedChannel, recipient.trim(), body.trim())
                    },
                ) {
                    Text("Discard", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
