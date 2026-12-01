package com.macbernardsoft.handled.schedule

import com.macbernardsoft.handled.data.CalendarEventEntity
import com.macbernardsoft.handled.data.ScheduledEntryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class UnifiedActivityMergerTest {
    private val zone = ZoneId.of("UTC")

    private fun millis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    private fun entry(
        id: Long,
        title: String,
        person: String,
        startMillis: Long,
        status: String = ScheduledEntryEntity.STATUS_CONFIRMED,
        confidence: Float = 0.90f,
        isManual: Boolean = false,
        location: String? = null,
    ) = ScheduledEntryEntity(
        id = id,
        title = title,
        person = person,
        scheduledFor = startMillis,
        durationMinutes = 60,
        location = location,
        sourceSignalId = if (isManual) null else id,
        status = status,
        confidence = confidence,
        createdAt = startMillis - 3_600_000L,
        isManualCapture = isManual,
    )

    private fun calEvent(
        key: String,
        title: String,
        startMillis: Long,
        durationMinutes: Long = 60,
        location: String? = null,
    ) = CalendarEventEntity(
        eventKey = key,
        calendarEventId = key.hashCode().toLong(),
        title = title,
        startMillis = startMillis,
        endMillis = startMillis + durationMinutes * 60_000L,
        location = location,
        syncedAt = startMillis - 60_000L,
    )

    @Test
    fun tagsCalendarOnlyAndManualEntriesDistinctly() {
        val tenAm = millis(2026, 12, 2, 10, 0)
        val twoPm = millis(2026, 12, 2, 14, 0)

        val merged = UnifiedActivityMerger.merge(
            scheduledEntries = listOf(
                entry(id = 1, title = "Pick up dry cleaning", person = "Manual", startMillis = twoPm, isManual = true),
            ),
            calendarEvents = listOf(
                calEvent(key = "cal_10am", title = "Dentist Appointment", startMillis = tenAm, location = "Clinic"),
            ),
            zoneId = zone,
        )

        assertEquals(2, merged.size)

        val first = merged[0]
        assertEquals("Dentist Appointment", first.title)
        assertTrue(first.isFromCalendar)
        assertFalse(first.isManual)
        assertEquals(listOf("From your calendar"), first.sourceTags)
        assertNull(first.scheduledEntry)
        assertNotNull(first.calendarEvent)
        assertEquals("Clinic", first.location)

        val second = merged[1]
        assertEquals("Pick up dry cleaning", second.title)
        assertTrue(second.isManual)
        assertFalse(second.isFromCalendar)
        assertEquals(listOf("Manual"), second.sourceTags)
        assertNotNull(second.scheduledEntry)
        assertNull(second.calendarEvent)
    }

    @Test
    fun mergesCaughtCommitmentAndCalendarEventWithin15MinFuzzyMatch() {
        val fivePm = millis(2026, 12, 2, 17, 0)
        val fiveTenPm = millis(2026, 12, 2, 17, 10) // 10 minutes apart, same day

        val merged = UnifiedActivityMerger.merge(
            scheduledEntries = listOf(
                entry(
                    id = 42,
                    title = "Board meeting by 5pm tomorrow",
                    person = "Ada",
                    startMillis = fivePm,
                    confidence = 0.85f,
                ),
            ),
            calendarEvents = listOf(
                calEvent(
                    key = "cal_board",
                    title = "Quarterly Board Meeting",
                    startMillis = fiveTenPm,
                    location = "Conference Room B",
                ),
            ),
            packageLabelResolver = { "WhatsApp" },
            zoneId = zone,
        )

        // Deduplicated into ONE dual-source card
        assertEquals(1, merged.size)
        val card = merged.single()
        assertEquals("Quarterly Board Meeting", card.title)
        assertEquals("Conference Room B", card.location)
        assertTrue(card.isFromCalendar)
        assertEquals(listOf("WhatsApp", "From your calendar"), card.sourceTags)
        assertEquals("WhatsApp · From your calendar", card.sourceBadgeText)
        assertNotNull(card.scheduledEntry)
        assertNotNull(card.calendarEvent)
        assertTrue(card.confidence >= 0.95f)
    }

    @Test
    fun doesNotMergeWhenOver15MinutesApartOrDifferentTitles() {
        val threePm = millis(2026, 12, 2, 15, 0)
        val threeTwentyPm = millis(2026, 12, 2, 15, 20) // 20 min apart (>15m)
        val fourPm = millis(2026, 12, 2, 16, 0)

        val merged = UnifiedActivityMerger.merge(
            scheduledEntries = listOf(
                entry(id = 1, title = "Design review", person = "Sam", startMillis = threePm),
                entry(id = 2, title = "Call Mom", person = "Mom", startMillis = fourPm),
            ),
            calendarEvents = listOf(
                calEvent(key = "cal_design_late", title = "Design review", startMillis = threeTwentyPm),
                calEvent(key = "cal_gym", title = "Gym session", startMillis = fourPm),
            ),
            zoneId = zone,
        )

        assertEquals(4, merged.size)
    }

    @Test
    fun groupsHomeSectionsAndExcludesProvisionalEntries() {
        val now = millis(2026, 12, 2, 8, 0)
        val morning = millis(2026, 12, 2, 9, 30)
        val afternoon = millis(2026, 12, 2, 14, 0)
        val evening = millis(2026, 12, 2, 19, 0)
        val tomorrow = millis(2026, 12, 3, 11, 0)

        val merged = UnifiedActivityMerger.merge(
            scheduledEntries = listOf(
                entry(id = 1, title = "Confirmed evening dinner", person = "Mom", startMillis = evening),
                entry(
                    id = 2,
                    title = "Provisional maybe lunch",
                    person = "Dan",
                    startMillis = afternoon,
                    status = ScheduledEntryEntity.STATUS_PROVISIONAL,
                    confidence = 0.65f,
                ),
            ),
            calendarEvents = listOf(
                calEvent(key = "cal_am", title = "Standup", startMillis = morning),
                calEvent(key = "cal_tmrw", title = "Flight", startMillis = tomorrow),
            ),
            zoneId = zone,
        )

        val sections = UnifiedActivityMerger.groupUnifiedActivities(
            activities = merged,
            nowMillis = now,
            zoneId = zone,
        )

        assertEquals(
            listOf("Today · Morning", "Today · Evening", "Upcoming"),
            sections.map { it.title },
        )
        assertEquals("Standup", sections[0].items.single().title)
        assertEquals("Confirmed evening dinner", sections[1].items.single().title)
        assertEquals("Flight", sections[2].items.single().title)
    }
}
