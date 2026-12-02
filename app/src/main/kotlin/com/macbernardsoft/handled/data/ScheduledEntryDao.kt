package com.macbernardsoft.handled.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ScheduledEntryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: ScheduledEntryEntity): Long

    @Query("SELECT * FROM scheduled_entries WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ScheduledEntryEntity?

    @Query("SELECT * FROM scheduled_entries ORDER BY scheduled_for DESC")
    suspend fun getAll(): List<ScheduledEntryEntity>

    @Query(
        """
        SELECT * FROM scheduled_entries
        WHERE status IN ('CONFIRMED', 'PROVISIONAL')
          AND person = :person
          AND title = :title
          AND scheduled_for = :scheduledFor
        LIMIT 1
        """,
    )
    suspend fun findActiveDuplicate(
        person: String,
        title: String,
        scheduledFor: Long,
    ): ScheduledEntryEntity?

    @Query(
        """
        SELECT * FROM scheduled_entries
        WHERE status IN ('CONFIRMED', 'PROVISIONAL')
        ORDER BY scheduled_for ASC
        """,
    )
    fun observeActive(): Flow<List<ScheduledEntryEntity>>

    @Query(
        """
        SELECT * FROM scheduled_entries
        WHERE status = 'CONFIRMED'
        ORDER BY scheduled_for ASC
        """,
    )
    fun observeConfirmed(): Flow<List<ScheduledEntryEntity>>

    @Query(
        """
        SELECT * FROM scheduled_entries
        WHERE status = 'PROVISIONAL'
        ORDER BY created_at DESC
        """,
    )
    fun observeProvisional(): Flow<List<ScheduledEntryEntity>>

    @Query(
        """
        SELECT * FROM scheduled_entries
        WHERE status = 'CONFIRMED' AND scheduled_for >= :fromMillis AND scheduled_for < :toMillis
        ORDER BY scheduled_for ASC
        """,
    )
    suspend fun getConfirmedInRange(fromMillis: Long, toMillis: Long): List<ScheduledEntryEntity>

    @Query(
        """
        SELECT * FROM scheduled_entries
        WHERE status = 'CONFIRMED' AND scheduled_for >= :nowMillis
        ORDER BY scheduled_for ASC
        LIMIT 1
        """,
    )
    suspend fun getNextUpcomingConfirmed(nowMillis: Long): ScheduledEntryEntity?

    @Query("SELECT * FROM scheduled_entries WHERE status = 'CONFIRMED' AND scheduled_for >= :nowMillis ORDER BY scheduled_for ASC")
    suspend fun getFutureConfirmed(nowMillis: Long): List<ScheduledEntryEntity>

    @Query(
        """
        SELECT * FROM scheduled_entries
        WHERE status IN ('CONFIRMED', 'PROVISIONAL')
          AND scheduled_for >= :fromMillis
          AND scheduled_for < :toMillis
        ORDER BY scheduled_for ASC
        """,
    )
    suspend fun getTodayUpcomingForSurface(fromMillis: Long, toMillis: Long): List<ScheduledEntryEntity>

    @Query(
        """
        DELETE FROM scheduled_entries
        WHERE reminder_state = 'SNOOZED_IGNORED' AND scheduled_for <= :nowMillis
        """,
    )
    suspend fun dropExpiredSnoozedIgnored(nowMillis: Long)

    @Query("UPDATE scheduled_entries SET status = :status, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateStatus(id: Long, status: String, updatedAt: Long)

    @Query("UPDATE scheduled_entries SET reminder_state = :reminderState, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateReminderState(id: Long, reminderState: String, updatedAt: Long)

    @Query("UPDATE scheduled_entries SET heads_up_posted = 1 WHERE id = :id")
    suspend fun markHeadsUpPosted(id: Long)

    @Query(
        """
        UPDATE scheduled_entries
        SET scheduled_for = :scheduledFor,
            status = :status,
            reminder_state = :reminderState,
            updated_at = :updatedAt
        WHERE id = :id
        """,
    )
    suspend fun reschedule(
        id: Long,
        scheduledFor: Long,
        status: String,
        reminderState: String,
        updatedAt: Long,
    )

    @Query("DELETE FROM scheduled_entries WHERE id = :id")
    suspend fun deleteById(id: Long)
}
