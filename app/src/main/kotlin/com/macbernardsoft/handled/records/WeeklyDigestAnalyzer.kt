package com.macbernardsoft.handled.records

import com.macbernardsoft.handled.data.CapturedSignalEntity
import com.macbernardsoft.handled.data.ExtractionLogEntity
import com.macbernardsoft.handled.data.ScheduledEntryEntity
import java.util.Locale

data class BillPaymentFlag(
    val signalId: Long,
    val sender: String,
    val packageName: String,
    val excerpt: String,
    val detectedAmount: String?,
    val postedAt: Long,
    val isFlagOnly: Boolean = true,
)

data class WeeklyPendingDigest(
    val unansweredCommitments: List<ScheduledEntryEntity>,
    val unsentDrafts: List<ExtractionLogEntity>,
    val billFlags: List<BillPaymentFlag>,
) {
    val totalPendingCount: Int
        get() = unansweredCommitments.size + unsentDrafts.size + billFlags.size
}

/**
 * Prompt G3: Weekly pending digest analyzer (runs on Sunday evening & live inside Records -> Digest).
 * Surfaces:
 * 1) Unanswered commitments (provisional awaiting review + overdue uncompleted items)
 * 2) Unsent / discarded drafts that never went out
 * 3) Bill or payment requests spotted in signals (FLAG ONLY — Handled never initiates or completes payments).
 */
object WeeklyDigestAnalyzer {
    private val BILL_KEYWORDS = listOf(
        "invoice",
        "bill due",
        "payment due",
        "balance due",
        "due date",
        "rent",
        "electricity",
        "water bill",
        "subscription",
        "renewal",
        "please pay",
        "kindly pay",
        "send payment",
        "make payment",
        "outstanding balance",
        "overdue",
        "school fees",
        "service charge",
        "phcn",
        "ekedc",
        "ikedc",
        "dstv",
    )

    private val AMOUNT_REGEX = Regex(
        """(₦|NGN|\$|USD|£|GBP|€|EUR)\s*[0-9]{1,3}(?:,[0-9]{3})*(?:\.[0-9]{2})?|\b[0-9]{1,3}(?:,[0-9]{3})+(?:\.[0-9]{2})?\s*(NGN|USD|GBP|EUR|naira)\b""",
        RegexOption.IGNORE_CASE,
    )

    fun buildDigest(
        scheduledEntries: List<ScheduledEntryEntity>,
        extractionLogs: List<ExtractionLogEntity>,
        recentSignals: List<CapturedSignalEntity>,
        nowMillis: Long = System.currentTimeMillis(),
    ): WeeklyPendingDigest {
        val fourteenDaysAgo = nowMillis - (14L * 24L * 60L * 60L * 1000L)

        // 1. Unanswered commitments: provisional waiting for user confirmation OR past-due uncompleted confirmed entries
        val unanswered = scheduledEntries
            .filter { entry ->
                entry.status == ScheduledEntryEntity.STATUS_PROVISIONAL ||
                    (entry.status == ScheduledEntryEntity.STATUS_CONFIRMED &&
                        entry.scheduledFor < nowMillis &&
                        entry.scheduledFor >= fourteenDaysAgo)
            }
            .sortedBy { it.scheduledFor }

        // 2. Unsent drafts: drafts discarded in the last 14 days for activities that don't have a subsequent sent/edited draft
        val sentActivityIds = extractionLogs
            .filter {
                it.draftOutcome == "sent" || it.draftOutcome == "edited"
            }
            .mapNotNull { it.scheduledEntryId }
            .toSet()

        val unsentDrafts = extractionLogs
            .filter { log ->
                log.createdAt >= fourteenDaysAgo &&
                    log.draftOutcome == "discarded" &&
                    (log.scheduledEntryId == null || log.scheduledEntryId !in sentActivityIds)
            }
            .sortedByDescending { it.createdAt }

        // 3. Bills & payment requests spotted in signals (strictly flag-only; never initiates payments)
        val billFlags = recentSignals
            .filter { it.postedAt >= fourteenDaysAgo }
            .mapNotNull { signal -> detectBillFlag(signal) }
            .sortedByDescending { it.postedAt }

        return WeeklyPendingDigest(
            unansweredCommitments = unanswered,
            unsentDrafts = unsentDrafts,
            billFlags = billFlags,
        )
    }

    internal fun detectBillFlag(signal: CapturedSignalEntity): BillPaymentFlag? {
        val text = signal.text.trim()
        if (text.isEmpty()) return null
        val lower = text.lowercase(Locale.US)
        val amountMatch = AMOUNT_REGEX.find(text)?.value?.trim()
        val hasBillKeyword = BILL_KEYWORDS.any { it in lower }
        val hasPayPlusAmount = amountMatch != null && (
            lower.contains("pay") ||
                lower.contains("due") ||
                lower.contains("bill") ||
                lower.contains("transfer") ||
                lower.contains("owe") ||
                lower.contains("account")
            )

        if (!hasBillKeyword && !hasPayPlusAmount) return null

        return BillPaymentFlag(
            signalId = signal.id,
            sender = signal.sender.ifBlank { "Unknown" },
            packageName = signal.packageName,
            excerpt = text.take(180),
            detectedAmount = amountMatch,
            postedAt = signal.postedAt,
            isFlagOnly = true,
        )
    }
}
