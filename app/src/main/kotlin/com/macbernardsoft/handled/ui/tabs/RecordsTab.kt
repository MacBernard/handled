package com.macbernardsoft.handled.ui.tabs

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.macbernardsoft.handled.comm.DraftChannel
import com.macbernardsoft.handled.comm.OutboundDraftSeed
import com.macbernardsoft.handled.data.ContactEntity
import com.macbernardsoft.handled.data.ExpenseEntity
import com.macbernardsoft.handled.data.ExtractionLogEntity
import com.macbernardsoft.handled.data.ScheduledEntryEntity
import com.macbernardsoft.handled.data.VaultFileEntity
import com.macbernardsoft.handled.extract.DailyLedgerEntry
import com.macbernardsoft.handled.records.ReceiptParser
import com.macbernardsoft.handled.records.WeeklyPendingDigest
import com.macbernardsoft.handled.schedule.HandledNotifier
import com.macbernardsoft.handled.ui.components.HandledCard
import com.macbernardsoft.handled.ui.components.HandledChip
import com.macbernardsoft.handled.ui.components.HandledPrimaryButton
import com.macbernardsoft.handled.ui.components.HandledSecondaryButton
import com.macbernardsoft.handled.ui.components.TabularStatItem
import com.macbernardsoft.handled.ui.theme.ConfidenceHighDot
import com.macbernardsoft.handled.ui.theme.ConfidenceLowDot
import com.macbernardsoft.handled.ui.theme.FlagshipError
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Prompt G3: Records module tab — Weekly Pending Digest, Receipt OCR Expenses + Monthly Summary,
 * Encrypted Files Vault, and Auto-Built Contact Directory.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RecordsTab(
    initialSectionIndex: Int = 0,
    digest: WeeklyPendingDigest,
    dailyLedger: List<DailyLedgerEntry> = emptyList(),
    expenses: List<ExpenseEntity>,
    vaultFiles: List<VaultFileEntity>,
    contacts: List<ContactEntity>,
    linkableActivities: List<ScheduledEntryEntity>,
    lastExportStatus: String?,
    onOpenReceiptCapture: () -> Unit,
    onExportExpensesCsv: () -> Unit,
    onExportExpensesJson: () -> Unit,
    onDeleteExpense: (Long) -> Unit,
    onImportVaultFile: (android.net.Uri) -> Unit,
    onOpenVaultFile: (VaultFileEntity) -> Unit,
    onLinkVaultFile: (VaultFileEntity, ScheduledEntryEntity?) -> Unit,
    onDeleteVaultFile: (VaultFileEntity) -> Unit,
    onUpdateContactNotes: (contactKey: String, notes: String) -> Unit,
    onDraftMessage: (OutboundDraftSeed) -> Unit,
    onConfirmDigestEntry: (ScheduledEntryEntity) -> Unit,
    onMarkDigestEntryDone: (ScheduledEntryEntity) -> Unit,
    onMarkDraftSent: (ExtractionLogEntity) -> Unit = {},
    onPreviewSundayDigestNotification: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedSection by rememberSaveable { mutableIntStateOf(initialSectionIndex) }
    LaunchedEffect(initialSectionIndex) {
        if (initialSectionIndex in 0..3) {
            selectedSection = initialSectionIndex
        }
    }

    var contactSearch by remember { mutableStateOf("") }
    var contactEditingNotes by remember { mutableStateOf<ContactEntity?>(null) }
    var fileBeingLinked by remember { mutableStateOf<VaultFileEntity?>(null) }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            onImportVaultFile(uri)
        }
    }

    val monthlySummaries = remember(expenses) { ReceiptParser.summarizeMonthly(expenses) }
    val dateFmt = remember {
        DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US).withZone(ZoneId.systemDefault())
    }
    val dateTimeFmt = remember {
        DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.US).withZone(ZoneId.systemDefault())
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "records_subtabs") {
            // Prompt H4: FlowRow wraps cleanly on narrow screens so Contacts never clips to "Conta..."
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HandledChip(
                    text = if (digest.totalPendingCount > 0) "Digest (${digest.totalPendingCount})" else "Digest",
                    dotColor = if (selectedSection == 0) ConfidenceHighDot else if (digest.totalPendingCount > 0) ConfidenceLowDot else null,
                    onClick = { selectedSection = 0 },
                )
                HandledChip(
                    text = "Expenses (${expenses.size})",
                    dotColor = if (selectedSection == 1) ConfidenceHighDot else null,
                    onClick = { selectedSection = 1 },
                )
                HandledChip(
                    text = "Files vault (${vaultFiles.size})",
                    dotColor = if (selectedSection == 2) ConfidenceHighDot else null,
                    onClick = { selectedSection = 2 },
                )
                HandledChip(
                    text = "Contacts (${contacts.size})",
                    dotColor = if (selectedSection == 3) ConfidenceHighDot else null,
                    onClick = { selectedSection = 3 },
                )
            }
        }

        when (selectedSection) {
            // 0: Sunday Weekly Pending Digest + P1 "What Handled did for you today" audit ledger
            0 -> {
                item(key = "daily_audit_ledger") {
                    HandledCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "What Handled did for you today",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            HandledChip(
                                text = "${dailyLedger.size} action(s)",
                                dotColor = if (dailyLedger.isNotEmpty()) ConfidenceHighDot else null,
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        if (dailyLedger.isEmpty()) {
                            Text(
                                text = "Quiet so far today. Every automatic catch, schedule, reminder, digest, and suppression appears here in plain sentences.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            dailyLedger.take(12).forEach { row ->
                                Text(
                                    text = "• [${row.category}] ${row.sentence}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                            }
                        }
                    }
                }

                item(key = "digest_header") {
                    HandledCard {
                        Text(
                            text = "Weekly pending digest",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Surfaces unanswered commitments, unsent drafts, and bill/payment flags every Sunday at 6:00 PM. Handled never initiates or completes any payment.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            TabularStatItem(
                                label = "unanswered",
                                value = digest.unansweredCommitments.size.toString().padStart(2, '0'),
                                accentValue = digest.unansweredCommitments.isNotEmpty(),
                            )
                            TabularStatItem(
                                label = "unsent",
                                value = digest.unsentDrafts.size.toString().padStart(2, '0'),
                            )
                            TabularStatItem(
                                label = "bill flags",
                                value = digest.billFlags.size.toString().padStart(2, '0'),
                                accentValue = digest.billFlags.isNotEmpty(),
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        HandledSecondaryButton(
                            text = "Preview Sunday digest notification",
                            onClick = onPreviewSundayDigestNotification,
                        )
                    }
                }

                if (digest.totalPendingCount == 0) {
                    item(key = "digest_clear") {
                        HandledCard {
                            Text(
                                text = "Everything is caught up",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Zero unanswered commitments, zero unsent drafts, and zero flagged bills right now.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    if (digest.unansweredCommitments.isNotEmpty()) {
                        item(key = "hdr_unanswered") {
                            Text(
                                text = "Unanswered commitments",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        items(digest.unansweredCommitments, key = { "unans_${it.id}" }) { entry ->
                            HandledCard(contentPadding = 16.dp) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    HandledChip(
                                        text = entry.status.lowercase(),
                                        dotColor = ConfidenceLowDot,
                                    )
                                    HandledChip(text = HandledNotifier.formatHumanTime(entry.scheduledFor))
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "${entry.person}: ${entry.title}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (entry.status == ScheduledEntryEntity.STATUS_PROVISIONAL) {
                                        HandledPrimaryButton(
                                            text = "Confirm",
                                            onClick = { onConfirmDigestEntry(entry) },
                                        )
                                    } else {
                                        HandledPrimaryButton(
                                            text = "Mark done",
                                            onClick = { onMarkDigestEntryDone(entry) },
                                        )
                                    }
                                    HandledSecondaryButton(
                                        text = "Draft reply",
                                        onClick = {
                                            onDraftMessage(
                                                OutboundDraftSeed(
                                                    activityId = entry.id,
                                                    activityTitle = entry.title,
                                                    person = entry.person,
                                                    startMillis = entry.scheduledFor,
                                                    location = entry.location,
                                                ),
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }

                    if (digest.unsentDrafts.isNotEmpty()) {
                        item(key = "hdr_unsent") {
                            Text(
                                text = "Drafts not sent",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        items(digest.unsentDrafts, key = { "draft_${it.id}" }) { log ->
                            HandledCard(contentPadding = 16.dp) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    val statusLabel = when (log.draftOutcome) {
                                        "handed_off" -> "${log.draftChannel ?: "draft"} · handed off"
                                        "user_abandoned" -> "${log.draftChannel ?: "draft"} · abandoned"
                                        else -> "${log.draftChannel ?: "draft"} · unsent"
                                    }
                                    HandledChip(text = statusLabel, dotColor = ConfidenceLowDot)
                                    Text(
                                        text = dateTimeFmt.format(Instant.ofEpochMilli(log.createdAt)),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "${log.sender} · ${log.candidateAction}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = log.inputText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 3,
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    HandledSecondaryButton(
                                        text = "Resume draft",
                                        onClick = {
                                            val ch = DraftChannel.entries.firstOrNull { it.key == log.draftChannel }
                                                ?: DraftChannel.REPLY
                                            onDraftMessage(
                                                OutboundDraftSeed(
                                                    activityId = log.scheduledEntryId,
                                                    activityTitle = log.candidateAction,
                                                    person = log.sender,
                                                    startMillis = log.candidateDateTime ?: System.currentTimeMillis(),
                                                    sourcePackage = log.packageName,
                                                    defaultChannel = ch,
                                                ),
                                            )
                                        },
                                    )
                                    if (log.draftOutcome == "handed_off") {
                                        HandledPrimaryButton(
                                            text = "Mark sent",
                                            onClick = { onMarkDraftSent(log) },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (digest.billFlags.isNotEmpty()) {
                        item(key = "hdr_bills") {
                            Text(
                                text = "Bills & payment flags (review only)",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        items(digest.billFlags, key = { "bill_${it.signalId}" }) { flag ->
                            HandledCard(
                                contentPadding = 16.dp,
                                borderColor = FlagshipError.copy(alpha = 0.45f),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    HandledChip(text = "Flag only · No auto-pay", dotColor = FlagshipError)
                                    if (!flag.detectedAmount.isNullOrBlank()) {
                                        HandledChip(text = flag.detectedAmount)
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "${flag.sender} · ${dateTimeFmt.format(Instant.ofEpochMilli(flag.postedAt))}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = flag.excerpt,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                HandledSecondaryButton(
                                    text = "Draft reply",
                                    onClick = {
                                        onDraftMessage(
                                            OutboundDraftSeed(
                                                activityId = null,
                                                activityTitle = "Payment follow-up",
                                                person = flag.sender,
                                                startMillis = flag.postedAt,
                                                originalSignalText = flag.excerpt,
                                                sourcePackage = flag.packageName,
                                                defaultChannel = DraftChannel.REPLY,
                                            ),
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // 1: Expenses + Monthly Summary + CSV/JSON Export
            1 -> {
                item(key = "expense_actions") {
                    HandledCard {
                        Text(
                            text = "Expenses & receipt OCR",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Snap receipts for 100% on-device OCR extraction into your encrypted expense log. Export only on your tap.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        HandledPrimaryButton(
                            text = "+ Scan receipt (OCR)",
                            onClick = onOpenReceiptCapture,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            HandledSecondaryButton(
                                text = "Export CSV",
                                onClick = onExportExpensesCsv,
                                modifier = Modifier.weight(1f),
                            )
                            HandledSecondaryButton(
                                text = "Export JSON",
                                onClick = onExportExpensesJson,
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

                if (monthlySummaries.isNotEmpty()) {
                    item(key = "monthly_summary_hdr") {
                        Text(
                            text = "Monthly summary",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    items(monthlySummaries, key = { "month_${it.yearMonth}" }) { m ->
                        HandledCard(contentPadding = 16.dp) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = m.label,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                HandledChip(text = "${m.count} receipt(s)")
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            m.currencyTotalsCents.forEach { (cur, total) ->
                                Text(
                                    text = ReceiptParser.formatMoney(total, cur),
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                m.categoryTotalsCents.forEach { (cat, cents) ->
                                    val firstCur = m.currencyTotalsCents.keys.firstOrNull() ?: "NGN"
                                    HandledChip(text = "$cat · ${ReceiptParser.formatMoney(cents, firstCur)}")
                                }
                            }
                        }
                    }
                }

                if (expenses.isEmpty()) {
                    item(key = "empty_expenses") {
                        HandledCard {
                            Text(
                                text = "No expenses logged yet",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Tap “+ Scan receipt (OCR)” above to snap or pick a receipt photo.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    item(key = "all_expenses_hdr") {
                        Text(
                            text = "Logged expenses",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    items(expenses, key = { "exp_${it.id}" }) { exp ->
                        HandledCard(contentPadding = 16.dp) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = exp.merchant,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = ReceiptParser.formatMoney(exp.amountCents, exp.currency),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                HandledChip(text = exp.category)
                                HandledChip(text = dateFmt.format(Instant.ofEpochMilli(exp.expenseDateMillis)))
                                if (exp.receiptVaultFileId != null) {
                                    HandledChip(text = "In vault", dotColor = ConfidenceHighDot)
                                }
                            }
                            if (!exp.notes.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = exp.notes,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                TextButton(onClick = { onDeleteExpense(exp.id) }) {
                                    Text("Delete", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }

            // 2: Encrypted Files Vault
            2 -> {
                item(key = "vault_header") {
                    HandledCard {
                        Text(
                            text = "Encrypted files vault",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Contracts, receipts, and PDFs are encrypted with AES-256-GCM inside app-private storage and can be linked to any scheduled activity.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        HandledPrimaryButton(
                            text = "+ Attach document or PDF",
                            onClick = { openDocumentLauncher.launch(arrayOf("*/*")) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                if (vaultFiles.isEmpty()) {
                    item(key = "empty_vault") {
                        HandledCard {
                            Text(
                                text = "Your vault is empty",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Attach a contract, ticket, PDF, or receipt photo to store it encrypted on-device.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    items(vaultFiles, key = { "vf_${it.id}" }) { file ->
                        val kb = (file.sizeBytes / 1024L).coerceAtLeast(1L)
                        HandledCard(contentPadding = 16.dp) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                HandledChip(text = file.category, dotColor = ConfidenceHighDot)
                                HandledChip(text = "$kb KB · AES-256")
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = file.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            if (!file.linkedActivityTitle.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Linked activity: ${file.linkedActivityTitle}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                HandledPrimaryButton(
                                    text = "Open",
                                    onClick = { onOpenVaultFile(file) },
                                )
                                HandledSecondaryButton(
                                    text = if (file.linkedActivityId != null) "Change link" else "Link activity",
                                    onClick = { fileBeingLinked = file },
                                )
                                TextButton(onClick = { onDeleteVaultFile(file) }) {
                                    Text("Delete", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }

            // 3: Auto-built Contact Directory
            else -> {
                item(key = "contacts_search") {
                    HandledCard {
                        Text(
                            text = "Contact directory",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Built automatically from caught message senders on-device. Add manual notes or draft a follow-up.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = contactSearch,
                            onValueChange = { contactSearch = it },
                            label = { Text("Search contacts or notes") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                val filtered = contacts.filter { c ->
                    val q = contactSearch.trim()
                    q.isEmpty() ||
                        c.displayName.contains(q, ignoreCase = true) ||
                        c.appLabel.contains(q, ignoreCase = true) ||
                        c.notes.contains(q, ignoreCase = true)
                }

                if (filtered.isEmpty()) {
                    item(key = "empty_contacts") {
                        HandledCard {
                            Text(
                                text = if (contacts.isEmpty()) "No contacts captured yet" else "No matching contacts",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "As Handled watches allowed messaging apps, senders appear here automatically.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    items(filtered, key = { it.contactKey }) { contact ->
                        HandledCard(contentPadding = 16.dp) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = contact.displayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                HandledChip(text = contact.appLabel, dotColor = ConfidenceHighDot)
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Last interaction: ${dateTimeFmt.format(Instant.ofEpochMilli(contact.lastInteractionAt))} · ${contact.interactionCount} message(s)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (contact.notes.isNotBlank()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = contact.notes,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                HandledSecondaryButton(
                                    text = "Draft message",
                                    onClick = {
                                        onDraftMessage(
                                            OutboundDraftSeed(
                                                activityId = null,
                                                activityTitle = "Follow-up",
                                                person = contact.displayName,
                                                startMillis = System.currentTimeMillis() + 3_600_000L,
                                                sourcePackage = contact.packageName,
                                                defaultChannel = DraftChannel.REPLY,
                                            ),
                                        )
                                    },
                                )
                                TextButton(onClick = { contactEditingNotes = contact }) {
                                    Text(
                                        text = if (contact.notes.isBlank()) "Add note" else "Edit note",
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val editingContact = contactEditingNotes
    if (editingContact != null) {
        var noteText by remember(editingContact) { mutableStateOf(editingContact.notes) }
        AlertDialog(
            onDismissRequest = { contactEditingNotes = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text("Notes · ${editingContact.displayName}") },
            text = {
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text("Manual notes (stored encrypted on-device)") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onUpdateContactNotes(editingContact.contactKey, noteText.trim())
                        contactEditingNotes = null
                    },
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { contactEditingNotes = null }) {
                    Text("Cancel")
                }
            },
        )
    }

    val linkingFile = fileBeingLinked
    if (linkingFile != null) {
        AlertDialog(
            onDismissRequest = { fileBeingLinked = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text("Link to activity") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = linkingFile.displayName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    if (linkableActivities.isEmpty()) {
                        Text(
                            text = "No scheduled activities available to link yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        linkableActivities.take(8).forEach { act ->
                            TextButton(
                                onClick = {
                                    onLinkVaultFile(linkingFile, act)
                                    fileBeingLinked = null
                                },
                            ) {
                                Text(
                                    text = "${act.title} (${HandledNotifier.formatHumanTime(act.scheduledFor)})",
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                    if (linkingFile.linkedActivityId != null) {
                        TextButton(
                            onClick = {
                                onLinkVaultFile(linkingFile, null)
                                fileBeingLinked = null
                            },
                        ) {
                            Text("Remove link", color = FlagshipError)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { fileBeingLinked = null }) {
                    Text("Close")
                }
            },
        )
    }
}
