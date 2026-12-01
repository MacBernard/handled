package com.macbernardsoft.handled.schedule

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.macbernardsoft.handled.data.CalendarEventEntity
import com.macbernardsoft.handled.data.HandledDatabase
import com.macbernardsoft.handled.signals.SignalSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/**
 * Prompt F4: strictly read-only sync from Android CalendarContract.Instances into
 * SQLCipher `user_calendar_events`, triggered on boot, content-observer change, and every 30m.
 */
object CalendarSyncRepository {
    private const val HORIZON_DAYS = 14L

    suspend fun syncReadOnly(context: Context): Int {
        val appContext = context.applicationContext
        val hasPerm = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.READ_CALENDAR,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPerm) return 0

        val zone = ZoneId.systemDefault()
        val fromMillis = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
        val toMillis = LocalDate.now(zone).plusDays(HORIZON_DAYS).atStartOfDay(zone).toInstant().toEpochMilli()
        val now = System.currentTimeMillis()

        val events = mutableListOf<CalendarEventEntity>()
        runCatching {
            val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
            ContentUris.appendId(builder, fromMillis)
            ContentUris.appendId(builder, toMillis)

            val projection = arrayOf(
                CalendarContract.Instances.EVENT_ID,
                CalendarContract.Instances.TITLE,
                CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END,
                CalendarContract.Instances.EVENT_LOCATION,
                CalendarContract.Instances.ALL_DAY,
            )

            appContext.contentResolver.query(
                builder.build(),
                projection,
                null,
                null,
                "${CalendarContract.Instances.BEGIN} ASC",
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(CalendarContract.Instances.EVENT_ID)
                val titleIdx = cursor.getColumnIndex(CalendarContract.Instances.TITLE)
                val beginIdx = cursor.getColumnIndex(CalendarContract.Instances.BEGIN)
                val endIdx = cursor.getColumnIndex(CalendarContract.Instances.END)
                val locIdx = cursor.getColumnIndex(CalendarContract.Instances.EVENT_LOCATION)
                val allDayIdx = cursor.getColumnIndex(CalendarContract.Instances.ALL_DAY)

                while (cursor.moveToNext()) {
                    val isAllDay = allDayIdx >= 0 && cursor.getInt(allDayIdx) == 1
                    if (isAllDay) continue
                    val eventId = if (idIdx >= 0) cursor.getLong(idIdx) else continue
                    val start = if (beginIdx >= 0) cursor.getLong(beginIdx) else continue
                    val end = if (endIdx >= 0) cursor.getLong(endIdx) else continue
                    if (end <= start) continue
                    val title = if (titleIdx >= 0) {
                        cursor.getString(titleIdx).orEmpty().trim().ifEmpty { "Calendar event" }
                    } else {
                        "Calendar event"
                    }
                    val location = if (locIdx >= 0) cursor.getString(locIdx)?.trim()?.takeIf { it.isNotEmpty() } else null
                    events += CalendarEventEntity(
                        eventKey = "${eventId}_$start",
                        calendarEventId = eventId,
                        title = title,
                        startMillis = start,
                        endMillis = end,
                        location = location,
                        source = SignalSource.SOURCE_USER_CALENDAR.name,
                        syncedAt = now,
                    )
                }
            }
        }

        val db = HandledDatabase.getInstance(appContext)
        db.calendarEventDao().replaceWindow(fromMillis, toMillis, events)
        return events.size
    }
}

/**
 * Watches CalendarProvider changes and triggers an immediate read-only re-sync + widget/lock refresh.
 */
class CalendarChangeObserver(
    private val context: Context,
) : ContentObserver(Handler(Looper.getMainLooper())) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var registered = false

    fun registerIfPermitted() {
        if (registered) return
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CALENDAR,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return

        runCatching {
            context.contentResolver.registerContentObserver(
                CalendarContract.Events.CONTENT_URI,
                true,
                this,
            )
            registered = true
        }
    }

    override fun onChange(selfChange: Boolean) {
        super.onChange(selfChange)
        scope.launch {
            CalendarSyncRepository.syncReadOnly(context)
            SurfaceRefreshReceiver.sendBroadcast(context)
        }
    }
}
