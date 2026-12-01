package com.macbernardsoft.handled.schedule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class ConflictCounselorTest {
    private val zone = ZoneOffset.UTC
    private val now = LocalDateTime.of(2026, 12, 1, 9, 0).toInstant(zone).toEpochMilli()

    @Test
    fun overlapThreshold_requiresAtLeast30MinutesAndHighConfidence() {
        val startA = LocalDateTime.of(2026, 12, 1, 14, 0).toInstant(zone).toEpochMilli()
        val endA = LocalDateTime.of(2026, 12, 1, 15, 0).toInstant(zone).toEpochMilli()
        val startB = LocalDateTime.of(2026, 12, 1, 14, 30).toInstant(zone).toEpochMilli()
        val endB = LocalDateTime.of(2026, 12, 1, 15, 30).toInstant(zone).toEpochMilli()

        val overlap = ConflictCounselor.computeOverlapMinutes(startA, endA, startB, endB)
        assertEquals(30, overlap)
        assertTrue(ConflictCounselor.shouldAutoOpenConflictSheet(0.80f, overlap))
        assertFalse(ConflictCounselor.shouldAutoOpenConflictSheet(0.79f, overlap))
        assertFalse(ConflictCounselor.shouldAutoOpenConflictSheet(0.95f, 25))
    }

    @Test
    fun overlappingCommitment_recommendsRescheduleWithSameDayGapsAndCancelDraft() {
        val eventStart = LocalDateTime.of(2026, 12, 1, 14, 0).toInstant(zone).toEpochMilli()
        val busy = listOf(
            BusyInterval(
                startMillis = LocalDateTime.of(2026, 12, 1, 13, 30).toInstant(zone).toEpochMilli(),
                endMillis = LocalDateTime.of(2026, 12, 1, 15, 0).toInstant(zone).toEpochMilli(),
                title = "Design review",
            ),
        )

        val advice = ConflictCounselor.advise(
            entryTitle = "Client call",
            person = "Peanches",
            scheduledForMillis = eventStart,
            durationMinutes = 60,
            busyIntervals = busy,
            userSignaledCantMakeIt = false,
            hasContactInfo = true,
            nowMillis = now,
            zoneId = zone,
        )

        assertTrue(advice.hasOverlapConflict)
        assertEquals(60, advice.maxOverlapMinutes)
        assertEquals(ConflictOption.RESCHEDULE, advice.recommendedOption)
        assertTrue(advice.rescheduleProposals.size in 2..3)
        assertTrue(advice.rescheduleProposals.first().reasonClause.contains("Same day"))
        assertNotNull(advice.politeCancelDraft)
        assertTrue(advice.politeCancelDraft!!.contains("Peanches"))
    }

    @Test
    fun noContactInfo_omitsPoliteCancelDraft() {
        val eventStart = LocalDateTime.of(2026, 12, 1, 14, 0).toInstant(zone).toEpochMilli()
        val advice = ConflictCounselor.advise(
            entryTitle = "Solo errand",
            person = "Self",
            scheduledForMillis = eventStart,
            durationMinutes = 60,
            busyIntervals = emptyList(),
            userSignaledCantMakeIt = true,
            hasContactInfo = false,
            nowMillis = now,
            zoneId = zone,
        )
        assertNull(advice.politeCancelDraft)
        assertEquals(ConflictOption.RESCHEDULE, advice.recommendedOption)
    }
}
