package com.macbernardsoft.handled.schedule

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Fires on AlarmManager exact/fallback alarms for T-1h heads-up, T-15m full alarm,
 * 10-minute re-escalations, and snooze wakes.
 */
class ReminderAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_REMINDER_TRIGGER) return
        val entryId = intent.getLongExtra(ReminderScheduler.EXTRA_ENTRY_ID, -1L)
        if (entryId <= 0L) return

        val stageName = intent.getStringExtra(ReminderScheduler.EXTRA_REMINDER_STAGE)
            ?: ReminderStage.FULL_ALARM.name
        val stage = runCatching { ReminderStage.valueOf(stageName) }.getOrDefault(ReminderStage.FULL_ALARM)
        val escalationCount = intent.getIntExtra(ReminderScheduler.EXTRA_ESCALATION_COUNT, 1)

        val pendingResult = goAsync()
        val appContext = context.applicationContext

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                ScheduleCoordinator(appContext).handleAlarmTrigger(
                    entryId = entryId,
                    stage = stage,
                    escalationCount = escalationCount,
                )
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_REMINDER_TRIGGER = "com.macbernardsoft.handled.action.REMINDER_TRIGGER"
    }
}
