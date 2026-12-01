package com.macbernardsoft.handled.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Prompt G3: Metadata index for user-attached documents encrypted at rest in app-private storage.
 */
@Entity(
    tableName = "vault_files",
    indices = [
        Index(value = ["linked_activity_id"]),
        Index(value = ["created_at"]),
    ],
)
data class VaultFileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "display_name") val displayName: String,
    @ColumnInfo(name = "mime_type") val mimeType: String,
    @ColumnInfo(name = "encrypted_file_name") val encryptedFileName: String,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long,
    @ColumnInfo(name = "category") val category: String,
    @ColumnInfo(name = "linked_activity_id") val linkedActivityId: Long? = null,
    @ColumnInfo(name = "linked_activity_title") val linkedActivityTitle: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

@Dao
interface VaultFileDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(file: VaultFileEntity): Long

    @Query("SELECT * FROM vault_files ORDER BY created_at DESC, id DESC")
    fun observeAll(): Flow<List<VaultFileEntity>>

    @Query("SELECT * FROM vault_files WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): VaultFileEntity?

    @Query("UPDATE vault_files SET linked_activity_id = :activityId, linked_activity_title = :activityTitle WHERE id = :id")
    suspend fun updateLink(id: Long, activityId: Long?, activityTitle: String?)

    @Query("DELETE FROM vault_files WHERE id = :id")
    suspend fun deleteById(id: Long)
}
