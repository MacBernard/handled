package com.macbernardsoft.handled.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CapturedSignalDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(signal: CapturedSignalEntity): Long

    @Query("SELECT * FROM captured_signals ORDER BY posted_at DESC, id DESC LIMIT :limit")
    fun observeLatest(limit: Int = 50): Flow<List<CapturedSignalEntity>>

    @Query("SELECT * FROM captured_signals WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): CapturedSignalEntity?

    @Query("SELECT * FROM captured_signals WHERE processed = 0 ORDER BY posted_at ASC")
    suspend fun getUnprocessed(): List<CapturedSignalEntity>

    @Query("UPDATE captured_signals SET processed = 1 WHERE id = :id")
    suspend fun markProcessed(id: Long)

    @Query(
        """
        SELECT * FROM captured_signals
        WHERE `package` = :packageName
          AND sender = :sender
          AND text = :text
          AND posted_at >= :sinceMillis
        LIMIT 1
        """,
    )
    suspend fun findRecentDuplicate(
        packageName: String,
        sender: String,
        text: String,
        sinceMillis: Long,
    ): CapturedSignalEntity?

    @Query("SELECT * FROM captured_signals WHERE posted_at >= :sinceMillis ORDER BY posted_at DESC LIMIT :limit")
    suspend fun getRecentSince(sinceMillis: Long, limit: Int = 50): List<CapturedSignalEntity>

    @Query("SELECT COUNT(*) FROM captured_signals")
    fun observeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM captured_signals WHERE is_self = 1")
    fun observeSelfCount(): Flow<Int>

    @Query(
        """
        SELECT `package` AS packageName, COUNT(*) AS count
        FROM captured_signals
        WHERE is_self = 1
        GROUP BY `package`
        ORDER BY count DESC
        """,
    )
    fun observeSelfCountsByPackage(): Flow<List<SelfSignalCountRow>>
}

data class SelfSignalCountRow(
    val packageName: String,
    val count: Int,
)
