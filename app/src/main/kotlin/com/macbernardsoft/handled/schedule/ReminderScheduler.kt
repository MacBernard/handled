package com.macbernardsoft.handled.schedule

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.macbernardsoft.handled.data.ScheduledEntryEntity

/**
 * Schedules exact alarms via [AlarmManager.setExactAndAllowWhileIdle], with a safe
 * Android 14+ inexact fallback when exact-alarm permission is not granted.
 */
class ReminderScheduler(private val context: Context) {
    private val alarmManager: AlarmManager? = context.getSystemService(AlarmManager::class.java)

    fun scheduleForConfirmedEntry(
        entry: ScheduledEntryEntity,
        nowMillis: Long = System.currentTimeMillis(),
    ) {
        cancelAllForEntry(entry.id)
        val plan = ReminderPlan.computeInitialPlan(
            scheduledForMillis = entry.scheduledFor,
            nowMillis = nowMillis,
        )

        plan.headsUpAtMillis?.let { triggerAt ->
            scheduleAlarm(
                triggerAtMillis = triggerAt,
                pendingIntent = buildAlarmPendingIntent(
                    entryId = entry.id,
                    stage = ReminderStage.HEADS_UP,
                    escalationCount = 0,
                ),
            )
        }

        scheduleAlarm(
            triggerAtMillis = plan.fullAlarmAtMillis,
            pendingIntent = buildAlarmPendingIntent(
                entryId = entry.id,
                stage = ReminderStage.FULL_ALARM,
                escalationCount = 1,
            ),
        )
    }

    fun scheduleReescalation(
        entryId: Long,
        nextEscalationCount: Int,
        fromMillis: Long = System.currentTimeMillis(),
    ) {
        if (nextEscalationCount > ReminderPlan.MAX_ESCALATIONS) return
        scheduleAlarm(
            triggerAtMillis = ReminderPlan.nextReescalationMillis(fromMillis),
            pendingIntent = buildAlarmPendingIntent(
                entryId = entryId,
                stage = ReminderStage.REESCALATE,
                escalationCount = nextEscalationCount,
            ),
        )
    }

    fun scheduleSnooze(
        entryId: Long,
        fromMillis: Long = System.currentTimeMillis(),
    ) {
        cancelStage(entryId, ReminderStage.REESCALATE)
        scheduleAlarm(
            triggerAtMillis = ReminderPlan.nextSnoozeMillis(fromMillis),
            pendingIntent = buildAlarmPendingIntent(
                entryId = entryId,
                stage = ReminderStage.SNOOZE,
                escalationCount = 1,
            ),
        )
    }

    fun cancelAllForEntry(entryId: Long) {
        ReminderStage.entries.forEach { stage ->
            cancelStage(entryId, stage)
        }
    }

    private fun cancelStage(entryId: Long, stage: ReminderStage) {
        val manager = alarmManager ?: return
        val pi = buildAlarmPendingIntent(entryId, stage, escalationCount = 0)
        manager.cancel(pi)
        pi.cancel()
    }

    private fun scheduleAlarm(triggerAtMillis: Long, pendingIntent: PendingIntent) {
        val manager = alarmManager ?: return
        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || manager.canScheduleExactAlarms()
        try {
            if (canExact) {
                manager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent,
                )
            } else {
                // Android 14+ degraded fallback when SCHEDULE_EXACT_ALARM is not granted.
                manager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent,
                )
            }
        } catch (_: SecurityException) {
            manager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAtMillis,
                pendingIntent,
            )
        }
    }

    private fun buildAlarmPendingIntent(
        entryId: Long,
        stage: ReminderStage,
        escalationCount: Int,
    ): PendingIntent {
        val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
            action = ReminderAlarmReceiver.ACTION_REMINDER_TRIGGER
            putExtra(EXTRA_ENTRY_ID, entryId)
            putExtra(EXTRA_REMINDER_STAGE, stage.name)
            putExtra(EXTRA_ESCALATION_COUNT, escalationCount)
        }
        val requestCode = ((entryId.toInt() and 0x0FFF) shl 4) + stage.ordinal
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val EXTRA_ENTRY_ID = "extra_entry_id"
        const val EXTRA_REMINDER_STAGE = "extra_reminder_stage"
        const val EXTRA_ESCALATION_COUNT = "extra_escalation_count"
    }
}
