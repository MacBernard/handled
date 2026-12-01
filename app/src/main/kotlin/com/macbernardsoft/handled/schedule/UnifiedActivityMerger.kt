package com.macbernardsoft.handled.schedule

import com.macbernardsoft.handled.data.CalendarEventEntity
import com.macbernardsoft.handled.data.ScheduledEntryEntity
import com.macbernardsoft.handled.data.TravelItineraryEntity
import com.macbernardsoft.handled.travel.TravelExtractor
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs

/**
 * Prompt F4 + G2: Unified activity item combining caught commitments, manual quick-captures,
 * read-only user calendar events, and structured Travel itineraries into one deduplicated timeline.
 */
data class UnifiedActivity(
    val uniqueKey: String,
    val title: String,
    val person: String?,
    val startMillis: Long,
    val durationMinutes: Int,
    val location: String?,
    val confidence: Float,
    val isHighConfidence: Boolean,
    val sourceTags: List<String>,
    val isFromCalendar: Boolean,
    val isManual: Boolean,
    val isTravel: Boolean = false,
    val scheduledEntry: ScheduledEntryEntity? = null,
    val calendarEvent: CalendarEventEntity? = null,
    val travelItinerary: TravelItineraryEntity? = null,
) {
    val sourceBadgeText: String
        get() = sourceTags.joinToString(" · ")
}

data class UnifiedScheduleSection(
    val title: String,
    val items: List<UnifiedActivity>,
)

object UnifiedActivityMerger {
    const val FUZZY_MATCH_WINDOW_MS = 15L * 60L * 1000L // within 15 minutes
    private val STOP_WORDS = setOf(
        "the", "and", "for", "with", "at", "by", "on", "to", "in", "of", "a", "an",
        "will", "i", "ll", "we", "me", "my", "tomorrow", "today", "tonight", "pm", "am",
    )

    fun merge(
        scheduledEntries: List<ScheduledEntryEntity>,
        calendarEvents: List<CalendarEventEntity>,
        autoThreshold: Float = 0.80f,
        packageLabelResolver: (ScheduledEntryEntity) -> String = { entry ->
            if (entry.isManualCapture) "Manual" else entry.person.ifBlank { "Caught" }
        },
        zoneId: ZoneId = ZoneId.systemDefault(),
        travelItineraries: List<TravelItineraryEntity> = emptyList(),
    ): List<UnifiedActivity> {
        val activeScheduled = scheduledEntries.filter {
            it.status == ScheduledEntryEntity.STATUS_CONFIRMED ||
                it.status == ScheduledEntryEntity.STATUS_PROVISIONAL
        }
        val matchedCalendarKeys = mutableSetOf<String>()
        val linkedItineraryIds = mutableSetOf<Long>()
        val itineraryByActivityId = travelItineraries
            .mapNotNull { it.linkedActivityId?.let { id -> id to it } }
            .toMap()
        val result = mutableListOf<UnifiedActivity>()

        // 1. Add all caught/manual entries, merging with any matching calendar event (same day, <=15m, fuzzy title)
        //    and tagging Travel commitments/itineraries cleanly.
        activeScheduled.forEach { entry ->
            val matchedCal = calendarEvents.firstOrNull { cal ->
                cal.eventKey !in matchedCalendarKeys &&
                    isSameDayAndWithin15Minutes(entry.scheduledFor, cal.startMillis, zoneId) &&
                    isFuzzyTitleMatch(entry.title, cal.title)
            }
            val matchedItinerary = itineraryByActivityId[entry.id]
            if (matchedItinerary != null) {
                linkedItineraryIds += matchedItinerary.id
            }
            val isTravel = matchedItinerary != null ||
                TravelExtractor.isTravelCommitment(
                    title = entry.title,
                    location = entry.location ?: matchedCal?.location,
                )

            val tags = mutableListOf<String>()
            if (isTravel) {
                tags += "Travel"
            }
            if (entry.isManualCapture) {
                tags += "Manual"
            } else {
                tags += packageLabelResolver(entry)
            }
            if (matchedCal != null) {
                matchedCalendarKeys += matchedCal.eventKey
                tags += "From your calendar"
            }

            result += UnifiedActivity(
                uniqueKey = "entry_${entry.id}",
                title = matchedCal?.title?.takeIf { it.isNotBlank() } ?: entry.title,
                person = entry.person.takeIf { it.isNotBlank() },
                startMillis = entry.scheduledFor,
                durationMinutes = entry.durationMinutes,
                location = entry.location ?: matchedCal?.location ?: matchedItinerary?.destination,
                confidence = if (matchedCal != null) maxOf(entry.confidence, 0.95f) else entry.confidence,
                isHighConfidence = matchedCal != null || entry.confidence >= autoThreshold,
                sourceTags = tags.distinct(),
                isFromCalendar = matchedCal != null,
                isManual = entry.isManualCapture,
                isTravel = isTravel,
                scheduledEntry = entry,
                calendarEvent = matchedCal,
                travelItinerary = matchedItinerary,
            )
        }

        // 2. Add remaining unmatched user calendar events tagged "From your calendar" (and "Travel" when applicable).
        calendarEvents
            .filter { it.eventKey !in matchedCalendarKeys }
            .forEach { cal ->
                val durMins = ((cal.endMillis - cal.startMillis) / 60_000L).toInt().coerceAtLeast(30)
                val isTravel = TravelExtractor.isTravelCommitment(cal.title, cal.location)
                val tags = buildList {
                    if (isTravel) add("Travel")
                    add("From your calendar")
                }
                result += UnifiedActivity(
                    uniqueKey = "cal_${cal.eventKey}",
                    title = cal.title,
                    person = null,
                    startMillis = cal.startMillis,
                    durationMinutes = durMins,
                    location = cal.location,
                    confidence = 1.0f,
                    isHighConfidence = true,
                    sourceTags = tags,
                    isFromCalendar = true,
                    isManual = false,
                    isTravel = isTravel,
                    scheduledEntry = null,
                    calendarEvent = cal,
                )
            }

        // 3. Add standalone travel itineraries & return-home legs tagged "Travel".
        travelItineraries.forEach { itin ->
            if (itin.id !in linkedItineraryIds) {
                result += UnifiedActivity(
                    uniqueKey = "travel_out_${itin.id}",
                    title = itin.tripTitle,
                    person = null,
                    startMillis = itin.departureMillis,
                    durationMinutes = 120,
                    location = itin.destination,
                    confidence = 1.0f,
                    isHighConfidence = true,
                    sourceTags = listOf("Travel"),
                    isFromCalendar = false,
                    isManual = false,
                    isTravel = true,
                    travelItinerary = itin,
                )
            }
            val retMillis = itin.returnMillis
            if (retMillis != null && retMillis > itin.departureMillis) {
                result += UnifiedActivity(
                    uniqueKey = "travel_ret_${itin.id}",
                    title = "Return: ${itin.destination} → ${itin.origin}",
                    person = null,
                    startMillis = retMillis,
                    durationMinutes = 120,
                    location = itin.origin,
                    confidence = 1.0f,
                    isHighConfidence = true,
                    sourceTags = listOf("Travel"),
                    isFromCalendar = false,
                    isManual = false,
                    isTravel = true,
                    travelItinerary = itin,
                )
            }
        }

        return result.sortedBy { it.startMillis }
    }

    fun groupUnifiedActivities(
        activities: List<UnifiedActivity>,
        nowMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<UnifiedScheduleSection> {
        val today = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
        val todayMorning = mutableListOf<UnifiedActivity>()
        val todayAfternoon = mutableListOf<UnifiedActivity>()
        val todayEvening = mutableListOf<UnifiedActivity>()
        val upcoming = mutableListOf<UnifiedActivity>()

        activities
            .filter { item ->
                // Only show confirmed/calendar/manual on Home (provisional stays in Review)
                val entryStatus = item.scheduledEntry?.status
                entryStatus == null || entryStatus == ScheduledEntryEntity.STATUS_CONFIRMED
            }
            .sortedBy { it.startMillis }
            .forEach { item ->
                val zdt = Instant.ofEpochMilli(item.startMillis).atZone(zoneId)
                val date = zdt.toLocalDate()
                when {
                    date == today -> {
                        when (zdt.hour) {
                            in 0..11 -> todayMorning += item
                            in 12..16 -> todayAfternoon += item
                            else -> todayEvening += item
                        }
                    }
                    date.isAfter(today) -> upcoming += item
                    else -> {
                        if (item.startMillis >= nowMillis - (24L * 60L * 60L * 1000L) && item.scheduledEntry != null) {
                            todayMorning += item
                        }
                    }
                }
            }

        return buildList {
            if (todayMorning.isNotEmpty()) add(UnifiedScheduleSection("Today · Morning", todayMorning))
            if (todayAfternoon.isNotEmpty()) add(UnifiedScheduleSection("Today · Afternoon", todayAfternoon))
            if (todayEvening.isNotEmpty()) add(UnifiedScheduleSection("Today · Evening", todayEvening))
            if (upcoming.isNotEmpty()) add(UnifiedScheduleSection("Upcoming", upcoming))
        }
    }

    internal fun isSameDayAndWithin15Minutes(
        millisA: Long,
        millisB: Long,
        zoneId: ZoneId,
    ): Boolean {
        val dateA = Instant.ofEpochMilli(millisA).atZone(zoneId).toLocalDate()
        val dateB = Instant.ofEpochMilli(millisB).atZone(zoneId).toLocalDate()
        return dateA == dateB && abs(millisA - millisB) <= FUZZY_MATCH_WINDOW_MS
    }

    internal fun isFuzzyTitleMatch(titleA: String, titleB: String): Boolean {
        val a = titleA.trim().lowercase(Locale.US)
        val b = titleB.trim().lowercase(Locale.US)
        if (a.isEmpty() || b.isEmpty()) return false
        if (a == b || a.contains(b) || b.contains(a)) return true

        val tokensA = tokenize(a)
        val tokensB = tokenize(b)
        if (tokensA.isEmpty() || tokensB.isEmpty()) return false

        val shared = tokensA.intersect(tokensB).size
        val minSize = minOf(tokensA.size, tokensB.size)
        return shared >= 1 && (shared.toFloat() / minSize.toFloat()) >= 0.50f
    }

    private fun tokenize(text: String): Set<String> =
        text.split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 3 && it !in STOP_WORDS }
            .toSet()
}
