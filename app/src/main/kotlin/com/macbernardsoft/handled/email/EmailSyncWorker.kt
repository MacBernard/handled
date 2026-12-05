package com.macbernardsoft.handled.email

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.macbernardsoft.handled.data.EmailAccountEntity
import com.macbernardsoft.handled.data.EmailMessageEntity
import com.macbernardsoft.handled.data.ExtractionLogEntity
import com.macbernardsoft.handled.data.HandledDatabase
import com.macbernardsoft.handled.data.HandledSettingsStore
import com.macbernardsoft.handled.data.ScheduledEntryEntity
import com.macbernardsoft.handled.extract.AutonomyTier
import com.macbernardsoft.handled.extract.ExtractionEngineRouter
import com.macbernardsoft.handled.extract.OnDeviceModelExtractor
import com.macbernardsoft.handled.extract.RuleBasedExtractor
import com.macbernardsoft.handled.extract.SignalInput
import com.macbernardsoft.handled.schedule.ScheduleCoordinator
import com.macbernardsoft.handled.schedule.SurfaceRefreshReceiver
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * Prompt E2 + E3: Per-account on-device email sync & classification worker.
 * - Runs every 30 minutes (configurable per account) with a NetworkType.CONNECTED constraint,
 *   plus immediately on account connect.
 * - Classifies messages on-device into UNANSWERED, ACTION_NEEDED, and DEADLINE.
 * - Feeds classified mail into ExtractionEngineRouter (RuleBasedExtractor + OnDeviceModelExtractor).
 * - Creates Deadline scheduled entries & alarms via ScheduleCoordinator + EmailDeadlineAlarmScheduler.
 * - Clears alarms automatically when re-sync detects a user reply in the thread.
 * - Posts ONE alarm-grade 48h nudge for aged unhandled ACTION_NEEDED threads.
 * - Never writes email content to Android logs.
 */
class EmailSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val accountId = inputData.getLong(KEY_ACCOUNT_ID, -1L)
        val db = HandledDatabase.tryGetInstance(applicationContext) ?: return Result.success()
        val accounts = if (accountId > 0L) {
            listOfNotNull(db.emailDao().getAccountById(accountId))
        } else {
            db.emailDao().getEnabledAccounts()
        }
        if (accounts.isEmpty()) return Result.success()

        val credentialStore = EmailCredentialStore(applicationContext)
        val settingsStore = HandledSettingsStore(applicationContext)
        val settings = settingsStore.current()
        val coordinator = ScheduleCoordinator(applicationContext, database = db)
        val deadlineScheduler = EmailDeadlineAlarmScheduler(applicationContext)
        val rules = RuleBasedExtractor()
        val engine = ExtractionEngineRouter(
            ruleBasedExtractor = rules,
            onDeviceModelExtractor = OnDeviceModelExtractor.createDefault(
                context = applicationContext,
                isFeatureEnabled = { settingsStore.current().useOnDeviceModel },
                fallback = rules,
            ),
            configProvider = { settingsStore.current().toExtractionConfig() },
        )

        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()

        accounts.forEach { account ->
            if (!account.enabled) return@forEach
            val batch = EmailFetchClient.fetchForAccount(applicationContext, account, credentialStore)
            db.emailDao().updateSyncState(
                accountId = account.id,
                syncedAt = now,
                historyId = batch.newHistoryId,
                imapUid = batch.newLastImapUid,
                errorMessage = batch.errorMessage,
            )
            if (batch.errorMessage != null && batch.messages.isEmpty()) return@forEach

            // 1. Auto-clear any existing awaiting threads where Sent folder now shows a user reply
            val existingAwaiting = db.emailDao().getAwaitingReplyForAccount(account.id)
            existingAwaiting.forEach { existing ->
                val userRepliedAt = batch.sentThreadLatestReplyMillis[existing.threadId] ?: 0L
                if (userRepliedAt > existing.receivedAt) {
                    EmailReminderCoordinator.markMessageOrThreadHandled(applicationContext, db, existing)
                }
            }

            // 2. Classify & ingest newly fetched messages on-device
            val providerPkg = EmailAccountEntity.packageTagForProvider(account.provider)
            batch.messages.forEach { raw ->
                val existing = db.emailDao().getByAccountAndMessageId(account.id, raw.messageId)
                val classification = EmailClassifier.classify(
                    message = raw,
                    userAddress = account.address,
                    sentThreadLatestReplyMillis = batch.sentThreadLatestReplyMillis,
                    nowMillis = now,
                    zoneId = zone,
                )

                val alreadyHandled = existing?.isHandled == true ||
                    ((batch.sentThreadLatestReplyMillis[raw.threadId] ?: 0L) > raw.receivedAtMillis)

                var linkedEntryId = existing?.scheduledEntryId

                // Route actionable / deadline mail through ExtractionEngineRouter
                if (!alreadyHandled &&
                    !classification.isNewsletterOrNoReply &&
                    (classification.hasDeadline || classification.isActionNeeded) &&
                    linkedEntryId == null
                ) {
                    val extraction = engine.extract(
                        SignalInput(
                            id = 0L,
                            packageName = providerPkg,
                            title = raw.subject,
                            sender = raw.fromName.ifBlank { raw.fromAddress },
                            text = "${raw.subject}\n${raw.snippet.take(600)}",
                            postedAt = raw.receivedAtMillis,
                            isGroup = false,
                            isSelf = false,
                        ),
                        nowMillis = raw.receivedAtMillis,
                    )
                    val combinedConfidence = maxOf(extraction.clampedConfidence, classification.suggestedConfidence)
                    val tier = settings.toExtractionConfig().classify(combinedConfidence)
                    val dueMillis = classification.deadlineMillis ?: extraction.dateTime

                    if (classification.hasDeadline && dueMillis != null) {
                        val resolvedStatus = when (tier) {
                            AutonomyTier.AUTO_CONFIRM -> ScheduledEntryEntity.STATUS_CONFIRMED
                            AutonomyTier.PROVISIONAL_ASK ->
                                if (settings.askBeforeScheduling) {
                                    ScheduledEntryEntity.STATUS_PROVISIONAL
                                } else {
                                    ScheduledEntryEntity.STATUS_CONFIRMED
                                }
                            AutonomyTier.IGNORE -> ScheduledEntryEntity.STATUS_PROVISIONAL
                        }
                        val deadlineTitle = "Deadline: ${raw.subject.trim()}"
                        val duplicate = db.scheduledEntryDao().findActiveDuplicate(
                            person = raw.fromName.ifBlank { raw.fromAddress },
                            title = deadlineTitle,
                            scheduledFor = dueMillis,
                        )
                        val savedEntry = if (duplicate != null) {
                            duplicate
                        } else {
                            val newEntry = ScheduledEntryEntity(
                                title = deadlineTitle,
                                person = raw.fromName.ifBlank { raw.fromAddress },
                                scheduledFor = dueMillis,
                                sourceSignalId = null,
                                status = resolvedStatus,
                                reminderState = ScheduledEntryEntity.REMINDER_PENDING,
                                confidence = combinedConfidence,
                                createdAt = now,
                                updatedAt = now,
                                sourcePackage = providerPkg,
                                senderIdentifier = raw.fromAddress,
                                sourceUri = raw.providerMessageUri,
                                emailAccountId = account.id,
                                emailThreadId = raw.threadId,
                            )
                            val insertedId = db.scheduledEntryDao().insert(newEntry)
                            newEntry.copy(id = insertedId)
                        }
                        linkedEntryId = savedEntry.id

                        // Log privacy-safe metadata (no raw email body stored in logs)
                        db.extractionLogDao().insert(
                            ExtractionLogEntity(
                                signalId = null,
                                packageName = providerPkg,
                                sender = raw.fromName.ifBlank { raw.fromAddress },
                                inputText = raw.subject.take(180),
                                engineName = "${extraction.engineName}+email",
                                candidatePerson = raw.fromName.ifBlank { raw.fromAddress },
                                candidateAction = deadlineTitle,
                                candidateDateTime = dueMillis,
                                confidence = combinedConfidence,
                                tier = tier.name,
                                outcome = if (resolvedStatus == ScheduledEntryEntity.STATUS_CONFIRMED) {
                                    ExtractionLogEntity.OUTCOME_CONFIRMED
                                } else {
                                    ExtractionLogEntity.OUTCOME_PROVISIONAL
                                },
                                reasoning = "Email deadline (${classification.actionTriggerPhrase ?: "date"}) via ${account.provider}.",
                                scheduledEntryId = savedEntry.id,
                                createdAt = now,
                            ),
                        )

                        coordinator.onEntryCreated(savedEntry)
                        if (account.deadlineAlarmsEnabled && savedEntry.status == ScheduledEntryEntity.STATUS_CONFIRMED) {
                            deadlineScheduler.scheduleForDeadlineEntry(savedEntry, nowMillis = now)
                        }
                    }
                }

                db.emailDao().upsertMessage(
                    EmailMessageEntity(
                        id = existing?.id ?: 0L,
                        accountId = account.id,
                        messageId = raw.messageId,
                        threadId = raw.threadId,
                        fromAddress = raw.fromAddress,
                        fromName = raw.fromName,
                        toAddress = raw.toAddress,
                        subject = raw.subject,
                        receivedAt = raw.receivedAtMillis,
                        snippet = raw.snippet.take(EmailFetchClient.MAX_SNIPPET_CHARS),
                        hasListUnsubscribe = raw.hasListUnsubscribe,
                        isUnanswered = if (alreadyHandled) false else classification.isUnanswered,
                        isActionNeeded = classification.isActionNeeded,
                        hasDeadline = classification.hasDeadline,
                        deadlineMillis = classification.deadlineMillis,
                        deadlineOnlyDate = classification.deadlineOnlyDate,
                        scheduledEntryId = linkedEntryId,
                        isHandled = alreadyHandled,
                        escalated48hNotified = existing?.escalated48hNotified ?: false,
                        providerMessageUri = raw.providerMessageUri,
                    ),
                )
            }

            // 3. Prompt E3: ONE extra alarm-grade nudge for ACTION_NEEDED threads older than 48h
            val cutoff48h = now - (48L * 60L * 60L * 1000L)
            val agedActionThreads = db.emailDao().getPending48hActionEscalations(account.id, cutoff48h)
            agedActionThreads.forEach { aged ->
                EmailReminderCoordinator.postOneTime48hActionNudge(applicationContext, account, aged)
                db.emailDao().mark48hEscalated(aged.id)
            }
        }

        SurfaceRefreshReceiver.sendBroadcast(applicationContext)
        return Result.success()
    }

    companion object {
        const val KEY_ACCOUNT_ID = "email_account_id"
    }
}

object EmailSyncScheduler {
    fun uniqueWorkName(accountId: Long): String = "handled_email_sync_account_$accountId"

    fun scheduleAccount(context: Context, account: EmailAccountEntity) {
        if (!account.enabled) {
            cancelAccount(context, account.id)
            return
        }
        val intervalMinutes = account.pollIntervalMinutes.coerceAtLeast(15).toLong()
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val data = Data.Builder()
            .putLong(EmailSyncWorker.KEY_ACCOUNT_ID, account.id)
            .build()
        val periodic = PeriodicWorkRequestBuilder<EmailSyncWorker>(intervalMinutes, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .setInputData(data)
            .build()

        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            uniqueWorkName(account.id),
            ExistingPeriodicWorkPolicy.UPDATE,
            periodic,
        )
    }

    fun triggerImmediateSync(context: Context, accountId: Long) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val data = Data.Builder()
            .putLong(EmailSyncWorker.KEY_ACCOUNT_ID, accountId)
            .build()
        val oneTime = OneTimeWorkRequestBuilder<EmailSyncWorker>()
            .setConstraints(constraints)
            .setInputData(data)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueue(oneTime)
    }

    fun cancelAccount(context: Context, accountId: Long) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(uniqueWorkName(accountId))
    }

    suspend fun scheduleAllEnabled(context: Context) {
        val db = HandledDatabase.tryGetInstance(context) ?: return
        db.emailDao().getEnabledAccounts().forEach { account ->
            scheduleAccount(context, account)
        }
        EmailDigestScheduler.scheduleDailyDigest(context)
    }
}
