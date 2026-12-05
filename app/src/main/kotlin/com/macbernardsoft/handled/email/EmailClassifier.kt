package com.macbernardsoft.handled.email

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.Month
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import java.util.Locale

data class RawEmailInput(
    val messageId: String,
    val threadId: String,
    val fromAddress: String,
    val fromName: String,
    val toAddress: String,
    val subject: String,
    val receivedAtMillis: Long,
    val snippet: String,
    val hasListUnsubscribe: Boolean = false,
    val providerMessageUri: String? = null,
)

data class ResolvedDeadline(
    val deadlineMillis: Long,
    val isDateOnly: Boolean,
    val matchedPhrase: String,
)

data class EmailClassification(
    val isNewsletterOrNoReply: Boolean,
    val isUnanswered: Boolean,
    val isActionNeeded: Boolean,
    val hasDeadline: Boolean,
    val deadlineMillis: Long?,
    val deadlineOnlyDate: Boolean,
    val actionTriggerPhrase: String?,
    val suggestedConfidence: Float,
)

/**
 * Prompt E2 + E3: Pure, 100% JVM-testable on-device email classifier and deadline date parser.
 * Computes UNANSWERED, ACTION_NEEDED, and DEADLINE flags while strictly excluding newsletters,
 * marketing, and no-reply senders from UNANSWERED.
 */
object EmailClassifier {
    private val NO_REPLY_PREFIXES = listOf(
        "noreply@",
        "no-reply@",
        "no_reply@",
        "donotreply@",
        "do-not-reply@",
        "do_not_reply@",
        "mailer-daemon@",
        "postmaster@",
        "newsletter@",
        "newsletters@",
        "marketing@",
        "promotions@",
        "promo@",
        "notifications@",
        "notification@",
        "automated@",
        "auto-reply@",
        "autoreply@",
        "bounce@",
        "digest@",
    )

    private val ACTION_NEEDED_PATTERNS = listOf(
        Regex("""\baction\s+required\b""", RegexOption.IGNORE_CASE),
        Regex("""\bplease\s+(?:respond|reply|confirm|review|approve|sign|submit|send)\b""", RegexOption.IGNORE_CASE),
        Regex("""\bkindly\s+(?:respond|reply|confirm|review|approve|sign|submit|send)\b""", RegexOption.IGNORE_CASE),
        Regex("""\brespond\s+by\b""", RegexOption.IGNORE_CASE),
        Regex("""\breply\s+by\b""", RegexOption.IGNORE_CASE),
        Regex("""\brequired\s+by\b""", RegexOption.IGNORE_CASE),
        Regex("""\bdeadline\b""", RegexOption.IGNORE_CASE),
        Regex("""\bconfirm\b""", RegexOption.IGNORE_CASE),
        Regex("""\brsvp\b""", RegexOption.IGNORE_CASE),
        Regex("""\bexpir(?:es|ing|ation)\b""", RegexOption.IGNORE_CASE),
        Regex("""\bdue\s+(?:by|on|date|today|tomorrow|this|next|\d)\b""", RegexOption.IGNORE_CASE),
        Regex("""\bapproval\s+(?:needed|required)\b""", RegexOption.IGNORE_CASE),
        Regex("""\bneeds?\s+your\s+(?:review|approval|response|reply|signature)\b""", RegexOption.IGNORE_CASE),
        Regex("""\bby\s+(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday|tomorrow|today|eod|end\s+of\s+(?:day|week|month|the\s+month)|\d{1,2}[/\-]\d{1,2}|(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\s+\d{1,2})\b""", RegexOption.IGNORE_CASE),
    )

    private val ISO_DATE_REGEX = Regex("""\b(20\d{2})-(\d{1,2})-(\d{1,2})\b""")
    private val MONTH_DAY_REGEX = Regex(
        """\b(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\.?\s+(\d{1,2})(?:st|nd|rd|th)?(?:,?\s*(20\d{2}))?\b""",
        RegexOption.IGNORE_CASE,
    )
    private val DAY_MONTH_REGEX = Regex(
        """\b(\d{1,2})(?:st|nd|rd|th)?\s+(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\.?(?:,?\s*(20\d{2}))?\b""",
        RegexOption.IGNORE_CASE,
    )
    private val SLASH_DATE_REGEX = Regex("""\b(\d{1,2})/(\d{1,2})(?:/(20\d{2}|\d{2}))?\b""")
    private val WITHIN_HOURS_REGEX = Regex("""\bwithin\s+(\d{1,3})\s*(?:hours?|hrs?)\b""", RegexOption.IGNORE_CASE)
    private val WITHIN_DAYS_REGEX = Regex("""\b(?:within|in)\s+(\d{1,2})\s+days?\b""", RegexOption.IGNORE_CASE)
    private val BY_WEEKDAY_REGEX = Regex(
        """\b(?:by|before|on|due|until)\s+(?:this\s+|next\s+)?(monday|tuesday|wednesday|thursday|friday|saturday|sunday)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val BY_TOMORROW_REGEX = Regex("""\b(?:by|before|due)\s+tomorrow\b""", RegexOption.IGNORE_CASE)
    private val BY_TODAY_EOD_REGEX = Regex("""\b(?:by\s+today|by\s+eod|by\s+end\s+of\s+(?:the\s+)?day|due\s+today)\b""", RegexOption.IGNORE_CASE)
    private val END_OF_MONTH_REGEX = Regex("""\b(?:end\s+of\s+(?:the\s+)?month|by\s+eom)\b""", RegexOption.IGNORE_CASE)
    private val END_OF_WEEK_REGEX = Regex("""\b(?:end\s+of\s+(?:the\s+)?week|by\s+eow)\b""", RegexOption.IGNORE_CASE)
    private val CLOCK_TIME_REGEX = Regex("""\b(?:at|by)\s+(\d{1,2})(?::(\d{2}))?\s*(am|pm)\b|\b(?:at|by)\s+([01]?\d|2[0-3]):([0-5]\d)\b""", RegexOption.IGNORE_CASE)

    fun isNewsletterOrNoReply(fromAddress: String, hasListUnsubscribe: Boolean): Boolean {
        if (hasListUnsubscribe) return true
        val lower = fromAddress.trim().lowercase(Locale.US)
        if (lower.isEmpty()) return false
        return NO_REPLY_PREFIXES.any { lower.startsWith(it) || lower.contains(".$it") } ||
            lower.contains("noreply") ||
            lower.contains("no-reply") ||
            lower.contains("donotreply") ||
            lower.contains("do-not-reply")
    }

    fun classify(
        message: RawEmailInput,
        userAddress: String,
        sentThreadLatestReplyMillis: Map<String, Long>,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): EmailClassification {
        val cleanUser = userAddress.trim().lowercase(Locale.US)
        val cleanFrom = message.fromAddress.trim().lowercase(Locale.US)
        val cleanTo = message.toAddress.trim().lowercase(Locale.US)
        val isFromSelf = cleanUser.isNotEmpty() && cleanFrom == cleanUser
        val addressedToUser = cleanUser.isEmpty() || cleanTo.contains(cleanUser)
        val newsletter = isNewsletterOrNoReply(message.fromAddress, message.hasListUnsubscribe)

        val latestUserReply = sentThreadLatestReplyMillis[message.threadId] ?: 0L
        val userRepliedLater = latestUserReply > message.receivedAtMillis

        // 1. UNANSWERED: user in To, not from self, not newsletter/no-reply, no later user reply in thread
        val isUnanswered = addressedToUser && !isFromSelf && !newsletter && !userRepliedLater

        // 2. ACTION_NEEDED: explicit action/response phrases in subject or body snippet
        val combinedText = "${message.subject}\n${message.snippet}"
        val actionMatch = if (!isFromSelf && !newsletter) {
            ACTION_NEEDED_PATTERNS.firstNotNullOfOrNull { it.find(combinedText)?.value?.trim() }
        } else {
            null
        }
        val isActionNeeded = actionMatch != null

        // 3. DEADLINE: concrete date or relative deadline expression
        val deadline = if (!isFromSelf && !newsletter) {
            parseDeadline(
                subject = message.subject,
                body = message.snippet,
                referenceMillis = message.receivedAtMillis.takeIf { it > 0L } ?: nowMillis,
                zoneId = zoneId,
            )
        } else {
            null
        }

        val confidence = when {
            deadline != null && isActionNeeded -> 0.90f
            deadline != null -> 0.84f
            isActionNeeded && isUnanswered -> 0.72f
            isActionNeeded -> 0.62f
            isUnanswered -> 0.48f
            else -> 0.15f
        }

        return EmailClassification(
            isNewsletterOrNoReply = newsletter,
            isUnanswered = isUnanswered,
            isActionNeeded = isActionNeeded,
            hasDeadline = deadline != null,
            deadlineMillis = deadline?.deadlineMillis,
            deadlineOnlyDate = deadline?.isDateOnly ?: false,
            actionTriggerPhrase = actionMatch ?: deadline?.matchedPhrase,
            suggestedConfidence = confidence,
        )
    }

    /**
     * Pure JVM-testable deadline parser supporting:
     * - Absolute dates (ISO `2026-12-15`, `Dec 15`, `15 December 2026`, `12/15/2026`)
     * - Relative day phrases (`by Friday`, `by tomorrow`, `by today` / `EOD`)
     * - Relative durations (`within 48 hours`, `in 3 days`)
     * - Calendar boundaries (`end of month`, `end of week`)
     *
     * When only a date resolves (no explicit time), sets due time to end-of-day (23:59) in [zoneId].
     */
    fun parseDeadline(
        subject: String,
        body: String,
        referenceMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): ResolvedDeadline? {
        val text = "$subject\n$body"
        val refZdt = Instant.ofEpochMilli(referenceMillis).atZone(zoneId)
        val refDate = refZdt.toLocalDate()
        val explicitTime = extractClockTime(text)

        // 1. Relative hours ("within 48 hours") — exact timestamp, NOT date-only
        WITHIN_HOURS_REGEX.find(text)?.let { m ->
            val hours = m.groupValues[1].toLongOrNull()
            if (hours != null && hours in 1L..720L) {
                return ResolvedDeadline(
                    deadlineMillis = refZdt.plusHours(hours).toInstant().toEpochMilli(),
                    isDateOnly = false,
                    matchedPhrase = m.value.trim(),
                )
            }
        }

        // 2. Relative days ("within 3 days" / "in 2 days")
        WITHIN_DAYS_REGEX.find(text)?.let { m ->
            val days = m.groupValues[1].toLongOrNull()
            if (days != null && days in 1L..90L) {
                val targetDate = refDate.plusDays(days)
                return buildDateDeadline(targetDate, explicitTime, zoneId, m.value.trim())
            }
        }

        // 3. End of month / end of week
        END_OF_MONTH_REGEX.find(text)?.let { m ->
            val lastDay = YearMonth.from(refDate).atEndOfMonth()
            return buildDateDeadline(lastDay, explicitTime, zoneId, m.value.trim())
        }
        END_OF_WEEK_REGEX.find(text)?.let { m ->
            val friday = refDate.with(TemporalAdjusters.nextOrSame(DayOfWeek.FRIDAY))
            return buildDateDeadline(friday, explicitTime, zoneId, m.value.trim())
        }

        // 4. "by tomorrow" / "by today" / "by EOD"
        BY_TOMORROW_REGEX.find(text)?.let { m ->
            return buildDateDeadline(refDate.plusDays(1), explicitTime, zoneId, m.value.trim())
        }
        BY_TODAY_EOD_REGEX.find(text)?.let { m ->
            return buildDateDeadline(refDate, explicitTime, zoneId, m.value.trim())
        }

        // 5. "by Friday" / "due Monday"
        BY_WEEKDAY_REGEX.find(text)?.let { m ->
            val dow = parseDayOfWeek(m.groupValues[1])
            if (dow != null) {
                val isNext = m.value.lowercase(Locale.US).contains("next ")
                val target = if (isNext) {
                    refDate.with(TemporalAdjusters.next(dow))
                } else {
                    val candidate = refDate.with(TemporalAdjusters.nextOrSame(dow))
                    if (candidate == refDate && refZdt.hour >= 18) refDate.with(TemporalAdjusters.next(dow)) else candidate
                }
                return buildDateDeadline(target, explicitTime, zoneId, m.value.trim())
            }
        }

        // 6. Absolute ISO date (YYYY-MM-DD)
        ISO_DATE_REGEX.find(text)?.let { m ->
            val y = m.groupValues[1].toIntOrNull()
            val mo = m.groupValues[2].toIntOrNull()
            val d = m.groupValues[3].toIntOrNull()
            if (y != null && mo in 1..12 && d in 1..31) {
                runCatching { LocalDate.of(y, mo!!, d!!) }.getOrNull()?.let { date ->
                    return buildDateDeadline(date, explicitTime, zoneId, m.value.trim())
                }
            }
        }

        // 7. Month-name date ("Dec 15", "December 15, 2026")
        MONTH_DAY_REGEX.find(text)?.let { m ->
            val month = parseMonth(m.groupValues[1])
            val day = m.groupValues[2].toIntOrNull()
            val year = m.groupValues[3].toIntOrNull()
            if (month != null && day != null && day in 1..31) {
                val resolvedDate = resolveMonthDay(month, day, year, refDate)
                if (resolvedDate != null) {
                    return buildDateDeadline(resolvedDate, explicitTime, zoneId, m.value.trim())
                }
            }
        }

        // 8. Day-Month date ("15 Dec 2026", "10th December")
        DAY_MONTH_REGEX.find(text)?.let { m ->
            val day = m.groupValues[1].toIntOrNull()
            val month = parseMonth(m.groupValues[2])
            val year = m.groupValues[3].toIntOrNull()
            if (month != null && day != null && day in 1..31) {
                val resolvedDate = resolveMonthDay(month, day, year, refDate)
                if (resolvedDate != null) {
                    return buildDateDeadline(resolvedDate, explicitTime, zoneId, m.value.trim())
                }
            }
        }

        // 9. Numeric slash date (only when paired with deadline/due/by context so version numbers don't false-trigger)
        if (text.contains("by ", ignoreCase = true) ||
            text.contains("due", ignoreCase = true) ||
            text.contains("deadline", ignoreCase = true) ||
            text.contains("before", ignoreCase = true) ||
            text.contains("expires", ignoreCase = true)
        ) {
            SLASH_DATE_REGEX.find(text)?.let { m ->
                val p1 = m.groupValues[1].toIntOrNull()
                val p2 = m.groupValues[2].toIntOrNull()
                val rawYear = m.groupValues[3].toIntOrNull()
                val year = when {
                    rawYear == null -> refDate.year
                    rawYear < 100 -> 2000 + rawYear
                    else -> rawYear
                }
                if (p1 != null && p2 != null) {
                    val (mo, da) = when {
                        p1 in 1..12 && p2 in 1..31 -> p1 to p2
                        p2 in 1..12 && p1 in 1..31 -> p2 to p1
                        else -> null to null
                    }
                    if (mo != null && da != null) {
                        runCatching { LocalDate.of(year, mo, da) }.getOrNull()?.let { date ->
                            return buildDateDeadline(date, explicitTime, zoneId, m.value.trim())
                        }
                    }
                }
            }
        }

        return null
    }

    private fun buildDateDeadline(
        date: LocalDate,
        explicitTime: LocalTime?,
        zoneId: ZoneId,
        matchedPhrase: String,
    ): ResolvedDeadline {
        val isDateOnly = explicitTime == null
        val time = explicitTime ?: LocalTime.of(23, 59)
        val millis = ZonedDateTime.of(date, time, zoneId).toInstant().toEpochMilli()
        return ResolvedDeadline(
            deadlineMillis = millis,
            isDateOnly = isDateOnly,
            matchedPhrase = matchedPhrase,
        )
    }

    private fun extractClockTime(text: String): LocalTime? {
        val m = CLOCK_TIME_REGEX.find(text) ?: return null
        val amPm = m.groupValues[3].lowercase(Locale.US)
        if (amPm.isNotEmpty()) {
            var h = m.groupValues[1].toIntOrNull() ?: return null
            val min = m.groupValues[2].toIntOrNull() ?: 0
            if (h !in 1..12 || min !in 0..59) return null
            if (amPm == "pm" && h < 12) h += 12
            if (amPm == "am" && h == 12) h = 0
            return LocalTime.of(h, min)
        }
        val h24 = m.groupValues[4].toIntOrNull() ?: return null
        val min24 = m.groupValues[5].toIntOrNull() ?: 0
        if (h24 !in 0..23 || min24 !in 0..59) return null
        return LocalTime.of(h24, min24)
    }

    private fun resolveMonthDay(month: Month, day: Int, explicitYear: Int?, refDate: LocalDate): LocalDate? {
        val year = explicitYear ?: refDate.year
        val base = runCatching { LocalDate.of(year, month, day) }.getOrNull() ?: return null
        return if (explicitYear == null && base.isBefore(refDate.minusDays(1))) {
            runCatching { LocalDate.of(year + 1, month, day) }.getOrNull() ?: base
        } else {
            base
        }
    }

    private fun parseMonth(raw: String): Month? = when (raw.lowercase(Locale.US).take(3)) {
        "jan" -> Month.JANUARY
        "feb" -> Month.FEBRUARY
        "mar" -> Month.MARCH
        "apr" -> Month.APRIL
        "may" -> Month.MAY
        "jun" -> Month.JUNE
        "jul" -> Month.JULY
        "aug" -> Month.AUGUST
        "sep" -> Month.SEPTEMBER
        "oct" -> Month.OCTOBER
        "nov" -> Month.NOVEMBER
        "dec" -> Month.DECEMBER
        else -> null
    }

    private fun parseDayOfWeek(raw: String): DayOfWeek? = when (raw.lowercase(Locale.US)) {
        "monday" -> DayOfWeek.MONDAY
        "tuesday" -> DayOfWeek.TUESDAY
        "wednesday" -> DayOfWeek.WEDNESDAY
        "thursday" -> DayOfWeek.THURSDAY
        "friday" -> DayOfWeek.FRIDAY
        "saturday" -> DayOfWeek.SATURDAY
        "sunday" -> DayOfWeek.SUNDAY
        else -> null
    }
}
