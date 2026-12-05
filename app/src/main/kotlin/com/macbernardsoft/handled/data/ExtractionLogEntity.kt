package com.macbernardsoft.handled.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "extraction_log",
    indices = [
        Index(value = ["signal_id"]),
        Index(value = ["created_at"]),
    ],
)
data class ExtractionLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "signal_id") val signalId: Long?,
    @ColumnInfo(name = "package_name") val packageName: String,
    @ColumnInfo(name = "sender") val sender: String,
    @ColumnInfo(name = "input_text") val inputText: String,
    @ColumnInfo(name = "engine_name") val engineName: String,
    @ColumnInfo(name = "candidate_person") val candidatePerson: String,
    @ColumnInfo(name = "candidate_action") val candidateAction: String,
    @ColumnInfo(name = "candidate_date_time") val candidateDateTime: Long?,
    @ColumnInfo(name = "confidence") val confidence: Float,
    @ColumnInfo(name = "tier") val tier: String,
    @ColumnInfo(name = "outcome") val outcome: String,
    @ColumnInfo(name = "reasoning") val reasoning: String,
    @ColumnInfo(name = "scheduled_entry_id") val scheduledEntryId: Long? = null,
    @ColumnInfo(name = "chosen_option") val chosenOption: String? = null,
    @ColumnInfo(name = "ai_recommendation") val aiRecommendation: String? = null,
    @ColumnInfo(name = "draft_channel") val draftChannel: String? = null,
    @ColumnInfo(name = "recipient_hash") val recipientHash: String? = null,
    @ColumnInfo(name = "drafted_at") val draftedAt: Long? = null,
    @ColumnInfo(name = "draft_outcome") val draftOutcome: String? = null,
    @ColumnInfo(name = "alert_type") val alertType: String? = null,
    @ColumnInfo(name = "alert_offset_minutes") val alertOffsetMinutes: Int? = null,
    @ColumnInfo(name = "alert_fired_at") val alertFiredAt: Long? = null,
    @ColumnInfo(name = "alert_user_action") val alertUserAction: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
) {
    companion object {
        const val OUTCOME_CONFIRMED = "CONFIRMED"
        const val OUTCOME_PROVISIONAL = "PROVISIONAL"
        const val OUTCOME_IGNORED = "IGNORED"
        const val OUTCOME_VETOED = "VETOED"
        const val OUTCOME_COMPLETED = "COMPLETED"
        const val OUTCOME_MANUAL_CAPTURE = "MANUAL_CAPTURE"
        const val OUTCOME_CONFLICT_CHOICE = "CONFLICT_CHOICE"
        const val OUTCOME_DRAFT_SENT = "DRAFT_SENT"
        const val OUTCOME_DRAFT_HANDED_OFF = "DRAFT_HANDED_OFF"
        const val OUTCOME_DRAFT_EDITED = "DRAFT_EDITED"
        const val OUTCOME_DRAFT_DISCARDED = "DRAFT_DISCARDED"
        const val OUTCOME_DRAFT_ABANDONED = "DRAFT_ABANDONED"
        const val OUTCOME_PRE_ALARM = "PRE_ALARM"
        const val OUTCOME_TEACH_ALWAYS = "TEACH_ALWAYS"
        const val OUTCOME_TEACH_NEVER = "TEACH_NEVER"
        const val OUTCOME_SUPPRESSED = "SUPPRESSED"
    }
}
