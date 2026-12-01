package com.macbernardsoft.handled.travel

import android.content.Context
import com.macbernardsoft.handled.data.HandledDatabase
import com.macbernardsoft.handled.data.TravelItineraryEntity
import com.macbernardsoft.handled.schedule.LockScreenTodayNotifier
import com.macbernardsoft.handled.schedule.SurfaceRefreshReceiver

/**
 * Prompt G2: Persists structured itineraries, legs, checklists, and AlarmManager holds
 * inside SQLCipher and keeps F2 widget / F3 lock-screen surfaces synchronized.
 */
class TravelCoordinator(
    private val context: Context,
    private val database: HandledDatabase = HandledDatabase.getInstance(context),
) {
    private val appContext = context.applicationContext
    private val holdScheduler = TravelHoldScheduler(appContext)

    suspend fun getOrBuildItinerary(
        linkedActivityId: Long?,
        title: String,
        location: String?,
        rawSignalText: String?,
        startMillis: Long,
    ): TravelItineraryEntity {
        val dao = database.travelDao()
        if (linkedActivityId != null) {
            dao.getByLinkedActivityId(linkedActivityId)?.let { return it }
        }
        val draft = TravelExtractor.extractItineraryDraft(
            title = title,
            location = location,
            rawSignalText = rawSignalText,
            startMillis = startMillis,
        )
        val now = System.currentTimeMillis()
        val entity = TravelItineraryEntity(
            linkedActivityId = linkedActivityId,
            tripTitle = draft.tripTitle,
            origin = draft.origin,
            destination = draft.destination,
            departureMillis = draft.departureMillis,
            returnMillis = draft.returnMillis,
            isFlight = draft.isFlight,
            holdsScheduled = false,
            createdAt = now,
            updatedAt = now,
        )
        val id = dao.insertItinerary(entity)
        val saved = entity.copy(id = id)

        val legs = TravelExtractor.buildStructuredLegs(saved)
        dao.insertLegs(legs)

        val isMultiDay = (saved.returnMillis ?: saved.departureMillis) - saved.departureMillis >= 12L * 3_600_000L
        val checklist = TravelExtractor.generatePrepChecklist(
            itineraryId = id,
            destination = saved.destination,
            isFlight = saved.isFlight,
            isMultiDay = isMultiDay,
        )
        dao.insertChecklistItems(checklist)
        refreshSurfaces()
        return saved
    }

    suspend fun updateItineraryDetails(
        itineraryId: Long,
        origin: String,
        destination: String,
        departureMillis: Long,
        returnMillis: Long?,
        isFlight: Boolean,
    ): TravelItineraryEntity? {
        val dao = database.travelDao()
        val existing = dao.getItineraryById(itineraryId) ?: return null
        val oldLegs = dao.getLegsForItinerary(itineraryId)
        holdScheduler.cancelHoldsForLegs(oldLegs)

        val updated = existing.copy(
            tripTitle = "${origin.trim().ifEmpty { "Home" }} → ${destination.trim()}",
            origin = origin.trim().ifEmpty { "Home" },
            destination = destination.trim().ifEmpty { existing.destination },
            departureMillis = departureMillis,
            returnMillis = returnMillis,
            isFlight = isFlight,
            updatedAt = System.currentTimeMillis(),
        )
        dao.insertItinerary(updated)
        dao.deleteLegsForItinerary(itineraryId)
        val rebuiltLegs = TravelExtractor.buildStructuredLegs(updated)
        dao.insertLegs(rebuiltLegs)

        if (updated.holdsScheduled) {
            val savedLegs = dao.getLegsForItinerary(itineraryId)
            holdScheduler.scheduleHoldsForLegs(savedLegs)
        }
        refreshSurfaces()
        return updated
    }

    suspend fun toggleTravelHolds(itineraryId: Long, enable: Boolean) {
        val dao = database.travelDao()
        val legs = dao.getLegsForItinerary(itineraryId)
        if (enable) {
            dao.setHoldsScheduled(itineraryId, true)
            dao.setLegsHoldScheduled(itineraryId, true)
            holdScheduler.scheduleHoldsForLegs(legs.map { it.copy(holdScheduled = true) })
        } else {
            holdScheduler.cancelHoldsForLegs(legs)
            dao.setHoldsScheduled(itineraryId, false)
            dao.setLegsHoldScheduled(itineraryId, false)
        }
        refreshSurfaces()
    }

    suspend fun syncRescheduledActivity(activityId: Long, newDepartureMillis: Long) {
        val dao = database.travelDao()
        val itinerary = dao.getByLinkedActivityId(activityId) ?: return
        val delta = newDepartureMillis - itinerary.departureMillis
        val newReturn = itinerary.returnMillis?.let { it + delta }
        updateItineraryDetails(
            itineraryId = itinerary.id,
            origin = itinerary.origin,
            destination = itinerary.destination,
            departureMillis = newDepartureMillis,
            returnMillis = newReturn,
            isFlight = itinerary.isFlight,
        )
    }

    suspend fun rescheduleAllFutureHolds(nowMillis: Long = System.currentTimeMillis()) {
        val legs = database.travelDao().getFutureScheduledHoldLegs(nowMillis)
        holdScheduler.scheduleHoldsForLegs(legs, nowMillis)
    }

    private suspend fun refreshSurfaces() {
        LockScreenTodayNotifier.refresh(appContext)
        SurfaceRefreshReceiver.sendBroadcast(appContext)
    }
}
