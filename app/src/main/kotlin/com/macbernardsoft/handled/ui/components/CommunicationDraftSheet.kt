package com.macbernardsoft.handled.ui.components

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.macbernardsoft.handled.comm.DraftChannel
import com.macbernardsoft.handled.comm.DraftComposer
import com.macbernardsoft.handled.comm.DraftOutcome
import com.macbernardsoft.handled.comm.OutboundDraftSeed
import com.macbernardsoft.handled.comm.PhoneResolutionResult
import com.macbernardsoft.handled.comm.SmsDirectSender
import com.macbernardsoft.handled.comm.SourceDeepLinkResolver
import com.macbernardsoft.handled.comm.SourceKind
import com.macbernardsoft.handled.ui.theme.ConfidenceHighDot

/**
 * Prompt G1 + S3: Single-screen outbound draft review and one-tap approved send sheet.
 * - Sideload SMS (with SEND_SMS granted & resolved number): sends directly via SmsManager on tap, logging `sent`.
 * - WhatsApp / Telegram / Messenger / Email: opens the exact S2 source chat or mailto with approved text prefilled, logging `handed_off`.
 * - Abandon/Discard: logs `user_abandoned`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommunicationDraftSheet(
    seed: OutboundDraftSeed,
    onDismissWithoutLogging: () -> Unit,
    onHandOffAndLog: (
        channel: DraftChannel,
        recipient: String,
        subject: String,
        body: String,
        outcome: DraftOutcome,
        alreadySentDirectly: Boolean,
    ) -> Unit,
    onDiscardAndLog: (channel: DraftChannel, recipient: String, body: String) -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedChannel by remember(seed) { mutableStateOf(seed.defaultChannel) }
    val initialDraft = remember(seed, selectedChannel) {
        DraftComposer.compose(seed, selectedChannel)
    }

    var recipient by remember(seed, selectedChannel) { mutableStateOf(initialDraft.recipient) }
    var subject by remember(seed, selectedChannel) { mutableStateOf(initialDraft.subject) }
    var body by remember(seed, selectedChannel) { mutableStateOf(initialDraft.body) }
    var hasSendSmsPermission by remember {
        mutableStateOf(SmsDirectSender.hasSendSmsPermission(context))
    }
    var showSmsRationale by remember { mutableStateOf(false) }

    val isSmsRoute = selectedChannel == DraftChannel.SMS ||
        (selectedChannel == DraftChannel.REPLY &&
            SourceDeepLinkResolver.classifySource(seed.sourcePackage) == SourceKind.SMS)
    val canOfferDirectSms = isSmsRoute && SmsDirectSender.isSideloadSmsSupported()

    fun executeApprovedSend(allowDirectSmsNow: Boolean) {
        val cleanRecipient = recipient.trim()
        val cleanSubject = subject.trim()
        val cleanBody = body.trim()
        if (cleanBody.isEmpty()) return

        if (allowDirectSmsNow && isSmsRoute && SmsDirectSender.hasSendSmsPermission(context)) {
            val resolved = SmsDirectSender.resolveSmsDestination(
                context = context,
                recipientOrSender = cleanRecipient.ifBlank { seed.person },
                senderKey = seed.senderKey,
            )
            if (resolved is PhoneResolutionResult.Resolved) {
                val sendRes = SmsDirectSender.sendApprovedSms(context, resolved.rawNumber, cleanBody)
                if (sendRes.success) {
                    onHandOffAndLog(
                        DraftChannel.SMS,
                        resolved.rawNumber,
                        cleanSubject,
                        cleanBody,
                        DraftOutcome.SENT,
                        true,
                    )
                    return
                }
            }
        }

        onHandOffAndLog(
            selectedChannel,
            cleanRecipient,
            cleanSubject,
            cleanBody,
            DraftOutcome.HANDED_OFF,
            false,
        )
    }

    val sendSmsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasSendSmsPermission = granted
        executeApprovedSend(allowDirectSmsNow = granted)
    }

    if (showSmsRationale) {
        AlertDialog(
            onDismissRequest = { showSmsRationale = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(SmsDirectSender.RATIONALE_TITLE) },
            text = {
                Text(
                    text = SmsDirectSender.RATIONALE_BODY,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSmsRationale = false
                        sendSmsPermissionLauncher.launch(Manifest.permission.SEND_SMS)
                    },
                ) {
                    Text("Allow & send")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showSmsRationale = false
                        executeApprovedSend(allowDirectSmsNow = false)
                    },
                ) {
                    Text("Open SMS app instead")
                }
            },
        )
    }

    val primaryButtonLabel = when {
        canOfferDirectSms && hasSendSmsPermission -> "Approve & send SMS"
        canOfferDirectSms -> "Approve & send SMS (1-tap)"
        selectedChannel == DraftChannel.WHATSAPP -> "Open WhatsApp with text ready"
        selectedChannel == DraftChannel.EMAIL -> "Open email with draft ready"
        selectedChannel == DraftChannel.SMS -> "Open SMS with text ready"
        else -> {
            val kind = SourceDeepLinkResolver.classifySource(seed.sourcePackage)
            when (kind) {
                SourceKind.WHATSAPP -> "Open WhatsApp with text ready"
                SourceKind.TELEGRAM -> "Open Telegram with text ready"
                SourceKind.MESSENGER -> "Open Messenger with text ready"
                else -> selectedChannel.sendButtonLabel
            }
        }
    }

    val helperCopy = when {
        canOfferDirectSms ->
            "Sideload 1-tap SMS: review the exact message below, then tap OK to send directly without switching apps."
        selectedChannel == DraftChannel.EMAIL ->
            "Opens your email app with To, Subject, and exact approved body pre-filled so one tap sends."
        else ->
            "Opens your exact chat with the approved message pre-typed in the composer — one tap inside the app sends it."
    }

    ModalBottomSheet(
        onDismissRequest = {
            onDiscardAndLog(selectedChannel, recipient.trim(), body.trim())
            onDismissWithoutLogging()
        },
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
                text = helperCopy,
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
                    text = primaryButtonLabel,
                    enabled = body.trim().isNotEmpty(),
                    onClick = {
                        if (canOfferDirectSms && !hasSendSmsPermission) {
                            showSmsRationale = true
                        } else {
                            executeApprovedSend(allowDirectSmsNow = canOfferDirectSms && hasSendSmsPermission)
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = {
                        onDiscardAndLog(selectedChannel, recipient.trim(), body.trim())
                    },
                ) {
                    Text(
                        "Discard",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}
