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
import java.util.Locale

/**
 * Prompt G3: Contact directory auto-built from signal senders with manual notes.
 */
@Entity(
    tableName = "contacts",
    indices = [
        Index(value = ["last_interaction_at"]),
    ],
)
data class ContactEntity(
    @PrimaryKey @ColumnInfo(name = "contact_key") val contactKey: String,
    @ColumnInfo(name = "display_name") val displayName: String,
    @ColumnInfo(name = "package_name") val packageName: String,
    @ColumnInfo(name = "app_label") val appLabel: String,
    @ColumnInfo(name = "last_interaction_at") val lastInteractionAt: Long,
    @ColumnInfo(name = "interaction_count") val interactionCount: Int = 1,
    @ColumnInfo(name = "notes") val notes: String = "",
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
) {
    companion object {
        fun buildKey(sender: String, packageName: String): String =
            "${sender.trim().lowercase(Locale.US)}|${packageName.trim().lowercase(Locale.US)}"

        fun appLabelForPackage(packageName: String): String = when (packageName) {
            "com.whatsapp" -> "WhatsApp"
            "com.whatsapp.w4b" -> "WhatsApp Business"
            "com.google.android.apps.messaging", "sms.inbox.observer" -> "SMS"
            "org.telegram.messenger" -> "Telegram"
            "com.facebook.orca" -> "Messenger"
            "org.thoughtcrime.securesms" -> "Signal"
            else -> packageName.substringAfterLast('.').ifBlank { "Messaging" }
        }
    }
}

@Dao
interface ContactDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(contact: ContactEntity)

    @Query("SELECT * FROM contacts WHERE contact_key = :key LIMIT 1")
    suspend fun getByKey(key: String): ContactEntity?

    @Query("SELECT * FROM contacts ORDER BY last_interaction_at DESC")
    fun observeAll(): Flow<List<ContactEntity>>

    @Query("SELECT * FROM contacts ORDER BY last_interaction_at DESC")
    suspend fun getAll(): List<ContactEntity>

    @Query("UPDATE contacts SET notes = :notes, updated_at = :updatedAt WHERE contact_key = :key")
    suspend fun updateNotes(key: String, notes: String, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM contacts WHERE contact_key = :key")
    suspend fun deleteByKey(key: String)
}
