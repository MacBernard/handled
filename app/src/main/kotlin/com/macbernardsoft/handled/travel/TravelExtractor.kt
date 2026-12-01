package com.macbernardsoft.handled.travel

import com.macbernardsoft.handled.data.TravelChecklistItemEntity
import com.macbernardsoft.handled.data.TravelItineraryEntity
import com.macbernardsoft.handled.data.TravelLegEntity
import java.net.URLEncoder
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class TravelHoldEstimate(
    val driveMinutes: Int,
    val arrivalBufferMinutes: Int,
    val totalLeadMinutes: Int,
    val holdTriggerMillis: Long,
    val trafficNote: String,
)

data class TravelItineraryDraft(
    val tripTitle: String,
    val origin: String,
    val destination: String,
    val departureMillis: Long,
    val returnMillis: Long,
    val isFlight: Boolean,
)

/**
 * Prompt G2: Pure on-device Travel & Logistics analyzer.
 * Detects travel commitments, extracts origin/destination/legs, computes traffic-aware
 * drive-time travel holds per leg (including return home), builds prep checklists,
 * and constructs external booking deep links (Handled never transacts).
 */
object TravelExtractor {
    private val FLIGHT_KEYWORDS = listOf(
        "flight", "fly ", "flying", "airport", "boarding", "airline", "terminal",
        "air peace", "arik", "ibom air", "british airways", "lufthansa", "delta", "emirates", "qatar",
    )

    private val GENERAL_TRAVEL_KEYWORDS = listOf(
        "trip to", "travel to", "travelling to", "traveling to", "heading to",
        "out of town", "out-of-town", "train to", "bus to", "hotel", "check-in",
        "conference in", "summit in", "retreat in", "itinerary", "departure",
        "abuja", "lagos", "port harcourt", "kano", "enugu", "ibadan", "calabar",
        "london", "dubai", "accra", "nairobi", "johannesburg", "new york", "paris",
    )

    private val FROM_TO_REGEX = Regex(
        """(?i)\bfrom\s+([A-Za-z][A-Za-z\s]{1,28}?)\s+to\s+([A-Za-z][A-Za-z\s]{1,28}?)(?=\s+(?:departs|departing|leaves|leaving|arrives|arriving|starts|starting|is|will|via|with|on|at|by|tomorrow|today|next|this|for|\d)|[.,!?]|$)""",
    )
    private val TO_DEST_REGEX = Regex(
        """(?i)\b(?:flight|fly|flying|trip|travel|travelling|traveling|train|heading|meeting|conference)\s+(?:to|in)\s+([A-Za-z][A-Za-z\s]{1,28}?)(?=\s+(?:departs|departing|leaves|leaving|arrives|arriving|starts|starting|is|will|via|with|on|at|by|tomorrow|today|next|this|for|from|\d)|[.,!?]|$)""",
    )

    fun isTravelCommitment(
        title: String,
        location: String? = null,
        rawSignalText: String? = null,
    ): Boolean {
        val corpus = listOfNotNull(title, location, rawSignalText)
            .joinToString(" ")
            .lowercase(Locale.US)
        return FLIGHT_KEYWORDS.any { it in corpus } || GENERAL_TRAVEL_KEYWORDS.any { it in corpus }
    }

    fun extractItineraryDraft(
        title: String,
        location: String?,
        rawSignalText: String?,
        startMillis: Long,
    ): TravelItineraryDraft {
        val combined = listOfNotNull(rawSignalText, title, location).joinToString(". ")
        val lower = combined.lowercase(Locale.US)
        val isFlight = FLIGHT_KEYWORDS.any { it in lower } ||
            listOf("abuja", "london", "dubai", "accra", "nairobi", "new york", "port harcourt", "kano").any { it in lower }

        var origin = "Home"
        var destination = location?.trim()?.takeIf { it.isNotEmpty() } ?: ""

        val fromTo = FROM_TO_REGEX.find(combined)
        if (fromTo != null) {
            origin = cleanPlace(fromTo.groupValues[1]).ifEmpty { "Home" }
            destination = cleanPlace(fromTo.groupValues[2])
        } else {
            val toMatch = TO_DEST_REGEX.find(combined)
            if (toMatch != null) {
                destination = cleanPlace(toMatch.groupValues[1])
            }
        }

        if (destination.isBlank()) {
            destination = title.trim().take(36)
        }

        // Default return home leg: next day +24h for flights/out-of-town, +4h for local venue trips
        val returnOffsetMs = if (isFlight) 24L * 60L * 60L * 1000L else 4L * 60L * 60L * 1000L
        val returnMillis = startMillis + returnOffsetMs

        val tripTitle = if (destination.equals(title.trim(), ignoreCase = true)) {
            "Trip: $destination"
        } else {
            "$origin → $destination"
        }

        return TravelItineraryDraft(
            tripTitle = tripTitle,
            origin = origin,
            destination = destination,
            departureMillis = startMillis,
            returnMillis = returnMillis,
            isFlight = isFlight,
        )
    }

    /**
     * Computes traffic-aware drive time to the airport or venue at that hour of the day,
     * plus realistic check-in/arrival buffer — 100% offline.
     */
    fun estimateDriveAndHold(
        destination: String,
        departMillis: Long,
        isFlight: Boolean,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): TravelHoldEstimate {
        val zdt = Instant.ofEpochMilli(departMillis).atZone(zoneId)
        val hour = zdt.hour
        val isPeakTraffic = hour in 7..10 || hour in 16..19
        val isEarlyMorningOrLate = hour < 6 || hour >= 22

        val baseDriveMinutes = if (isFlight) 45 else 25
        val driveMinutes = when {
            isPeakTraffic -> (baseDriveMinutes * 1.55).toInt() // Heavy rush-hour traffic
            isEarlyMorningOrLate -> (baseDriveMinutes * 0.75).toInt().coerceAtLeast(15)
            else -> baseDriveMinutes
        }
        val bufferMinutes = if (isFlight) 90 else 15 // Airport check-in/security vs venue arrival
        val totalLeadMinutes = driveMinutes + bufferMinutes
        val triggerMillis = departMillis - (totalLeadMinutes.toLong() * 60_000L)

        val trafficNote = when {
            isPeakTraffic -> "Peak-hour traffic expected (${driveMinutes}m drive + ${bufferMinutes}m buffer)"
            isEarlyMorningOrLate -> "Light traffic window (${driveMinutes}m drive + ${bufferMinutes}m buffer)"
            else -> "Standard traffic (${driveMinutes}m drive + ${bufferMinutes}m buffer)"
        }

        return TravelHoldEstimate(
            driveMinutes = driveMinutes,
            arrivalBufferMinutes = bufferMinutes,
            totalLeadMinutes = totalLeadMinutes,
            holdTriggerMillis = triggerMillis,
            trafficNote = trafficNote,
        )
    }

    fun buildStructuredLegs(
        itinerary: TravelItineraryEntity,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<TravelLegEntity> {
        val outboundEstimate = estimateDriveAndHold(
            destination = itinerary.destination,
            departMillis = itinerary.departureMillis,
            isFlight = itinerary.isFlight,
            zoneId = zoneId,
        )
        val legs = mutableListOf(
            TravelLegEntity(
                itineraryId = itinerary.id,
                legIndex = 0,
                label = "Outbound · ${itinerary.origin} → ${itinerary.destination}",
                origin = itinerary.origin,
                destination = itinerary.destination,
                departMillis = itinerary.departureMillis,
                estimatedDriveMinutes = outboundEstimate.driveMinutes,
                arrivalBufferMinutes = outboundEstimate.arrivalBufferMinutes,
                holdTriggerMillis = outboundEstimate.holdTriggerMillis,
                holdScheduled = itinerary.holdsScheduled,
            ),
        )

        val returnMillis = itinerary.returnMillis
        if (returnMillis != null && returnMillis > itinerary.departureMillis) {
            val returnEstimate = estimateDriveAndHold(
                destination = itinerary.origin,
                departMillis = returnMillis,
                isFlight = itinerary.isFlight,
                zoneId = zoneId,
            )
            legs += TravelLegEntity(
                itineraryId = itinerary.id,
                legIndex = 1,
                label = "Return home · ${itinerary.destination} → ${itinerary.origin}",
                origin = itinerary.destination,
                destination = itinerary.origin,
                departMillis = returnMillis,
                estimatedDriveMinutes = returnEstimate.driveMinutes,
                arrivalBufferMinutes = returnEstimate.arrivalBufferMinutes,
                holdTriggerMillis = returnEstimate.holdTriggerMillis,
                holdScheduled = itinerary.holdsScheduled,
            )
        }
        return legs
    }

    fun generatePrepChecklist(
        itineraryId: Long,
        destination: String,
        isFlight: Boolean,
        isMultiDay: Boolean,
    ): List<TravelChecklistItemEntity> {
        val items = mutableListOf<Pair<String, String>>()
        // Documents
        items += "Documents" to if (isFlight) "Government ID / International passport" else "Government ID / Access badge"
        items += "Documents" to "Offline copy of $destination itinerary & venue address"
        if (isFlight) {
            items += "Documents" to "Travel insurance / corporate travel letter (if required)"
        }
        // Tickets
        items += "Tickets" to if (isFlight) "Flight booking confirmation & boarding pass" else "Transit / venue confirmation"
        items += "Tickets" to "Airport or venue ride plan for departure & return"
        if (isMultiDay) {
            items += "Tickets" to "Hotel reservation confirmation in $destination"
        }
        // Packing
        items += "Packing" to "Phone charger, cable & power bank"
        items += "Packing" to "Meeting notes, laptop & adapters"
        if (isMultiDay) {
            items += "Packing" to "Overnight clothes, toiletries & essential medications"
        }

        return items.map { (cat, label) ->
            TravelChecklistItemEntity(
                itineraryId = itineraryId,
                category = cat,
                label = label,
                checked = false,
            )
        }
    }

    /**
     * Deep link to external booking site (Google Flights or Google Travel Hotels).
     * Booking and payment happen strictly on that site; Handled never transacts.
     */
    fun buildBookingUrl(
        origin: String,
        destination: String,
        departMillis: Long,
        isFlight: Boolean,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        val dateStr = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)
            .withZone(zoneId)
            .format(Instant.ofEpochMilli(departMillis))
        return if (isFlight) {
            val fromPart = if (origin.isNotBlank() && !origin.equals("Home", ignoreCase = true)) {
                "from $origin "
            } else {
                ""
            }
            val query = URLEncoder.encode("Flights ${fromPart}to $destination on $dateStr", "UTF-8")
            "https://www.google.com/travel/flights?q=$query"
        } else {
            val query = URLEncoder.encode("$destination hotels $dateStr", "UTF-8")
            "https://www.google.com/travel/search?q=$query"
        }
    }

    private fun cleanPlace(raw: String): String =
        raw.trim()
            .trimEnd('.', ',', ';', '!', '?')
            .split(Regex("\\s+"))
            .joinToString(" ") { word ->
                word.replaceFirstChar { ch -> if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString() }
            }
}
