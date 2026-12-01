package com.macbernardsoft.handled.travel

import com.macbernardsoft.handled.data.ScheduledEntryEntity
import com.macbernardsoft.handled.data.TravelItineraryEntity
import com.macbernardsoft.handled.schedule.UnifiedActivityMerger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class TravelModuleTest {
    private val utc = ZoneId.of("UTC")

    @Test
    fun detectsTravelCommitmentsAndExtractsOriginDestination() {
        assertTrue(TravelExtractor.isTravelCommitment("Flight from Lagos to Abuja tomorrow at 8am"))
        assertTrue(TravelExtractor.isTravelCommitment("Out-of-town board summit in London"))
        assertFalse(TravelExtractor.isTravelCommitment("Call Mom at 4pm"))

        val depart = ZonedDateTime.of(2026, 12, 3, 8, 30, 0, 0, utc).toInstant().toEpochMilli()
        val draft = TravelExtractor.extractItineraryDraft(
            title = "Flight from Lagos to Abuja",
            location = null,
            rawSignalText = "Your Air Peace flight from Lagos to Abuja departs at 8:30am tomorrow.",
            startMillis = depart,
        )

        assertEquals("Lagos", draft.origin)
        assertEquals("Abuja", draft.destination)
        assertTrue(draft.isFlight)
        assertTrue(draft.returnMillis > draft.departureMillis)
    }

    @Test
    fun computesPeakVsOffPeakDriveTimeAndBuildsOutboundPlusReturnLegs() {
        val peakMorning = ZonedDateTime.of(2026, 12, 3, 8, 30, 0, 0, utc).toInstant().toEpochMilli()
        val lateNight = ZonedDateTime.of(2026, 12, 3, 23, 0, 0, 0, utc).toInstant().toEpochMilli()

        val peakHold = TravelExtractor.estimateDriveAndHold("Abuja", peakMorning, isFlight = true, zoneId = utc)
        val quietHold = TravelExtractor.estimateDriveAndHold("Abuja", lateNight, isFlight = true, zoneId = utc)

        assertTrue(peakHold.driveMinutes > quietHold.driveMinutes)
        assertEquals(90, peakHold.arrivalBufferMinutes)
        assertTrue(peakHold.holdTriggerMillis < peakMorning)

        val itin = TravelItineraryEntity(
            id = 5L,
            linkedActivityId = 12L,
            tripTitle = "Lagos → Abuja",
            origin = "Lagos",
            destination = "Abuja",
            departureMillis = peakMorning,
            returnMillis = peakMorning + 24L * 3_600_000L,
            isFlight = true,
            holdsScheduled = true,
            createdAt = peakMorning - 10_000L,
        )
        val legs = TravelExtractor.buildStructuredLegs(itin, zoneId = utc)
        assertEquals(2, legs.size)
        assertTrue(legs[0].label.contains("Outbound"))
        assertTrue(legs[1].label.contains("Return home"))
        assertTrue(legs[0].holdTriggerMillis < legs[0].departMillis)
        assertTrue(legs[1].holdTriggerMillis < legs[1].departMillis)
    }

    @Test
    fun generatesCategorizedPrepChecklistAndExternalBookingDeepLink() {
        val checklist = TravelExtractor.generatePrepChecklist(
            itineraryId = 5L,
            destination = "Abuja",
            isFlight = true,
            isMultiDay = true,
        )
        val categories = checklist.map { it.category }.toSet()
        assertEquals(setOf("Documents", "Tickets", "Packing"), categories)
        assertTrue(checklist.size >= 7)

        val depart = ZonedDateTime.of(2026, 12, 3, 8, 30, 0, 0, utc).toInstant().toEpochMilli()
        val url = TravelExtractor.buildBookingUrl("Lagos", "Abuja", depart, isFlight = true, zoneId = utc)
        assertTrue(url.startsWith("https://www.google.com/travel/flights?q="))
        assertTrue(url.contains("Abuja"))
        assertTrue(url.contains("2026-12-03"))
    }

    @Test
    fun tagsTravelItinerariesAndReturnLegsInUnifiedTimeline() {
        val depart = ZonedDateTime.of(2026, 12, 3, 8, 30, 0, 0, utc).toInstant().toEpochMilli()
        val entry = ScheduledEntryEntity(
            id = 12L,
            title = "Flight to Abuja",
            person = "Ada",
            scheduledFor = depart,
            sourceSignalId = 99L,
            status = ScheduledEntryEntity.STATUS_CONFIRMED,
            createdAt = depart - 3_600_000L,
        )
        val itin = TravelItineraryEntity(
            id = 5L,
            linkedActivityId = 12L,
            tripTitle = "Lagos → Abuja",
            origin = "Lagos",
            destination = "Abuja",
            departureMillis = depart,
            returnMillis = depart + 24L * 3_600_000L,
            isFlight = true,
            createdAt = depart - 10_000L,
        )

        val merged = UnifiedActivityMerger.merge(
            scheduledEntries = listOf(entry),
            calendarEvents = emptyList(),
            zoneId = utc,
            travelItineraries = listOf(itin),
        )

        // 1 outbound merged with entry + 1 return-home leg
        assertEquals(2, merged.size)
        assertTrue(merged[0].isTravel)
        assertTrue("Travel" in merged[0].sourceTags)
        assertTrue(merged[1].isTravel)
        assertEquals(listOf("Travel"), merged[1].sourceTags)
        assertTrue(merged[1].title.startsWith("Return:"))
    }
}
