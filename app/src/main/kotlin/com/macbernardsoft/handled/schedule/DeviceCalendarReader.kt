package com.macbernardsoft.handled.schedule

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.macbernardsoft.handled.data.HandledDatabase

/**
 * Reads busy intervals from the user's device calendar (when READ_CALENDAR is granted)
 * merged with Handled's own confirmed entries. Fully offline.
 */
object DeviceCalendarReader {
    suspend fun readBusyIntervals(
        context: Context,
        database: HandledDatabase,
        fromMillis: Long,
        toMillis: Long,
    ): List<BusyInterval> {
        val intervals = mutableListOf<BusyInterval>()

        // 1. Handled's own confirmed entries
        val handledEntries = database.scheduledEntryDao().getConfirmedInRange(fromMillis, toMillis)
        handledEntries.forEach { entry ->
            val durMs = entry.durationMinutes.coerceAtLeast(30) * 60_000L
            intervals += BusyInterval(
                startMillis = entry.scheduledFor,
                endMillis = entry.scheduledFor + durMs,
                title = entry.title,
                sourceEntryId = entry.id,
            )
        }

        // 2. Cached SQLCipher user calendar events (Prompt F4)
        val cachedCal = database.calendarEventDao().getInRange(fromMillis, toMillis)
        if (cachedCal.isNotEmpty()) {
            cachedCal.forEach { cal ->
                intervals += BusyInterval(
                    startMillis = cal.startMillis,
                    endMillis = cal.endMillis,
                    title = cal.title,
                )
            }
            return intervals.sortedBy { it.startMillis }
        }

        // 2. System calendar instances (only when READ_CALENDAR permission is granted)
        val hasCalendarPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CALENDAR,
        ) == PackageManager.PERMISSION_GRANTED

        if (hasCalendarPermission) {
            runCatching {
                val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
                ContentUris.appendId(builder, fromMillis)
                ContentUris.appendId(builder, toMillis)

                val projection = arrayOf(
                    CalendarContract.Instances.TITLE,
                    CalendarContract.Instances.BEGIN,
                    CalendarContract.Instances.END,
                    CalendarContract.Instances.ALL_DAY,
                )

                context.contentResolver.query(
                    builder.build(),
                    projection,
                    null,
                    null,
                    "${CalendarContract.Instances.BEGIN} ASC",
                )?.use { cursor ->
                    val titleIdx = cursor.getColumnIndex(CalendarContract.Instances.TITLE)
                    val beginIdx = cursor.getColumnIndex(CalendarContract.Instances.BEGIN)
                    val endIdx = cursor.getColumnIndex(CalendarContract.Instances.END)
                    val allDayIdx = cursor.getColumnIndex(CalendarContract.Instances.ALL_DAY)

                    while (cursor.moveToNext()) {
                        val isAllDay = allDayIdx >= 0 && cursor.getInt(allDayIdx) == 1
                        if (isAllDay) continue
                        val start = if (beginIdx >= 0) cursor.getLong(beginIdx) else continue
                        val end = if (endIdx >= 0) cursor.getLong(endIdx) else continue
                        if (end <= start) continue
                        val title = if (titleIdx >= 0) cursor.getString(titleIdx).orEmpty().ifBlank { "Calendar event" } else "Calendar event"
                        intervals += BusyInterval(
                            startMillis = start,
                            endMillis = end,
                            title = title,
                        )
                    }
                }
            }
        }

        return intervals.sortedBy { it.startMillis }
    }
}
