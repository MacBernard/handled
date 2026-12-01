package com.macbernardsoft.handled.schedule

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

data class BusyInterval(
    val startMillis: Long,
    val endMillis: Long,
    val title: String,
    val sourceEntryId: Long? = null,
)

data class RescheduleProposal(
    val startMillis: Long,
    val endMillis: Long,
    val reasonClause: String,
)

enum class ConflictOption(val label: String) {
    KEEP_AS_IS("Keep as is"),
    RESCHEDULE("Reschedule"),
    CANCEL("Cancel"),
    SNOOZE_IGNORE("Snooze / Ignore"),
}

data class ConflictAdvice(
    val conflictingTitles: List<String>,
    val maxOverlapMinutes: Int,
    val recommendedOption: ConflictOption,
    val reasoningOneSentence: String,
    val rescheduleProposals: List<RescheduleProposal>,
    val politeCancelDraft: String?,
) {
    val hasOverlapConflict: Boolean
        get() = maxOverlapMinutes >= ConflictCounselor.CONFLICT_OVERLAP_MINUTES
}

/**
 * Pure JVM-testable conflict counselor for Prompt F1:
 * - Triggers automatically when a high-confidence commitment (>= 0.80) overlaps an existing
 *   event by >= 30 minutes, or whenever the user marks an entry as "can't make it".
 * - Proposes 2–3 calendar-gap reschedule slots (same day first, then nearest free days)
 *   labeled with one clause on why each fits.
 * - Pre-fills a polite cancellation draft when contact/person info exists (never auto-sent).
 */
object ConflictCounselor {
    const val CONFLICT_OVERLAP_MINUTES = 30
    const val AUTO_SHEET_CONFIDENCE_THRESHOLD = 0.80f
    private const val MIN_DAY_HOUR = 8
    private const val MAX_DAY_HOUR = 20

    fun shouldAutoOpenConflictSheet(
        confidence: Float,
        overlapMinutes: Int,
    ): Boolean = confidence >= AUTO_SHEET_CONFIDENCE_THRESHOLD && overlapMinutes >= CONFLICT_OVERLAP_MINUTES

    fun computeOverlapMinutes(
        startA: Long,
        endA: Long,
        startB: Long,
        endB: Long,
    ): Int {
        val overlapStart = maxOf(startA, startB)
        val overlapEnd = minOf(endA, endB)
        if (overlapEnd <= overlapStart) return 0
        return ((overlapEnd - overlapStart) / 60_000L).toInt()
    }

    fun advise(
        entryTitle: String,
        person: String,
        scheduledForMillis: Long,
        durationMinutes: Int,
        busyIntervals: List<BusyInterval>,
        userSignaledCantMakeIt: Boolean,
        hasContactInfo: Boolean,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        excludeEntryId: Long? = null,
    ): ConflictAdvice {
        val durMs = durationMinutes.coerceAtLeast(30) * 60_000L
        val entryEnd = scheduledForMillis + durMs

        val otherBusy = busyIntervals.filter { it.sourceEntryId == null || it.sourceEntryId != excludeEntryId }
        val overlapping = otherBusy.mapNotNull { busy ->
            val mins = computeOverlapMinutes(scheduledForMillis, entryEnd, busy.startMillis, busy.endMillis)
            if (mins >= CONFLICT_OVERLAP_MINUTES) busy to mins else null
        }
        val maxOverlap = overlapping.maxOfOrNull { it.second } ?: 0
        val conflictingTitles = overlapping.map { it.first.title }.distinct()

        val proposals = findRescheduleProposals(
            originalStartMillis = scheduledForMillis,
            durationMinutes = durationMinutes.coerceAtLeast(30),
            busyIntervals = otherBusy,
            nowMillis = nowMillis,
            zoneId = zoneId,
        )

        val recommended: ConflictOption
        val reasoning: String
        when {
            userSignaledCantMakeIt && proposals.isNotEmpty() -> {
                recommended = ConflictOption.RESCHEDULE
                reasoning = "Since you can't make the original slot, moving it to ${
                    formatShortSlot(proposals.first().startMillis, zoneId)
                } keeps the commitment without colliding."
            }
            userSignaledCantMakeIt -> {
                recommended = ConflictOption.CANCEL
                reasoning = "Your upcoming days look full, so cancelling politely now respects ${person.ifBlank { "their" }}'s time."
            }
            maxOverlap >= CONFLICT_OVERLAP_MINUTES && proposals.isNotEmpty() -> {
                recommended = ConflictOption.RESCHEDULE
                val clashName = conflictingTitles.firstOrNull() ?: "another event"
                reasoning = "This overlaps \"$clashName\" by ${maxOverlap}m, and ${
                    formatShortSlot(proposals.first().startMillis, zoneId)
                } is cleanly open."
            }
            maxOverlap >= CONFLICT_OVERLAP_MINUTES -> {
                recommended = ConflictOption.SNOOZE_IGNORE
                val clashName = conflictingTitles.firstOrNull() ?: "another event"
                reasoning = "This overlaps \"$clashName\" by ${maxOverlap}m with no clear nearby gap, so snoozing lets you decide closer to start time."
            }
            else -> {
                recommended = ConflictOption.KEEP_AS_IS
                reasoning = "No schedule overlap was detected, so keeping this commitment as scheduled is the cleanest option."
            }
        }

        val cleanPerson = person.trim()
        val cancelDraft = if (hasContactInfo && cleanPerson.isNotEmpty() && !cleanPerson.equals("Self", ignoreCase = true) && !cleanPerson.equals("Unknown", ignoreCase = true)) {
            "Hi $cleanPerson, something came up and I won't be able to make \"$entryTitle\". Can we find another time that works?"
        } else {
            null
        }

        return ConflictAdvice(
            conflictingTitles = conflictingTitles,
            maxOverlapMinutes = maxOverlap,
            recommendedOption = recommended,
            reasoningOneSentence = reasoning,
            rescheduleProposals = proposals,
            politeCancelDraft = cancelDraft,
        )
    }

    fun findRescheduleProposals(
        originalStartMillis: Long,
        durationMinutes: Int,
        busyIntervals: List<BusyInterval>,
        nowMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
        maxProposals: Int = 3,
    ): List<RescheduleProposal> {
        val durMs = durationMinutes.coerceAtLeast(30) * 60_000L
        val stepMs = 30L * 60_000L
        val originalDate = Instant.ofEpochMilli(originalStartMillis).atZone(zoneId).toLocalDate()
        val today = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
        val startDate = if (originalDate.isBefore(today)) today else originalDate
        val earliestAllowed = maxOf(nowMillis + 30L * 60_000L, startDate.atTime(MIN_DAY_HOUR, 0).atZone(zoneId).toInstant().toEpochMilli())

        val proposals = mutableListOf<RescheduleProposal>()

        for (dayOffset in 0..4) {
            if (proposals.size >= maxProposals) break
            val day = startDate.plusDays(dayOffset.toLong())
            val dayStart = ZonedDateTime.of(day, LocalTime.of(MIN_DAY_HOUR, 0), zoneId).toInstant().toEpochMilli()
            val dayEnd = ZonedDateTime.of(day, LocalTime.of(MAX_DAY_HOUR, 0), zoneId).toInstant().toEpochMilli()

            var cursor = if (dayOffset == 0) roundUpToHalfHour(maxOf(dayStart, earliestAllowed)) else dayStart
            var addedForDay = 0
            val maxPerDay = if (dayOffset == 0) 2 else 1

            while (cursor + durMs <= dayEnd && proposals.size < maxProposals && addedForDay < maxPerDay) {
                val candidateEnd = cursor + durMs
                // Skip exact original conflicting time
                val tooCloseToOriginal = kotlin.math.abs(cursor - originalStartMillis) < 30L * 60_000L
                val collides = busyIntervals.any { b ->
                    computeOverlapMinutes(cursor, candidateEnd, b.startMillis, b.endMillis) > 0
                }
                val tooCloseToExistingProposal = proposals.any { p ->
                    kotlin.math.abs(cursor - p.startMillis) < 90L * 60_000L
                }

                if (!tooCloseToOriginal && !collides && !tooCloseToExistingProposal) {
                    val gapAfterMins = computeClearRunwayMinutes(cursor, dayEnd, busyIntervals)
                    val clause = buildReasonClause(dayOffset = dayOffset, day = day, startMillis = cursor, runwayMins = gapAfterMins, zoneId = zoneId)
                    proposals += RescheduleProposal(
                        startMillis = cursor,
                        endMillis = candidateEnd,
                        reasonClause = clause,
                    )
                    addedForDay++
                    cursor += maxOf(durMs, 90L * 60_000L)
                } else {
                    cursor += stepMs
                }
            }
        }

        return proposals
    }

    private fun computeClearRunwayMinutes(
        startMillis: Long,
        dayEndMillis: Long,
        busyIntervals: List<BusyInterval>,
    ): Int {
        val nextBusyStart = busyIntervals
            .filter { it.startMillis >= startMillis }
            .minOfOrNull { it.startMillis }
            ?: dayEndMillis
        return ((minOf(nextBusyStart, dayEndMillis) - startMillis) / 60_000L).toInt().coerceAtLeast(30)
    }

    private fun buildReasonClause(
        dayOffset: Int,
        day: LocalDate,
        startMillis: Long,
        runwayMins: Int,
        zoneId: ZoneId,
    ): String {
        val hour = Instant.ofEpochMilli(startMillis).atZone(zoneId).hour
        val period = when (hour) {
            in 8..11 -> "morning"
            in 12..16 -> "afternoon"
            else -> "evening"
        }
        val runwayLabel = if (runwayMins >= 120) "${runwayMins / 60}h open block" else "${runwayMins}m clear gap"
        return when (dayOffset) {
            0 -> "Same day · $runwayLabel in the $period"
            1 -> "Next day · $runwayLabel in the $period"
            else -> "${DateTimeFormatter.ofPattern("EEE").format(day)} · $runwayLabel in the $period"
        }
    }

    private fun roundUpToHalfHour(millis: Long): Long {
        val halfHour = 30L * 60_000L
        return ((millis + halfHour - 1) / halfHour) * halfHour
    }

    private fun formatShortSlot(millis: Long, zoneId: ZoneId): String {
        val zdt = Instant.ofEpochMilli(millis).atZone(zoneId)
        val today = LocalDate.now(zoneId)
        val time = DateTimeFormatter.ofPattern("h:mm a").format(zdt)
        return when (zdt.toLocalDate()) {
            today -> "today at $time"
            today.plusDays(1) -> "tomorrow at $time"
            else -> "${DateTimeFormatter.ofPattern("EEE").format(zdt)} at $time"
        }
    }
}
