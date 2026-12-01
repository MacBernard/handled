package com.macbernardsoft.handled.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface CalendarEventDao {
    @Query("SELECT * FROM user_calendar_events WHERE start_millis >= :fromMillis ORDER BY start_millis ASC")
    fun observeFrom(fromMillis: Long): Flow<List<CalendarEventEntity>>

    @Query(
        """
        SELECT * FROM user_calendar_events
        WHERE start_millis >= :fromMillis AND start_millis < :toMillis
        ORDER BY start_millis ASC
        """,
    )
    suspend fun getInRange(fromMillis: Long, toMillis: Long): List<CalendarEventEntity>

    @Query("DELETE FROM user_calendar_events WHERE start_millis >= :fromMillis AND start_millis < :toMillis")
    suspend fun deleteInRange(fromMillis: Long, toMillis: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(events: List<CalendarEventEntity>)

    @Transaction
    suspend fun replaceWindow(
        fromMillis: Long,
        toMillis: Long,
        events: List<CalendarEventEntity>,
    ) {
        deleteInRange(fromMillis, toMillis)
        if (events.isNotEmpty()) {
            insertAll(events)
        }
    }
}
