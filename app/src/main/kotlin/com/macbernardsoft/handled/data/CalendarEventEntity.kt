package com.macbernardsoft.handled.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.macbernardsoft.handled.signals.SignalSource

/**
 * Prompt F4: read-only local cache of the user's CalendarContract instances stored
 * inside Handled's SQLCipher database. Handled never writes back to the system calendar.
 */
@Entity(
    tableName = "user_calendar_events",
    indices = [
        Index(value = ["start_millis"]),
    ],
)
data class CalendarEventEntity(
    @PrimaryKey @ColumnInfo(name = "event_key") val eventKey: String,
    @ColumnInfo(name = "calendar_event_id") val calendarEventId: Long,
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "start_millis") val startMillis: Long,
    @ColumnInfo(name = "end_millis") val endMillis: Long,
    @ColumnInfo(name = "location") val location: String? = null,
    @ColumnInfo(name = "source") val source: String = SignalSource.SOURCE_USER_CALENDAR.name,
    @ColumnInfo(name = "synced_at") val syncedAt: Long,
)
