package com.macbernardsoft.handled.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ExtractionLogDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: ExtractionLogEntity): Long

    @Query("SELECT * FROM extraction_log ORDER BY created_at DESC, id DESC LIMIT :limit")
    fun observeLatest(limit: Int = 200): Flow<List<ExtractionLogEntity>>

    @Query("SELECT * FROM extraction_log ORDER BY created_at DESC, id DESC")
    suspend fun getAll(): List<ExtractionLogEntity>

    @Query("SELECT * FROM extraction_log WHERE created_at >= :sinceMillis ORDER BY created_at DESC")
    suspend fun getSince(sinceMillis: Long): List<ExtractionLogEntity>

    @Query("SELECT * FROM extraction_log WHERE created_at >= :sinceMillis ORDER BY created_at DESC")
    fun observeSince(sinceMillis: Long): Flow<List<ExtractionLogEntity>>

    @Query(
        """
        UPDATE extraction_log
        SET outcome = :outcome
        WHERE scheduled_entry_id = :entryId
        """,
    )
    suspend fun updateOutcomeForEntry(entryId: Long, outcome: String)

    @Query("SELECT * FROM extraction_log WHERE outcome = 'VETOED' ORDER BY created_at DESC")
    suspend fun getVetoes(): List<ExtractionLogEntity>

    @Query(
        """
        SELECT engine_name AS engineName, COUNT(*) AS count
        FROM extraction_log
        GROUP BY engine_name
        ORDER BY count DESC
        """,
    )
    fun observeCountsByEngine(): Flow<List<EngineCountRow>>
}

data class EngineCountRow(
    val engineName: String,
    val count: Int,
)
