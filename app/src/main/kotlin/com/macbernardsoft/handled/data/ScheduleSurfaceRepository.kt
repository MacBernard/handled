package com.macbernardsoft.handled.data

import android.content.Context
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Privacy-sanitized projection for home-screen widgets (F2) and lock-screen Today's plan (F3).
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
        // Silently drop any snoozed/ignored items whose start time has arrived.
        database.scheduledEntryDao().dropExpiredSnoozedIgnored(nowMillis)

        val today = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
        val endOfDay = today.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        val autoThreshold = settingsStore.current().autoConfirmThreshold

        val entries = database.scheduledEntryDao().getTodayUpcomingForSurface(
            fromMillis = nowMillis,
            toMillis = endOfDay,
        )

        return entries
            .filter { it.reminderState != ScheduledEntryEntity.REMINDER_SNOOZED_IGNORED }
            .take(maxItems)
            .map { toSurfaceItem(it, autoThreshold) }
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
