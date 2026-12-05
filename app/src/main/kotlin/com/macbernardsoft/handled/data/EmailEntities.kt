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
 * Prompt E1: Connected email account metadata stored in encrypted Room.
 * Secrets (OAuth tokens or IMAP app passwords) are NEVER stored here — they live exclusively
 * in Android Keystore-backed EncryptedSharedPreferences referenced by [credentialRefKey].
 */
@Entity(
    tableName = "email_accounts",
    indices = [
        Index(value = ["address"], unique = true),
    ],
)
data class EmailAccountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "address") val address: String,
    @ColumnInfo(name = "provider") val provider: String, // GMAIL, OUTLOOK, IMAP
    @ColumnInfo(name = "display_name") val displayName: String,
    @ColumnInfo(name = "credential_ref_key") val credentialRefKey: String,
    @ColumnInfo(name = "poll_interval_minutes") val pollIntervalMinutes: Int = 30,
    @ColumnInfo(name = "last_sync_at") val lastSyncAt: Long? = null,
    @ColumnInfo(name = "last_history_id") val lastHistoryId: String? = null,
    @ColumnInfo(name = "last_imap_uid") val lastImapUid: Long = 0L,
    @ColumnInfo(name = "enabled") val enabled: Boolean = true,
    @ColumnInfo(name = "deadline_alarms_enabled") val deadlineAlarmsEnabled: Boolean = true,
    @ColumnInfo(name = "digest_enabled") val digestEnabled: Boolean = true,
    @ColumnInfo(name = "last_sync_error") val lastSyncError: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long = System.currentTimeMillis(),
) {
    companion object {
        const val PROVIDER_GMAIL = "GMAIL"
        const val PROVIDER_OUTLOOK = "OUTLOOK"
        const val PROVIDER_IMAP = "IMAP"
        const val MAX_ACCOUNTS = 5

        fun packageTagForProvider(provider: String): String = when (provider.uppercase()) {
            PROVIDER_GMAIL -> "email.gmail"
            PROVIDER_OUTLOOK -> "email.outlook"
            else -> "email.imap"
        }

        fun providerLabel(provider: String): String = when (provider.uppercase()) {
            PROVIDER_GMAIL -> "Gmail"
            PROVIDER_OUTLOOK -> "Outlook"
            else -> "IMAP"
        }
    }
}

/**
 * Prompt E2: Classified on-device email message metadata + up to 2000-char snippet (never attachments).
 */
@Entity(
    tableName = "email_messages",
    indices = [
        Index(value = ["account_id"]),
        Index(value = ["account_id", "message_id"], unique = true),
        Index(value = ["thread_id"]),
        Index(value = ["received_at"]),
    ],
)
data class EmailMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "account_id") val accountId: Long,
    @ColumnInfo(name = "message_id") val messageId: String,
    @ColumnInfo(name = "thread_id") val threadId: String,
    @ColumnInfo(name = "from_address") val fromAddress: String,
    @ColumnInfo(name = "from_name") val fromName: String,
    @ColumnInfo(name = "to_address") val toAddress: String,
    @ColumnInfo(name = "subject") val subject: String,
    @ColumnInfo(name = "received_at") val receivedAt: Long,
    @ColumnInfo(name = "snippet") val snippet: String,
    @ColumnInfo(name = "has_list_unsubscribe") val hasListUnsubscribe: Boolean = false,
    @ColumnInfo(name = "is_unanswered") val isUnanswered: Boolean = false,
    @ColumnInfo(name = "is_action_needed") val isActionNeeded: Boolean = false,
    @ColumnInfo(name = "has_deadline") val hasDeadline: Boolean = false,
    @ColumnInfo(name = "deadline_millis") val deadlineMillis: Long? = null,
    @ColumnInfo(name = "deadline_only_date") val deadlineOnlyDate: Boolean = false,
    @ColumnInfo(name = "scheduled_entry_id") val scheduledEntryId: Long? = null,
    @ColumnInfo(name = "is_handled") val isHandled: Boolean = false,
    @ColumnInfo(name = "escalated_48h_notified") val escalated48hNotified: Boolean = false,
    @ColumnInfo(name = "provider_message_uri") val providerMessageUri: String? = null,
)

data class EmailAccountStatsRow(
    @ColumnInfo(name = "account_id") val accountId: Long,
    @ColumnInfo(name = "total_fetched") val totalFetched: Int,
    @ColumnInfo(name = "unanswered_count") val unansweredCount: Int,
    @ColumnInfo(name = "action_needed_count") val actionNeededCount: Int,
    @ColumnInfo(name = "deadline_count") val deadlineCount: Int,
)

@Dao
interface EmailDao {
    @Query("SELECT * FROM email_accounts ORDER BY created_at ASC")
    fun observeAccounts(): Flow<List<EmailAccountEntity>>

    @Query("SELECT * FROM email_accounts ORDER BY created_at ASC")
    suspend fun getAllAccounts(): List<EmailAccountEntity>

    @Query("SELECT * FROM email_accounts WHERE enabled = 1 ORDER BY created_at ASC")
    suspend fun getEnabledAccounts(): List<EmailAccountEntity>

    @Query("SELECT * FROM email_accounts WHERE id = :id LIMIT 1")
    suspend fun getAccountById(id: Long): EmailAccountEntity?

    @Query("SELECT * FROM email_accounts WHERE LOWER(address) = LOWER(:address) LIMIT 1")
    suspend fun getAccountByAddress(address: String): EmailAccountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAccount(account: EmailAccountEntity): Long

    @Query(
        """
        UPDATE email_accounts
        SET last_sync_at = :syncedAt,
            last_history_id = :historyId,
            last_imap_uid = :imapUid,
            last_sync_error = :errorMessage
        WHERE id = :accountId
        """,
    )
    suspend fun updateSyncState(
        accountId: Long,
        syncedAt: Long,
        historyId: String?,
        imapUid: Long,
        errorMessage: String?,
    )

    @Query(
        """
        UPDATE email_accounts
        SET deadline_alarms_enabled = :deadlineAlarmsEnabled,
            digest_enabled = :digestEnabled
        WHERE id = :accountId
        """,
    )
    suspend fun updateAccountNotificationToggles(
        accountId: Long,
        deadlineAlarmsEnabled: Boolean,
        digestEnabled: Boolean,
    )

    @Query("UPDATE email_accounts SET poll_interval_minutes = :minutes WHERE id = :accountId")
    suspend fun updatePollInterval(accountId: Long, minutes: Int)

    @Query("DELETE FROM email_messages WHERE account_id = :accountId")
    suspend fun deleteMessagesForAccount(accountId: Long)

    @Query("DELETE FROM email_accounts WHERE id = :accountId")
    suspend fun deleteAccountById(accountId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessage(message: EmailMessageEntity): Long

    @Query("SELECT * FROM email_messages WHERE account_id = :accountId AND message_id = :messageId LIMIT 1")
    suspend fun getByAccountAndMessageId(accountId: Long, messageId: String): EmailMessageEntity?

    @Query("SELECT * FROM email_messages WHERE account_id = :accountId AND thread_id = :threadId")
    suspend fun getByAccountAndThread(accountId: Long, threadId: String): List<EmailMessageEntity>

    @Query("SELECT * FROM email_messages WHERE scheduled_entry_id = :entryId LIMIT 1")
    suspend fun getByScheduledEntryId(entryId: Long): EmailMessageEntity?

    @Query(
        """
        SELECT * FROM email_messages
        WHERE is_handled = 0
          AND (is_unanswered = 1 OR is_action_needed = 1)
        ORDER BY
          CASE WHEN has_deadline = 1 THEN 0 ELSE 1 END ASC,
          COALESCE(deadline_millis, received_at) ASC
        """,
    )
    fun observeAwaitingReply(): Flow<List<EmailMessageEntity>>

    @Query(
        """
        SELECT * FROM email_messages
        WHERE account_id = :accountId
          AND is_handled = 0
          AND (is_unanswered = 1 OR is_action_needed = 1)
        ORDER BY received_at DESC
        """,
    )
    suspend fun getAwaitingReplyForAccount(accountId: Long): List<EmailMessageEntity>

    @Query(
        """
        SELECT * FROM email_messages
        WHERE is_handled = 0
          AND has_deadline = 1
          AND deadline_millis IS NOT NULL
          AND deadline_millis >= :fromMillis
          AND deadline_millis < :toMillis
        ORDER BY deadline_millis ASC
        """,
    )
    suspend fun getDeadlinesInRange(fromMillis: Long, toMillis: Long): List<EmailMessageEntity>

    @Query(
        """
        SELECT * FROM email_messages
        WHERE is_handled = 0
          AND is_unanswered = 1
          AND received_at <= :olderThanMillis
        ORDER BY received_at ASC
        """,
    )
    suspend fun getUnansweredOlderThan(olderThanMillis: Long): List<EmailMessageEntity>

    @Query(
        """
        SELECT * FROM email_messages
        WHERE account_id = :accountId
          AND is_handled = 0
          AND is_action_needed = 1
          AND escalated_48h_notified = 0
          AND received_at <= :cutoff48hMillis
        ORDER BY received_at ASC
        """,
    )
    suspend fun getPending48hActionEscalations(accountId: Long, cutoff48hMillis: Long): List<EmailMessageEntity>

    @Query("UPDATE email_messages SET escalated_48h_notified = 1 WHERE id = :id")
    suspend fun mark48hEscalated(id: Long)

    @Query("UPDATE email_messages SET is_handled = 1, is_unanswered = 0 WHERE account_id = :accountId AND thread_id = :threadId")
    suspend fun markThreadHandled(accountId: Long, threadId: String)

    @Query("UPDATE email_messages SET is_handled = 1, is_unanswered = 0 WHERE id = :id")
    suspend fun markMessageHandled(id: Long)

    @Query("UPDATE email_messages SET is_handled = 1, is_unanswered = 0 WHERE scheduled_entry_id = :entryId")
    suspend fun markHandledByScheduledEntryId(entryId: Long)

    @Query("UPDATE email_messages SET scheduled_entry_id = :entryId WHERE id = :id")
    suspend fun linkScheduledEntry(id: Long, entryId: Long)

    @Query(
        """
        SELECT
            account_id,
            COUNT(*) AS total_fetched,
            SUM(CASE WHEN is_unanswered = 1 AND is_handled = 0 THEN 1 ELSE 0 END) AS unanswered_count,
            SUM(CASE WHEN is_action_needed = 1 AND is_handled = 0 THEN 1 ELSE 0 END) AS action_needed_count,
            SUM(CASE WHEN has_deadline = 1 AND is_handled = 0 THEN 1 ELSE 0 END) AS deadline_count
        FROM email_messages
        GROUP BY account_id
        """,
    )
    fun observeAccountStats(): Flow<List<EmailAccountStatsRow>>
}
