package com.macbernardsoft.handled.schedule

import android.content.Context
import com.macbernardsoft.handled.data.CapturedSignalEntity
import com.macbernardsoft.handled.data.ExtractionLogEntity
import com.macbernardsoft.handled.data.HandledDatabase
import com.macbernardsoft.handled.data.ScheduledEntryEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Coordinates persistence, conflict detection & logging (F1), Glance widget & lock-screen
 * surface broadcasts (F2 & F3), and AlarmManager exact alarms.
 */
class ScheduleCoordinator(
    context: Context,
    private val database: HandledDatabase = HandledDatabase.getInstance(context),
    private val scheduler: ReminderScheduler = ReminderScheduler(context),
    private val preAlarmScheduler: PreActivityAlarmScheduler = PreActivityAlarmScheduler(context),
    private val notifier: HandledNotifier = HandledNotifier(context),
) {
    private val appContext = context.applicationContext

    fun onEntryCreated(entry: ScheduledEntryEntity) {
        // Prompt P2 #2: BACKGROUND items never ring or post notifications.
        val priority = TriagePriority.fromKey(entry.triagePriority)
        if (priority == TriagePriority.BACKGROUND) {
            refreshAllSurfaces()
            return
        }

        when (entry.status) {
            ScheduledEntryEntity.STATUS_CONFIRMED -> {
                if (!entry.isOwedToYou) {
                    scheduler.scheduleForConfirmedEntry(entry)
                    preAlarmScheduler.scheduleForEntry(entry)
                }
                // Prompt F1: high-confidence commitments (0.80+) automatically check for >=30m overlap.
                if (!entry.isOwedToYou && entry.confidence >= ConflictCounselor.AUTO_SHEET_CONFIDENCE_THRESHOLD) {
                    CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                        checkAndNotifyConflictIfNeeded(entry)
                    }
                }
            }
            ScheduledEntryEntity.STATUS_PROVISIONAL -> {
                // Prompt P2 #2 & #4: Only NOW priority posts instant heads-up; mute non-alarms during calendar meetings.
                if (!entry.headsUpPosted && priority == TriagePriority.NOW) {
                    CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                        val now = System.currentTimeMillis()
                        val calEvents = database.calendarEventDao().getInRange(
                            now - (12L * 60L * 60L * 1000L),
                            now + (12L * 60L * 60L * 1000L),
                        )
                        if (AttentionGatekeeper.isUserInActiveCalendarEvent(calEvents, now)) {
                            database.extractionLogDao().insert(
                                ExtractionLogEntity(
                                    signalId = entry.sourceSignalId,
                                    packageName = entry.sourcePackage ?: "handled.gatekeeper",
                                    sender = entry.person,
                                    inputText = entry.title,
                                    engineName = "attention_gatekeeper_v1",
                                    candidatePerson = entry.person,
                                    candidateAction = entry.title,
                                    candidateDateTime = entry.scheduledFor,
                                    confidence = entry.confidence,
                                    tier = "MUTED_IN_MEETING",
                                    outcome = ExtractionLogEntity.OUTCOME_SUPPRESSED,
                                    reasoning = "Non-alarm confirmation batched silently while calendar shows active meeting.",
                                    scheduledEntryId = entry.id,
                                    createdAt = now,
                                ),
                            )
                            return@launch
                        }
                        val fresh = database.scheduledEntryDao().getById(entry.id) ?: entry
                        if (!fresh.headsUpPosted && fresh.status == ScheduledEntryEntity.STATUS_PROVISIONAL) {
                            database.scheduledEntryDao().markHeadsUpPosted(fresh.id)
                            val signalText = fresh.sourceSignalId?.let { sid ->
                                database.capturedSignalDao().getById(sid)?.text
                            }
                            notifier.showProvisionalQuestion(fresh, signalSummary = signalText)
                        }
                    }
                }
            }
        }
        refreshAllSurfaces()
    }

    private suspend fun checkAndNotifyConflictIfNeeded(entry: ScheduledEntryEntity) {
        val windowStart = entry.scheduledFor - (12L * 60L * 60L * 1000L)
        val windowEnd = entry.scheduledFor + (5L * 24L * 60L * 60L * 1000L)
        val busy = DeviceCalendarReader.readBusyIntervals(appContext, database, windowStart, windowEnd)
        val advice = ConflictCounselor.advise(
            entryTitle = entry.title,
            person = entry.person,
            scheduledForMillis = entry.scheduledFor,
            durationMinutes = entry.durationMinutes,
            busyIntervals = busy,
            userSignaledCantMakeIt = false,
            hasContactInfo = entry.sourceSignalId != null,
            excludeEntryId = entry.id,
        )
        if (ConflictCounselor.shouldAutoOpenConflictSheet(entry.confidence, advice.maxOverlapMinutes)) {
            database.scheduledEntryDao().insert(
                entry.copy(
                    hasConflict = true,
                    conflictSummary = advice.reasoningOneSentence,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
            notifier.showConflictNotification(entry, advice.reasoningOneSentence)
        }
    }

    suspend fun evaluateConflictAdvice(
        entry: ScheduledEntryEntity,
        userSignaledCantMakeIt: Boolean,
    ): ConflictAdvice {
        val now = System.currentTimeMillis()
        val windowStart = minOf(now, entry.scheduledFor) - (4L * 60L * 60L * 1000L)
        val windowEnd = maxOf(now, entry.scheduledFor) + (5L * 24L * 60L * 60L * 1000L)
        val busy = DeviceCalendarReader.readBusyIntervals(appContext, database, windowStart, windowEnd)
        return ConflictCounselor.advise(
            entryTitle = entry.title,
            person = entry.person,
            scheduledForMillis = entry.scheduledFor,
            durationMinutes = entry.durationMinutes,
            busyIntervals = busy,
            userSignaledCantMakeIt = userSignaledCantMakeIt,
            hasContactInfo = entry.sourceSignalId != null || entry.person.isNotBlank(),
            nowMillis = now,
            excludeEntryId = entry.id,
        )
    }

    suspend fun resolveConflictChoice(
        entry: ScheduledEntryEntity,
        chosenOption: ConflictOption,
        aiRecommendation: ConflictOption,
        newStartMillis: Long? = null,
    ) {
        val now = System.currentTimeMillis()
        notifier.cancelConflictNotification(entry.id)

        when (chosenOption) {
            ConflictOption.KEEP_AS_IS -> {
                val updated = entry.copy(
                    status = ScheduledEntryEntity.STATUS_CONFIRMED,
                    reminderState = ScheduledEntryEntity.REMINDER_PENDING,
                    hasConflict = false,
                    conflictSummary = null,
                    updatedAt = now,
                )
                database.scheduledEntryDao().insert(updated)
                scheduler.scheduleForConfirmedEntry(updated)
                preAlarmScheduler.scheduleForEntry(updated)
            }
            ConflictOption.RESCHEDULE -> {
                val target = newStartMillis ?: entry.scheduledFor
                database.scheduledEntryDao().reschedule(
                    id = entry.id,
                    scheduledFor = target,
                    status = ScheduledEntryEntity.STATUS_CONFIRMED,
                    reminderState = ScheduledEntryEntity.REMINDER_PENDING,
                    updatedAt = now,
                )
                notifier.cancelProvisionalNotification(entry.id)
                notifier.cancelReminderNotification(entry.id)
                val updated = entry.copy(
                    scheduledFor = target,
                    status = ScheduledEntryEntity.STATUS_CONFIRMED,
                    reminderState = ScheduledEntryEntity.REMINDER_PENDING,
                )
                scheduler.scheduleForConfirmedEntry(updated)
                preAlarmScheduler.scheduleForEntry(updated)
                com.macbernardsoft.handled.travel.TravelCoordinator(appContext, database)
                    .syncRescheduledActivity(entry.id, target)
            }
            ConflictOption.CANCEL -> {
                scheduler.cancelAllForEntry(entry.id)
                preAlarmScheduler.cancelForEntry(entry.id)
                notifier.cancelProvisionalNotification(entry.id)
                notifier.cancelReminderNotification(entry.id)
                database.scheduledEntryDao().deleteById(entry.id)
            }
            ConflictOption.SNOOZE_IGNORE -> {
                // Keep entry visible greyed out; cancel reminders so it drops silently at start time if untouched.
                scheduler.cancelAllForEntry(entry.id)
                preAlarmScheduler.cancelForEntry(entry.id)
                notifier.cancelReminderNotification(entry.id)
                database.scheduledEntryDao().updateReminderState(
                    id = entry.id,
                    reminderState = ScheduledEntryEntity.REMINDER_SNOOZED_IGNORED,
                    updatedAt = now,
                )
            }
        }

        // Log conflict resolution choice to extraction_log for the precision loop.
        database.extractionLogDao().insert(
            ExtractionLogEntity(
                signalId = entry.sourceSignalId,
                packageName = "conflict.counselor",
                sender = entry.person,
                inputText = entry.title,
                engineName = "conflict_counselor_v1",
                candidatePerson = entry.person,
                candidateAction = entry.title,
                candidateDateTime = newStartMillis ?: entry.scheduledFor,
                confidence = entry.confidence,
                tier = "CONFLICT",
                outcome = ExtractionLogEntity.OUTCOME_CONFLICT_CHOICE,
                reasoning = "User chose ${chosenOption.name} (AI recommended ${aiRecommendation.name}).",
                scheduledEntryId = entry.id,
                chosenOption = chosenOption.name,
                aiRecommendation = aiRecommendation.name,
                createdAt = now,
            ),
        )

        refreshAllSurfaces()
    }

    suspend fun confirmEntry(entryId: Long) {
        val now = System.currentTimeMillis()
        val dao = database.scheduledEntryDao()
        val entry = dao.getById(entryId) ?: return
        dao.updateStatus(entryId, ScheduledEntryEntity.STATUS_CONFIRMED, now)
        database.extractionLogDao().updateOutcomeForEntry(entryId, ExtractionLogEntity.OUTCOME_CONFIRMED)
        notifier.cancelProvisionalNotification(entryId)
        val confirmed = entry.copy(status = ScheduledEntryEntity.STATUS_CONFIRMED)
        scheduler.scheduleForConfirmedEntry(confirmed)
        preAlarmScheduler.scheduleForEntry(confirmed)
        if (confirmed.emailAccountId != null) {
            com.macbernardsoft.handled.email.EmailDeadlineAlarmScheduler(appContext)
                .scheduleForDeadlineEntry(confirmed)
        }
        refreshAllSurfaces()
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
        notifier.cancelConflictNotification(entryId)
        val updated = entry.copy(
            scheduledFor = newScheduledForMillis,
            status = ScheduledEntryEntity.STATUS_CONFIRMED,
            reminderState = ScheduledEntryEntity.REMINDER_PENDING,
        )
        scheduler.scheduleForConfirmedEntry(updated)
        preAlarmScheduler.scheduleForEntry(updated)
        com.macbernardsoft.handled.travel.TravelCoordinator(appContext, database)
            .syncRescheduledActivity(entryId, newScheduledForMillis)
        refreshAllSurfaces()
    }

    suspend fun dismissAndVeto(entryId: Long) {
        scheduler.cancelAllForEntry(entryId)
        preAlarmScheduler.cancelForEntry(entryId)
        notifier.cancelProvisionalNotification(entryId)
        notifier.cancelReminderNotification(entryId)
        notifier.cancelConflictNotification(entryId)
        database.extractionLogDao().updateOutcomeForEntry(entryId, ExtractionLogEntity.OUTCOME_VETOED)
        database.scheduledEntryDao().deleteById(entryId)
        refreshAllSurfaces()
    }

    suspend fun acknowledgeReminder(entryId: Long) {
        val now = System.currentTimeMillis()
        scheduler.cancelAllForEntry(entryId)
        preAlarmScheduler.cancelForEntry(entryId)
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
        preAlarmScheduler.cancelForEntry(entryId)
        com.macbernardsoft.handled.email.EmailDeadlineAlarmScheduler(appContext).cancelForEntry(entryId)
        database.emailDao().markHandledByScheduledEntryId(entryId)
        notifier.cancelProvisionalNotification(entryId)
        notifier.cancelReminderNotification(entryId)
        notifier.cancelConflictNotification(entryId)
        database.scheduledEntryDao().updateStatus(entryId, ScheduledEntryEntity.STATUS_DONE, now)
        database.scheduledEntryDao().updateReminderState(
            id = entryId,
            reminderState = ScheduledEntryEntity.REMINDER_ACKNOWLEDGED,
            updatedAt = now,
        )
        database.extractionLogDao().updateOutcomeForEntry(entryId, ExtractionLogEntity.OUTCOME_COMPLETED)
        refreshAllSurfaces()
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
        val now = System.currentTimeMillis()
        database.scheduledEntryDao().dropExpiredSnoozedIgnored(now)

        val entry = database.scheduledEntryDao().getById(entryId) ?: return
        if (entry.status != ScheduledEntryEntity.STATUS_CONFIRMED) return
        if (entry.reminderState == ScheduledEntryEntity.REMINDER_ACKNOWLEDGED ||
            entry.reminderState == ScheduledEntryEntity.REMINDER_CANCELLED ||
            entry.reminderState == ScheduledEntryEntity.REMINDER_SNOOZED_IGNORED
        ) {
            return
        }

        when (stage) {
            ReminderStage.HEADS_UP -> {
                // Prompt P2 #4: Non-alarm heads-up batches silently while user is in an active calendar meeting.
                val calEvents = database.calendarEventDao().getInRange(
                    now - (12L * 60L * 60L * 1000L),
                    now + (12L * 60L * 60L * 1000L),
                )
                if (AttentionGatekeeper.isUserInActiveCalendarEvent(calEvents, now)) {
                    return
                }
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
            sourcePackage = linkedSignal?.packageName ?: "manual",
            senderIdentifier = linkedSignal?.sender?.takeIf { it.isNotBlank() } ?: person.takeIf { it.isNotBlank() },
            sourceUri = null,
            senderKey = linkedSignal?.senderKey,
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
        preAlarmScheduler.scheduleForEntry(saved)
        refreshAllSurfaces()
        return saved
    }

    suspend fun rescheduleAllFutureConfirmed() {
        val now = System.currentTimeMillis()
        database.scheduledEntryDao().dropExpiredSnoozedIgnored(now)
        val futureEntries = database.scheduledEntryDao().getFutureConfirmed(now)
        futureEntries.forEach { entry ->
            if (entry.reminderState != ScheduledEntryEntity.REMINDER_ACKNOWLEDGED &&
                entry.reminderState != ScheduledEntryEntity.REMINDER_SNOOZED_IGNORED
            ) {
                scheduler.scheduleForConfirmedEntry(entry, nowMillis = now)
                preAlarmScheduler.scheduleForEntry(entry, nowMillis = now)
            }
        }
        refreshAllSurfaces()
    }

    private fun refreshAllSurfaces() {
        NextEntryWidgetProvider.requestRefresh(appContext)
        SurfaceRefreshReceiver.sendBroadcast(appContext)
    }
}
