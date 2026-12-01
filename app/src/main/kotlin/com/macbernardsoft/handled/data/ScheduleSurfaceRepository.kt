package com.macbernardsoft.handled.data

import android.content.Context
import com.macbernardsoft.handled.schedule.UnifiedActivity
import com.macbernardsoft.handled.schedule.UnifiedActivityMerger
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Privacy-sanitized projection for home-screen widgets (F2) and lock-screen Today's plan (F3).
 * Merges caught commitments, manual quick-captures, and read-only user calendar events (F4).
 * Strictly contains activity title, time, optional location, and confidence tier —
 * NEVER raw message excerpts, signal content, or extra contact names.
 */
data class TodaySurfaceItem(
    val id: Long,
    val title: String,
    val scheduledFor: Long,
    val location: String?,
    val confidence: Float,
    val isHighConfidence: Boolean,
    val isFromCalendar: Boolean = false,
)

class ScheduleSurfaceRepository(
    private val database: HandledDatabase,
    private val settingsStore: HandledSettingsStore,
) {
    suspend fun getRemainingTodayItems(
        maxItems: Int,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<TodaySurfaceItem> {
        database.scheduledEntryDao().dropExpiredSnoozedIgnored(nowMillis)

        val today = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
        val endOfDay = today.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        val autoThreshold = settingsStore.current().autoConfirmThreshold

        val entries = database.scheduledEntryDao()
            .getTodayUpcomingForSurface(fromMillis = nowMillis, toMillis = endOfDay)
            .filter { it.reminderState != ScheduledEntryEntity.REMINDER_SNOOZED_IGNORED }

        val calEvents = database.calendarEventDao()
            .getInRange(fromMillis = nowMillis, toMillis = endOfDay)

        val travelItineraries = database.travelDao()
            .getAllItineraries()
            .filter { itin ->
                (itin.departureMillis in nowMillis until endOfDay) ||
                    (itin.returnMillis != null && itin.returnMillis in nowMillis until endOfDay)
            }

        val merged = UnifiedActivityMerger.merge(
            scheduledEntries = entries,
            calendarEvents = calEvents,
            autoThreshold = autoThreshold,
            zoneId = zoneId,
            travelItineraries = travelItineraries,
        ).filter { it.startMillis in nowMillis until endOfDay }

        return merged
            .take(maxItems)
            .map { toSurfaceItem(it) }
    }

    companion object {
        fun from(context: Context): ScheduleSurfaceRepository {
            val appCtx = context.applicationContext
            return ScheduleSurfaceRepository(
                database = HandledDatabase.getInstance(appCtx),
                settingsStore = HandledSettingsStore(appCtx),
            )
        }

        fun toSurfaceItem(
            entry: ScheduledEntryEntity,
            autoThreshold: Float,
        ): TodaySurfaceItem = TodaySurfaceItem(
            id = entry.id,
            title = entry.title.trim(),
            scheduledFor = entry.scheduledFor,
            location = entry.location?.trim()?.takeIf { it.isNotEmpty() },
            confidence = entry.confidence,
            isHighConfidence = entry.confidence >= autoThreshold,
            isFromCalendar = false,
        )

        fun toSurfaceItem(activity: UnifiedActivity): TodaySurfaceItem = TodaySurfaceItem(
            id = activity.scheduledEntry?.id ?: -1L,
            title = activity.title.trim(),
            scheduledFor = activity.startMillis,
            location = activity.location?.trim()?.takeIf { it.isNotEmpty() },
            confidence = activity.confidence,
            isHighConfidence = activity.isHighConfidence,
            isFromCalendar = activity.isFromCalendar,
        )

        fun formatLockScreenLine(
            item: TodaySurfaceItem,
            zoneId: ZoneId = ZoneId.systemDefault(),
        ): String {
            val time = DateTimeFormatter.ofPattern("h:mm a")
                .withZone(zoneId)
                .format(Instant.ofEpochMilli(item.scheduledFor))
            return if (!item.location.isNullOrBlank()) {
                "$time · ${item.title} (${item.location})"
            } else {
                "$time · ${item.title}"
            }
        }
    }
}
