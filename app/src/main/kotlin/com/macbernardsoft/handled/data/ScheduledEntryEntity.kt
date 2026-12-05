package com.macbernardsoft.handled.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "scheduled_entries",
    indices = [
        Index(value = ["scheduled_for"]),
        Index(value = ["status"]),
    ],
)
data class ScheduledEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "person") val person: String,
    @ColumnInfo(name = "scheduled_for") val scheduledFor: Long,
    @ColumnInfo(name = "duration_minutes") val durationMinutes: Int = 60,
    @ColumnInfo(name = "location") val location: String? = null,
    @ColumnInfo(name = "source_signal_id") val sourceSignalId: Long?,
    @ColumnInfo(name = "status") val status: String,
    @ColumnInfo(name = "reminder_state") val reminderState: String = REMINDER_PENDING,
    @ColumnInfo(name = "confidence") val confidence: Float = 1.0f,
    @ColumnInfo(name = "has_conflict") val hasConflict: Boolean = false,
    @ColumnInfo(name = "conflict_summary") val conflictSummary: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long = createdAt,
    @ColumnInfo(name = "is_manual_capture") val isManualCapture: Boolean = false,
    @ColumnInfo(name = "heads_up_posted") val headsUpPosted: Boolean = false,
    @ColumnInfo(name = "source_package") val sourcePackage: String? = null,
    @ColumnInfo(name = "sender_identifier") val senderIdentifier: String? = null,
    @ColumnInfo(name = "source_uri") val sourceUri: String? = null,
    @ColumnInfo(name = "sender_key") val senderKey: String? = null,
    @ColumnInfo(name = "email_account_id") val emailAccountId: Long? = null,
    @ColumnInfo(name = "email_thread_id") val emailThreadId: String? = null,
    @ColumnInfo(name = "triage_priority") val triagePriority: String = "TODAY",
    @ColumnInfo(name = "is_owed_to_you") val isOwedToYou: Boolean = false,
    @ColumnInfo(name = "owed_nudge_draft") val owedNudgeDraft: String? = null,
) {
    companion object {
        const val STATUS_CONFIRMED = "CONFIRMED"
        const val STATUS_PROVISIONAL = "PROVISIONAL"
        const val STATUS_DISMISSED = "DISMISSED"
        const val STATUS_DONE = "DONE"

        const val REMINDER_PENDING = "PENDING"
        const val REMINDER_HEADS_UP_SENT = "HEADS_UP_SENT"
        const val REMINDER_ALARM_ACTIVE = "ALARM_ACTIVE"
        const val REMINDER_SNOOZED = "SNOOZED"
        const val REMINDER_SNOOZED_IGNORED = "SNOOZED_IGNORED"
        const val REMINDER_ACKNOWLEDGED = "ACKNOWLEDGED"
        const val REMINDER_CANCELLED = "CANCELLED"
    }
}
