package com.macbernardsoft.handled.schedule

import android.content.Context
import com.macbernardsoft.handled.data.CapturedSignalEntity
import com.macbernardsoft.handled.data.ExtractionLogEntity
import com.macbernardsoft.handled.data.HandledDatabase
import com.macbernardsoft.handled.data.ScheduledEntryEntity

/**
 * Coordinates persistence, veto logging, notifications, and AlarmManager exact alarms
 * for all scheduled entry lifecycle transitions.
 */
class ScheduleCoordinator(
    context: Context,
    private val database: HandledDatabase = HandledDatabase.getInstance(context),
    private val scheduler: ReminderScheduler = ReminderScheduler(context),
    private val notifier: HandledNotifier = HandledNotifier(context),
) {
    private val appContext = context.applicationContext

    fun onEntryCreated(entry: ScheduledEntryEntity) {
        when (entry.status) {
            ScheduledEntryEntity.STATUS_CONFIRMED -> {
                scheduler.scheduleForConfirmedEntry(entry)
            }
            ScheduledEntryEntity.STATUS_PROVISIONAL -> {
                notifier.showProvisionalQuestion(entry)
            }
        }
        NextEntryWidgetProvider.requestRefresh(appContext)
    }

    suspend fun confirmEntry(entryId: Long) {
        val now = System.currentTimeMillis()
        val dao = database.scheduledEntryDao()
        val entry = dao.getById(entryId) ?: return
        dao.updateStatus(entryId, ScheduledEntryEntity.STATUS_CONFIRMED, now)
        database.extractionLogDao().updateOutcomeForEntry(entryId, ExtractionLogEntity.OUTCOME_CONFIRMED)
        notifier.cancelProvisionalNotification(entryId)
        scheduler.scheduleForConfirmedEntry(entry.copy(status = ScheduledEntryEntity.STATUS_CONFIRMED))
        NextEntryWidgetProvider.requestRefresh(appContext)
    }

    suspend fun rescheduleAndConfirm(entryId: Long, newScheduledForMillis: Long) {
        val now = System.currentTimeMillis()
        val dao = database.scheduledEntryDao()
        val entry = dao.getById(entryId) ?: return
        dao.reschedule(
            id = entryId,
            scheduledFor = newScheduledForMillis,
            status = ScheduledEntryEntity.STATUS_CONFIRMED,
            reminderState = ScheduledEntryEntity.REMINDER_PENDING,
            updatedAt = now,
        )
        database.extractionLogDao().updateOutcomeForEntry(entryId, ExtractionLogEntity.OUTCOME_CONFIRMED)
        notifier.cancelProvisionalNotification(entryId)
        notifier.cancelReminderNotification(entryId)
        scheduler.scheduleForConfirmedEntry(
            entry.copy(
                scheduledFor = newScheduledForMillis,
                status = ScheduledEntryEntity.STATUS_CONFIRMED,
                reminderState = ScheduledEntryEntity.REMINDER_PENDING,
            ),
        )
        NextEntryWidgetProvider.requestRefresh(appContext)
    }

    suspend fun dismissAndVeto(entryId: Long) {
        scheduler.cancelAllForEntry(entryId)
        notifier.cancelProvisionalNotification(entryId)
        notifier.cancelReminderNotification(entryId)
        database.extractionLogDao().updateOutcomeForEntry(entryId, ExtractionLogEntity.OUTCOME_VETOED)
        database.scheduledEntryDao().deleteById(entryId)
        NextEntryWidgetProvider.requestRefresh(appContext)
    }

    suspend fun acknowledgeReminder(entryId: Long) {
        val now = System.currentTimeMillis()
        scheduler.cancelAllForEntry(entryId)
        notifier.cancelReminderNotification(entryId)
        database.scheduledEntryDao().updateReminderState(
            id = entryId,
            reminderState = ScheduledEntryEntity.REMINDER_ACKNOWLEDGED,
            updatedAt = now,
        )
    }

    suspend fun markDone(entryId: Long) {
        val now = System.currentTimeMillis()
        scheduler.cancelAllForEntry(entryId)
        notifier.cancelProvisionalNotification(entryId)
        notifier.cancelReminderNotification(entryId)
        database.scheduledEntryDao().updateStatus(entryId, ScheduledEntryEntity.STATUS_DONE, now)
        database.scheduledEntryDao().updateReminderState(
            id = entryId,
            reminderState = ScheduledEntryEntity.REMINDER_ACKNOWLEDGED,
            updatedAt = now,
        )
        database.extractionLogDao().updateOutcomeForEntry(entryId, ExtractionLogEntity.OUTCOME_COMPLETED)
        NextEntryWidgetProvider.requestRefresh(appContext)
    }

    suspend fun snoozeReminder(entryId: Long) {
        val now = System.currentTimeMillis()
        notifier.cancelReminderNotification(entryId)
        database.scheduledEntryDao().updateReminderState(
            id = entryId,
            reminderState = ScheduledEntryEntity.REMINDER_SNOOZED,
            updatedAt = now,
        )
        scheduler.scheduleSnooze(entryId, fromMillis = now)
    }

    suspend fun handleAlarmTrigger(
        entryId: Long,
        stage: ReminderStage,
        escalationCount: Int,
    ) {
        val entry = database.scheduledEntryDao().getById(entryId) ?: return
        if (entry.status != ScheduledEntryEntity.STATUS_CONFIRMED) return
        if (entry.reminderState == ScheduledEntryEntity.REMINDER_ACKNOWLEDGED ||
            entry.reminderState == ScheduledEntryEntity.REMINDER_CANCELLED
        ) {
            return
        }

        val now = System.currentTimeMillis()
        when (stage) {
            ReminderStage.HEADS_UP -> {
                database.scheduledEntryDao().updateReminderState(
                    entryId,
                    ScheduledEntryEntity.REMINDER_HEADS_UP_SENT,
                    now,
                )
                notifier.showHeadsUpNotification(entry)
            }
            ReminderStage.FULL_ALARM,
            ReminderStage.REESCALATE,
            ReminderStage.SNOOZE,
            -> {
                database.scheduledEntryDao().updateReminderState(
                    entryId,
                    ScheduledEntryEntity.REMINDER_ALARM_ACTIVE,
                    now,
                )
                notifier.showFullAlarmNotification(entry, escalationCount = escalationCount)
                scheduler.scheduleReescalation(
                    entryId = entryId,
                    nextEscalationCount = escalationCount + 1,
                    fromMillis = now,
                )
            }
        }
    }

    suspend fun addManualQuickCapture(
        title: String,
        person: String,
        scheduledForMillis: Long,
        linkedSignal: CapturedSignalEntity?,
    ): ScheduledEntryEntity {
        val now = System.currentTimeMillis()
        val entry = ScheduledEntryEntity(
            title = title,
            person = person,
            scheduledFor = scheduledForMillis,
            sourceSignalId = linkedSignal?.id,
            status = ScheduledEntryEntity.STATUS_CONFIRMED,
            reminderState = ScheduledEntryEntity.REMINDER_PENDING,
            confidence = 1.0f,
            createdAt = now,
            updatedAt = now,
            isManualCapture = true,
        )
        val entryId = database.scheduledEntryDao().insert(entry)
        val saved = entry.copy(id = entryId)

        database.extractionLogDao().insert(
            ExtractionLogEntity(
                signalId = linkedSignal?.id,
                packageName = linkedSignal?.packageName ?: "manual.quick_capture",
                sender = linkedSignal?.sender ?: person,
                inputText = linkedSignal?.text ?: title,
                engineName = "manual_quick_capture",
                candidatePerson = person,
                candidateAction = title,
                candidateDateTime = scheduledForMillis,
                confidence = 1.0f,
                tier = "MANUAL",
                outcome = ExtractionLogEntity.OUTCOME_MANUAL_CAPTURE,
                reasoning = if (linkedSignal != null) {
                    "Manually added via Quick Capture; linked to missed signal #${linkedSignal.id}."
                } else {
                    "Manually added via Quick Capture (no matching captured signal)."
                },
                scheduledEntryId = entryId,
                createdAt = now,
            ),
        )

        scheduler.scheduleForConfirmedEntry(saved)
        NextEntryWidgetProvider.requestRefresh(appContext)
        return saved
    }

    suspend fun rescheduleAllFutureConfirmed() {
        val now = System.currentTimeMillis()
        val futureEntries = database.scheduledEntryDao().getFutureConfirmed(now)
        futureEntries.forEach { entry ->
            if (entry.reminderState != ScheduledEntryEntity.REMINDER_ACKNOWLEDGED) {
                scheduler.scheduleForConfirmedEntry(entry, nowMillis = now)
            }
        }
    }
}
