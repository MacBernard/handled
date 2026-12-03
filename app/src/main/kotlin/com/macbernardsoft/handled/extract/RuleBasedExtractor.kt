package com.macbernardsoft.handled.extract

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * Backend 1: deterministic, offline heuristic commitment extractor with zero model dependencies.
 */
class RuleBasedExtractor(
    private val zoneId: ZoneId = ZoneId.systemDefault(),
) : ExtractionEngine {

    override val engineName: String = "rule_based_v1"

    override suspend fun extract(
        signal: SignalInput,
        nowMillis: Long,
    ): CommitmentCandidate {
        val rawText = signal.text.trim()
        val lower = rawText.lowercase(Locale.US)
        val person = signal.sender.trim().ifEmpty { signal.title.trim().ifEmpty { "Unknown" } }

        if (rawText.isEmpty()) {
            return CommitmentCandidate(
                person = person,
                action = "",
                dateTime = null,
                sourceSignalId = signal.id,
                confidence = 0.0f,
                reasoning = "Empty notification text.",
            )
        }

        // 1. Suppress obvious non-commitments (pleasantries, OTPs, short reactions).
        val noiseReason = detectNoiseReason(lower)
        if (noiseReason != null) {
            return CommitmentCandidate(
                person = person,
                action = summarizeAction(rawText, person),
                dateTime = null,
                sourceSignalId = signal.id,
                confidence = 0.08f,
                reasoning = "Ignored: $noiseReason",
            )
        }

        val now = Instant.ofEpochMilli(nowMillis).atZone(zoneId)
        val parsedTime = parseTemporalInfo(lower, now)
        val commitmentSignals = detectCommitmentSignals(lower)

        val reasons = mutableListOf<String>()
        var score = 0.0f

        if (commitmentSignals.strongMatches.isNotEmpty()) {
            score += 0.42f
            reasons += "commitment language (${commitmentSignals.strongMatches.joinToString(", ")})"
        } else if (commitmentSignals.softMatches.isNotEmpty()) {
            score += 0.28f
            reasons += "soft commitment cue (${commitmentSignals.softMatches.joinToString(", ")})"
        }

        if (parsedTime.hasExplicitDate) {
            score += 0.25f
            reasons += "explicit date (${parsedTime.matchedExpressions.joinToString(", ")})"
        }
        if (parsedTime.hasExplicitTime) {
            score += 0.24f
            reasons += "explicit time (${parsedTime.matchedExpressions.joinToString(", ")})"
        }

        // Combined date + time + commitment language is a strong high-confidence signal.
        if (parsedTime.hasExplicitDate && parsedTime.hasExplicitTime && commitmentSignals.hasAny) {
            score += 0.06f
            reasons += "complete date+time+commitment match"
        }

        // Vague promise with commitment verb but no temporal anchor stays provisional/low.
        if (!parsedTime.hasExplicitDate && !parsedTime.hasExplicitTime) {
            if (commitmentSignals.strongMatches.any { it in EXPLICIT_REMINDER_CUES }) {
                score = maxOf(score, 0.48f)
                reasons += "explicit reminder phrasing without time"
            } else {
                score = minOf(score, 0.34f)
                reasons += "no date or time expression found"
            }
        }

        // Questions without clear scheduling intent get a slight downward adjustment unless explicit.
        if (rawText.endsWith("?") && !commitmentSignals.hasAny && !parsedTime.hasExplicitTime) {
            score -= 0.15f
            reasons += "open question without commitment"
        }

        // Pure bare numbers or status updates without commitment cues stay below provisional threshold.
        if (!commitmentSignals.hasAny && !(parsedTime.hasExplicitDate && parsedTime.hasExplicitTime)) {
            score = minOf(score, 0.32f)
            reasons += "no commitment verb detected"
        }

        // Prompt H1: self-authored commitments get a +0.10 bonus because plans the user writes themselves
        // are almost always intentional.
        if (signal.isSelf && (commitmentSignals.hasAny || parsedTime.hasExplicitDate || parsedTime.hasExplicitTime)) {
            score += SELF_AUTHORED_CONFIDENCE_BONUS
            reasons += "self-authored plan (+0.10)"
        }

        val finalConfidence = score.coerceIn(0f, 1f)
        val action = summarizeAction(rawText, person)

        return CommitmentCandidate(
            person = person,
            action = action,
            dateTime = parsedTime.epochMillis,
            sourceSignalId = signal.id,
            confidence = finalConfidence,
            reasoning = if (reasons.isEmpty()) "No actionable commitment cues." else reasons.joinToString("; "),
        )
    }

    private fun detectNoiseReason(lower: String): String? {
        if (OTP_REGEX.containsMatchIn(lower)) return "OTP or verification code"
        if (PLEASANTRY_EXACT.any { lower == it || lower == "$it!" || lower == "$it." }) {
            return "social pleasantry"
        }
        if (PLEASANTRY_CONTAINS.any { lower.contains(it) } && !TIME_QUICK_CHECK.containsMatchIn(lower)) {
            return "greeting or congratulatory message"
        }
        if (lower.length <= 4 && !lower.any { it.isDigit() }) {
            return "short conversational reply"
        }
        return null
    }

    private data class CommitmentSignalResult(
        val strongMatches: List<String>,
        val softMatches: List<String>,
    ) {
        val hasAny: Boolean get() = strongMatches.isNotEmpty() || softMatches.isNotEmpty()
    }

    private fun detectCommitmentSignals(lower: String): CommitmentSignalResult {
        val strong = STRONG_COMMITMENT_PATTERNS.mapNotNull { (label, regex) ->
            if (regex.containsMatchIn(lower)) label else null
        }
        val soft = SOFT_COMMITMENT_PATTERNS.mapNotNull { (label, regex) ->
            if (regex.containsMatchIn(lower)) label else null
        }
        return CommitmentSignalResult(strongMatches = strong, softMatches = soft)
    }

    private data class TemporalParseResult(
        val epochMillis: Long?,
        val hasExplicitDate: Boolean,
        val hasExplicitTime: Boolean,
        val matchedExpressions: List<String>,
    )

    private fun parseTemporalInfo(lower: String, now: ZonedDateTime): TemporalParseResult {
        val matched = mutableListOf<String>()

        // Relative duration: "in 2 hours", "in 30 minutes"
        RELATIVE_DURATION_REGEX.find(lower)?.let { m ->
            val amount = m.groupValues[1].toLongOrNull() ?: 1L
            val unit = m.groupValues[2]
            val target = if (unit.startsWith("h")) now.plusHours(amount) else now.plusMinutes(amount)
            matched += m.value
            return TemporalParseResult(
                epochMillis = target.toInstant().toEpochMilli(),
                hasExplicitDate = true,
                hasExplicitTime = true,
                matchedExpressions = matched,
            )
        }

        var date: LocalDate? = null
        var hasExplicitDate = false
        var defaultTimeForDate: LocalTime = LocalTime.of(9, 0)

        when {
            lower.contains("next week") -> {
                date = now.toLocalDate().plusWeeks(1)
                hasExplicitDate = true
                matched += "next week"
            }
            lower.contains("day after tomorrow") -> {
                date = now.toLocalDate().plusDays(2)
                hasExplicitDate = true
                matched += "day after tomorrow"
            }
            TOMORROW_REGEX.containsMatchIn(lower) -> {
                date = now.toLocalDate().plusDays(1)
                hasExplicitDate = true
                matched += "tomorrow"
            }
            TONIGHT_REGEX.containsMatchIn(lower) -> {
                date = now.toLocalDate()
                hasExplicitDate = true
                defaultTimeForDate = LocalTime.of(19, 0)
                matched += "tonight"
            }
            TODAY_REGEX.containsMatchIn(lower) -> {
                date = now.toLocalDate()
                hasExplicitDate = true
                defaultTimeForDate = LocalTime.of(17, 0)
                matched += "today"
            }
            else -> {
                WEEKDAY_REGEX.find(lower)?.let { m ->
                    val prefix = m.groupValues[1].trim()
                    val dayToken = m.groupValues[2].trim()
                    val targetDow = parseDayOfWeek(dayToken)
                    if (targetDow != null) {
                        var candidateDate = now.toLocalDate().with(TemporalAdjusters.next(targetDow))
                        if (prefix == "next" && candidateDate.isBefore(now.toLocalDate().plusDays(7))) {
                            // Keep next upcoming occurrence unless today is already close and "next" implies following week
                            if (now.dayOfWeek == targetDow) {
                                candidateDate = candidateDate.plusWeeks(1)
                            }
                        }
                        date = candidateDate
                        hasExplicitDate = true
                        matched += m.value.trim()
                    }
                }
            }
        }

        var time: LocalTime? = null
        var hasExplicitTime = false

        when {
            lower.contains("noon") -> {
                time = LocalTime.NOON
                hasExplicitTime = true
                matched += "noon"
            }
            lower.contains("midnight") -> {
                time = LocalTime.MIDNIGHT
                hasExplicitTime = true
                matched += "midnight"
            }
            else -> {
                val explicitAmPm = TIME_AMPM_REGEX.find(lower)
                val military = TIME_24H_REGEX.find(lower)
                val barePreposition = TIME_BARE_PREPOSITION_REGEX.find(lower)

                when {
                    explicitAmPm != null -> {
                        val rawHour = explicitAmPm.groupValues[1].toIntOrNull()
                        val rawMin = explicitAmPm.groupValues[2].toIntOrNull() ?: 0
                        val meridiem = explicitAmPm.groupValues[3].lowercase(Locale.US)
                        if (rawHour != null && rawHour in 1..12 && rawMin in 0..59) {
                            val hour24 = when {
                                meridiem == "am" && rawHour == 12 -> 0
                                meridiem == "am" -> rawHour
                                meridiem == "pm" && rawHour == 12 -> 12
                                else -> rawHour + 12
                            }
                            time = LocalTime.of(hour24, rawMin)
                            hasExplicitTime = true
                            matched += explicitAmPm.value.trim()
                        }
                    }
                    military != null -> {
                        val hour = military.groupValues[1].toIntOrNull()
                        val min = military.groupValues[2].toIntOrNull()
                        if (hour != null && min != null && hour in 0..23 && min in 0..59) {
                            time = LocalTime.of(hour, min)
                            hasExplicitTime = true
                            matched += military.value.trim()
                        }
                    }
                    barePreposition != null -> {
                        val rawHour = barePreposition.groupValues[2].toIntOrNull()
                        val rawMin = barePreposition.groupValues[3].toIntOrNull() ?: 0
                        if (rawHour != null && rawHour in 1..23 && rawMin in 0..59) {
                            val mentionsMorning = lower.contains("morning")
                            val inferredHour = when {
                                rawHour > 12 -> rawHour
                                mentionsMorning -> rawHour
                                rawHour in 1..7 -> rawHour + 12 // "by 4", "at 5", "at 7" -> afternoon/evening
                                else -> rawHour
                            }
                            time = LocalTime.of(inferredHour, rawMin)
                            hasExplicitTime = true
                            matched += barePreposition.value.trim()
                        }
                    }
                }
            }
        }

        if (!hasExplicitDate && !hasExplicitTime) {
            return TemporalParseResult(
                epochMillis = null,
                hasExplicitDate = false,
                hasExplicitTime = false,
                matchedExpressions = emptyList(),
            )
        }

        val resolvedTime = time ?: defaultTimeForDate
        var resolvedDate = date ?: now.toLocalDate()
        var candidateDateTime = ZonedDateTime.of(resolvedDate, resolvedTime, zoneId)

        // If only a clock time was specified and that clock time already passed today, roll to tomorrow.
        if (!hasExplicitDate && candidateDateTime.isBefore(now)) {
            resolvedDate = resolvedDate.plusDays(1)
            candidateDateTime = ZonedDateTime.of(resolvedDate, resolvedTime, zoneId)
        }

        return TemporalParseResult(
            epochMillis = candidateDateTime.toInstant().toEpochMilli(),
            hasExplicitDate = hasExplicitDate,
            hasExplicitTime = hasExplicitTime,
            matchedExpressions = matched.distinct(),
        )
    }

    private fun parseDayOfWeek(token: String): DayOfWeek? = when {
        token.startsWith("mon") -> DayOfWeek.MONDAY
        token.startsWith("tue") -> DayOfWeek.TUESDAY
        token.startsWith("wed") -> DayOfWeek.WEDNESDAY
        token.startsWith("thu") -> DayOfWeek.THURSDAY
        token.startsWith("fri") -> DayOfWeek.FRIDAY
        token.startsWith("sat") -> DayOfWeek.SATURDAY
        token.startsWith("sun") -> DayOfWeek.SUNDAY
        else -> null
    }

    private fun summarizeAction(rawText: String, person: String): String {
        val cleaned = rawText
            .replace(Regex("\\s+"), " ")
            .trim()
        val maxLen = 72
        val clipped = if (cleaned.length > maxLen) cleaned.take(maxLen - 1).trimEnd() + "…" else cleaned
        return if (clipped.isEmpty()) "Follow up with $person" else clipped
    }

    companion object {
        const val SELF_AUTHORED_CONFIDENCE_BONUS = 0.10f

        private val OTP_REGEX = Regex(
            """\b(otp|verification code|security code|one[- ]time password|login code|2fa|passcode)\b|\bcode is \d{4,8}\b""",
        )

        private val TIME_QUICK_CHECK = Regex(
            """\b(tomorrow|tonight|monday|tuesday|wednesday|thursday|friday|saturday|sunday|\d{1,2}(:\d{2})?\s*(am|pm)|by \d{1,2}|at \d{1,2})\b""",
        )

        private val PLEASANTRY_EXACT = setOf(
            "happy birthday",
            "hbd",
            "good morning",
            "good afternoon",
            "good evening",
            "good night",
            "thanks",
            "thank you",
            "ty",
            "congrats",
            "congratulations",
            "welcome",
            "you're welcome",
            "okay",
            "ok",
            "sure",
            "lol",
            "haha",
            "nice",
            "great",
            "awesome",
            "amen",
            "how are you",
            "how are you?",
            "what's up",
            "what's up?",
        )

        private val PLEASANTRY_CONTAINS = listOf(
            "happy birthday",
            "merry christmas",
            "happy new year",
            "happy anniversary",
            "congratulations",
            "get well soon",
            "rest in peace",
            "good morning",
            "good night",
            "thank you so much",
            "thanks a lot",
        )

        private val EXPLICIT_REMINDER_CUES = setOf("remind", "don't forget", "deadline")

        private val STRONG_COMMITMENT_PATTERNS: List<Pair<String, Regex>> = listOf(
            "will" to Regex("""\b(i['’]ll|i will|we['’]ll|we will|will|i go|we go)\b"""),
            "coming" to Regex("""\b(coming|come by|come over|stop by|drop by|be there|make we see)\b"""),
            "meet" to Regex("""\b(meet|meeting|standup|sync|zoom|interview|appointment|session|don shift)\b"""),
            "send" to Regex("""\b(send|email|deliver|submit|share|forward)\b"""),
            "call" to Regex("""\b(call|ring|phone|facetime)\b"""),
            "remind" to Regex("""\b(remind|reminder|abeg remind)\b"""),
            "don't forget" to Regex("""\b(don['’]t forget|remember to)\b"""),
            "we should" to Regex("""\b(we should|let['’]s|let us|make we)\b"""),
            "deadline" to Regex("""\b(deadline|due|pay|payment|transfer|pick up|drop off|flight|dentist|doctor|dinner|lunch|coffee)\b"""),
        )

        private val SOFT_COMMITMENT_PATTERNS: List<Pair<String, Regex>> = listOf(
            "can you" to Regex("""\b(can you|could you|please|abeg|need you to|make sure)\b"""),
            "see you" to Regex("""\b(see you|catch up|check in|check on|follow up|touch base)\b"""),
            "scheduled" to Regex("""\b(scheduled|booked|confirmed|reserved|ready|shifted)\b"""),
        )

        private val RELATIVE_DURATION_REGEX = Regex("""\bin\s+(\d{1,2})\s+(hours?|hrs?|minutes?|mins?)\b""")
        private val TOMORROW_REGEX = Regex("""\b(tomorrow|tmrw|tmr)\b""")
        private val TONIGHT_REGEX = Regex("""\btonight\b""")
        private val TODAY_REGEX = Regex("""\btoday\b""")
        private val WEEKDAY_REGEX = Regex(
            """\b(?:(next|this|on)\s+)?(monday|tuesday|wednesday|thursday|friday|saturday|sunday|mon|tues?|wed|thurs?|fri|sat|sun)\b""",
        )

        private val TIME_AMPM_REGEX = Regex("""\b(\d{1,2})(?::(\d{2}))?\s*(am|pm)\b""")
        private val TIME_24H_REGEX = Regex("""\b([01]?\d|2[0-3]):([0-5]\d)\b""")
        private val TIME_BARE_PREPOSITION_REGEX = Regex("""\b(by|at|around|before|after)\s+(\d{1,2})(?::(\d{2}))?\b""")
    }
}
