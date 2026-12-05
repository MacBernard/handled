package com.macbernardsoft.handled.schedule

import com.macbernardsoft.handled.data.CapturedSignalEntity
import com.macbernardsoft.handled.data.ContactEntity
import com.macbernardsoft.handled.data.ScheduledEntryEntity
import com.macbernardsoft.handled.data.TravelItineraryEntity
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * Prompt P3 #1: Pre-meeting brief built on-device from existing Handled stores.
 */
data class MeetingPrepBrief(
    val activityKey: String,
    val activityTitle: String,
    val startMillis: Long,
    val personName: String,
    val personChannelOrAddress: String,
    val lastTwoExchanges: List<String>,
    val relatedCommitments: List<String>,
    val confirmationPrompt: String,
    val isWithin30MinWindow: Boolean,
)

/**
 * Prompt P3 #2: Commitment the OTHER party made to the user ("Owed to you").
 */
data class OwedFollowUpCandidate(
    val person: String,
    val promiseSummary: String,
    val chaseDateMillis: Long,
    val politeNudgeDraft: String,
)

/**
 * Prompt P3 #3: Proactive night-before logistics for tomorrow's first >30m commitment.
 */
data class NightBeforeTravelBrief(
    val activityTitle: String,
    val destination: String?,
    val startMillis: Long,
    val leaveByMillis: Long,
    val summaryLine: String,
)

/**
 * Prompt P3: Pure, 100% JVM-testable anticipation engine (Prep Briefs, Follow-Up Chasing,
 * and Proactive Night-Before Logistics). Every output is advisory — never auto-sends.
 */
object AnticipatorEngine {
    private const val THIRTY_MINUTES_MS = 30L * 60L * 1000L

    private val OWED_PATTERNS = listOf(
        Regex("""\b(?:i['’]?ll|i\s+will|i\s+go)\s+(?:send|share|forward|email|mail|drop|bring|deliver|update\s+you|get\s+back\s+to\s+you|call\s+you\s+back|revert)\b""", RegexOption.IGNORE_CASE),
        Regex("""\blet\s+me\s+(?:get\s+back\s+to\s+you|check\s+and\s+(?:revert|get\s+back)|send\s+(?:it|that|you))\b""", RegexOption.IGNORE_CASE),
        Regex("""\bwill\s+(?:send|share|forward|get\s+back\s+to\s+you|update\s+you|revert)\b""", RegexOption.IGNORE_CASE),
        Regex("""\bpromise\s+to\s+send\b""", RegexOption.IGNORE_CASE),
    )

    private val PROMISED_WEEKDAY_REGEX = Regex(
        """\b(?:on|by|next|this)?\s*(monday|tuesday|wednesday|thursday|friday|saturday|sunday)\b""",
        RegexOption.IGNORE_CASE,
    )

    fun isWithinPrepWindow(startMillis: Long, nowMillis: Long): Boolean {
        val delta = startMillis - nowMillis
        return delta in 1L..THIRTY_MINUTES_MS
    }

    /**
     * Prompt P3 #1: Builds an on-device prep brief for any activity involving another person.
     */
    fun buildMeetingPrepBrief(
        activity: UnifiedActivity,
        recentSignals: List<CapturedSignalEntity>,
        allEntries: List<ScheduledEntryEntity>,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): MeetingPrepBrief? {
        val rawPerson = activity.person?.trim().orEmpty()
        if (rawPerson.isEmpty() ||
            rawPerson.equals("Self", ignoreCase = true) ||
            rawPerson.equals("Manual", ignoreCase = true) ||
            rawPerson.equals("Unknown", ignoreCase = true)
        ) {
            return null
        }

        val matchingSignals = recentSignals
            .filter { sig ->
                sig.sender.equals(rawPerson, ignoreCase = true) ||
                    sig.title.contains(rawPerson, ignoreCase = true)
            }
            .sortedByDescending { it.postedAt }

        val channelLabel = activity.scheduledEntry?.sourcePackage
            ?.let { ContactEntity.appLabelForPackage(it) }
            ?: matchingSignals.firstOrNull()?.packageName?.let { ContactEntity.appLabelForPackage(it) }
            ?: activity.sourceBadgeText

        val addressOrHandle = activity.scheduledEntry?.senderIdentifier
            ?.takeIf { it.isNotBlank() && !it.equals(rawPerson, ignoreCase = true) }
        val channelSummary = if (addressOrHandle != null) "$channelLabel · $addressOrHandle" else channelLabel

        val lastTwo = matchingSignals
            .take(2)
            .map { sig ->
                val who = if (sig.isSelf) "You" else sig.sender
                "$who: \"${sig.text.trim().take(120)}\""
            }

        val related = allEntries
            .filter { entry ->
                entry.id != activity.scheduledEntry?.id &&
                    entry.status in setOf(ScheduledEntryEntity.STATUS_CONFIRMED, ScheduledEntryEntity.STATUS_PROVISIONAL) &&
                    entry.person.equals(rawPerson, ignoreCase = true)
            }
            .sortedBy { it.scheduledFor }
            .take(3)
            .map { entry ->
                val t = HandledNotifier.formatHumanTime(entry.scheduledFor)
                "${entry.title} ($t)"
            }

        val loc = activity.location?.trim()?.takeIf { it.isNotEmpty() }
        val confirmLine = when {
            loc != null -> "Confirm $loc and start time with $rawPerson."
            related.isNotEmpty() -> "Confirm \"${activity.title}\" and check status on ${related.first()}."
            else -> "Confirm \"${activity.title}\" agenda and timing with $rawPerson."
        }

        return MeetingPrepBrief(
            activityKey = activity.uniqueKey,
            activityTitle = activity.title,
            startMillis = activity.startMillis,
            personName = rawPerson,
            personChannelOrAddress = channelSummary,
            lastTwoExchanges = lastTwo,
            relatedCommitments = related,
            confirmationPrompt = confirmLine,
            isWithin30MinWindow = isWithinPrepWindow(activity.startMillis, nowMillis),
        )
    }

    /**
     * Prompt P3 #2: Detects commitments the OTHER party made to the user
     * ("I'll send it tomorrow", "let me get back to you") and schedules a quiet chase on the promised day.
     */
    fun detectOwedCommitment(
        sender: String,
        text: String,
        postedAtMillis: Long,
        isSelf: Boolean,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): OwedFollowUpCandidate? {
        if (isSelf) return null
        val cleanSender = sender.trim()
        val cleanText = text.trim()
        if (cleanSender.isEmpty() || cleanText.isEmpty()) return null

        val hit = OWED_PATTERNS.firstOrNull { it.containsMatchIn(cleanText) } ?: return null
        val refZdt = Instant.ofEpochMilli(postedAtMillis).atZone(zoneId)
        val refDate = refZdt.toLocalDate()
        val lower = cleanText.lowercase(Locale.US)

        val promisedDate: LocalDate = when {
            lower.contains("tomorrow") -> refDate.plusDays(1)
            lower.contains("next week") -> refDate.plusDays(7)
            lower.contains("later today") || lower.contains("tonight") -> refDate
            else -> {
                val dowMatch = PROMISED_WEEKDAY_REGEX.find(lower)?.groupValues?.get(1)
                val dow = dowMatch?.let { parseDayOfWeek(it) }
                if (dow != null) {
                    refDate.with(TemporalAdjusters.next(dow))
                } else {
                    // Default quiet follow-up next morning at 10:00
                    refDate.plusDays(1)
                }
            }
        }

        val chaseTime = if (promisedDate == refDate) {
            refZdt.plusHours(4).toLocalTime().coerceAtMost(LocalTime.of(19, 0))
        } else {
            LocalTime.of(10, 0)
        }
        val chaseMillis = ZonedDateTime.of(promisedDate, chaseTime, zoneId).toInstant().toEpochMilli()
        val summary = cleanText.take(90)
        val nudge = "Hi $cleanSender, following up gently on your note (\"${cleanText.take(65)}\") whenever you have a moment."

        return OwedFollowUpCandidate(
            person = cleanSender,
            promiseSummary = summary,
            chaseDateMillis = chaseMillis,
            politeNudgeDraft = nudge,
        )
    }

    /**
     * Prompt P3 #3: Proactive night-before logistics.
     * When tomorrow's first commitment requires >30 minutes of travel (from G2 travel itineraries),
     * returns the leave-by brief to show automatically in the evening/morning briefing.
     */
    fun buildNightBeforeTravelBrief(
        tomorrowActivities: List<UnifiedActivity>,
        travelItineraries: List<TravelItineraryEntity>,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): NightBeforeTravelBrief? {
        val tomorrow = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate().plusDays(1)
        val startTomorrow = tomorrow.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val endTomorrow = tomorrow.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()

        val firstTomorrow = tomorrowActivities
            .filter { it.startMillis in startTomorrow until endTomorrow }
            .minByOrNull { it.startMillis }
            ?: return null

        val linkedItin = firstTomorrow.travelItinerary
            ?: travelItineraries.firstOrNull { itin ->
                (firstTomorrow.scheduledEntry?.id != null && itin.linkedActivityId == firstTomorrow.scheduledEntry.id) ||
                    (itin.departureMillis in startTomorrow until endTomorrow)
            }
            ?: return null

        // Only surface proactively when travel + buffer exceeds 30 minutes
        val leadMinutes = ((firstTomorrow.startMillis - linkedItin.departureMillis) / 60_000L)
            .let { diff -> if (diff > 30L) diff else if (linkedItin.isFlight) 120L else 45L }
        if (leadMinutes <= 30L) return null

        val leaveBy = (firstTomorrow.startMillis - leadMinutes * 60_000L)
            .coerceAtLeast(startTomorrow)
        val timeFmt = DateTimeFormatter.ofPattern("h:mm a", Locale.US).withZone(zoneId)
        val leaveText = timeFmt.format(Instant.ofEpochMilli(leaveBy))
        val startText = timeFmt.format(Instant.ofEpochMilli(firstTomorrow.startMillis))
        val destPart = linkedItin.destination.takeIf { it.isNotBlank() }?.let { " to $it" }.orEmpty()

        return NightBeforeTravelBrief(
            activityTitle = firstTomorrow.title,
            destination = linkedItin.destination.takeIf { it.isNotBlank() },
            startMillis = firstTomorrow.startMillis,
            leaveByMillis = leaveBy,
            summaryLine = "Leave by $leaveText for ${firstTomorrow.title}$destPart ($startText tomorrow).",
        )
    }

    private fun LocalTime.coerceAtMost(max: LocalTime): LocalTime = if (this.isAfter(max)) max else this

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
