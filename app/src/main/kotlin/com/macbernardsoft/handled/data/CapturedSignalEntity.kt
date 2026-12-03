package com.macbernardsoft.handled.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "captured_signals",
    indices = [
        Index(value = ["posted_at"]),
        Index(value = ["processed"]),
    ],
)
data class CapturedSignalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "package") val packageName: String,
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "sender") val sender: String,
    @ColumnInfo(name = "text") val text: String,
    @ColumnInfo(name = "posted_at") val postedAt: Long,
    @ColumnInfo(name = "is_group") val isGroup: Boolean,
    @ColumnInfo(name = "processed") val processed: Boolean = false,
    @ColumnInfo(name = "is_self") val isSelf: Boolean = false,
    @ColumnInfo(name = "sender_key") val senderKey: String? = null,
)
