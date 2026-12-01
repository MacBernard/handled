package com.macbernardsoft.handled.schedule

import com.macbernardsoft.handled.data.ScheduleSurfaceRepository
import com.macbernardsoft.handled.data.ScheduledEntryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.ZonedDateTime

class SurfacePrivacyAndRefreshTest {

    @Test
    fun lockScreenLine_containsOnlyTimeTitleAndLocation_neverExtraSenderOrSignalText() {
        val zone = ZoneOffset.UTC
        val whenMs = LocalDateTime.of(2026, 12, 1, 16, 0).toInstant(zone).toEpochMilli()
        val entry = ScheduledEntryEntity(
            id = 42L,
            title = "Board review",
            person = "SecretContactName",
            scheduledFor = whenMs,
            location = "Room 4B",
            sourceSignalId = 99L,
            status = ScheduledEntryEntity.STATUS_CONFIRMED,
            confidence = 0.92f,
            createdAt = whenMs - 10_000L,
        )

        val item = ScheduleSurfaceRepository.toSurfaceItem(entry, autoThreshold = 0.80f)
        assertTrue(item.isHighConfidence)

        val line = ScheduleSurfaceRepository.formatLockScreenLine(item, zone)
        assertTrue(line.contains("Board review"))
        assertTrue(line.contains("Room 4B"))
        assertFalse(line.contains("SecretContactName"))
    }

    @Test
    fun midnightDelay_targetsJustAfterNextMidnight() {
        val now = ZonedDateTime.of(2026, 12, 1, 23, 0, 0, 0, ZoneOffset.UTC)
        val delayMs = SurfaceRefreshScheduler.computeMillisUntilNextMidnight(now)
        assertEquals((60L * 60L + 15L) * 1000L, delayMs)
    }
}
