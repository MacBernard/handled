package com.macbernardsoft.handled.schedule

import com.macbernardsoft.handled.data.ScheduledEntryEntity
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.ZonedDateTime

class DailyBriefingAndGroupingTest {

    @Test
    fun briefingDelay_before7am_targetsSameDay7am() {
        val now = ZonedDateTime.of(2026, 12, 1, 5, 30, 0, 0, ZoneOffset.UTC)
        val delayMs = DailyBriefingScheduler.computeInitialDelayMillis(now)
        assertEquals(90L * 60L * 1000L, delayMs)
    }

    @Test
    fun briefingDelay_after7am_targetsTomorrow7am() {
        val now = ZonedDateTime.of(2026, 12, 1, 9, 0, 0, 0, ZoneOffset.UTC)
        val delayMs = DailyBriefingScheduler.computeInitialDelayMillis(now)
        assertEquals(22L * 60L * 60L * 1000L, delayMs)
    }

    @Test
    fun grouping_splitsTodayByTimeOfDayAndThenUpcoming() {
        val zone = ZoneOffset.UTC
        val now = LocalDateTime.of(2026, 12, 1, 8, 0).toInstant(zone).toEpochMilli()
        val morning = LocalDateTime.of(2026, 12, 1, 10, 0).toInstant(zone).toEpochMilli()
        val afternoon = LocalDateTime.of(2026, 12, 1, 15, 0).toInstant(zone).toEpochMilli()
        val evening = LocalDateTime.of(2026, 12, 1, 19, 30).toInstant(zone).toEpochMilli()
        val tomorrow = LocalDateTime.of(2026, 12, 2, 11, 0).toInstant(zone).toEpochMilli()

        val entries = listOf(
            entry(1, "Tomorrow sync", tomorrow, ScheduledEntryEntity.STATUS_CONFIRMED),
            entry(2, "Evening dinner", evening, ScheduledEntryEntity.STATUS_CONFIRMED),
            entry(3, "Morning standup", morning, ScheduledEntryEntity.STATUS_CONFIRMED),
            entry(4, "Afternoon call", afternoon, ScheduledEntryEntity.STATUS_CONFIRMED),
            entry(5, "Provisional ignored here", afternoon, ScheduledEntryEntity.STATUS_PROVISIONAL),
        )

        val sections = ScheduleGrouping.groupConfirmedEntries(entries, now, zone)
        assertEquals(
            listOf("Today · Morning", "Today · Afternoon", "Today · Evening", "Upcoming"),
            sections.map { it.title },
        )
        assertEquals(1, sections[0].entries.size)
        assertEquals("Morning standup", sections[0].entries.first().title)
        assertEquals("Upcoming", sections.last().title)
        assertEquals("Tomorrow sync", sections.last().entries.first().title)
    }

    private fun entry(id: Long, title: String, whenMs: Long, status: String) = ScheduledEntryEntity(
        id = id,
        title = title,
        person = "Test",
        scheduledFor = whenMs,
        sourceSignalId = null,
        status = status,
        createdAt = whenMs - 10_000L,
    )
}
