package com.macbernardsoft.handled.schedule

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Handles one-tap notification actions: Yes (confirm), Dismiss (delete + veto),
 * Acknowledge (stop escalation), and Snooze (10m).
 */
class ScheduleActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val entryId = intent.getLongExtra(ReminderScheduler.EXTRA_ENTRY_ID, -1L)
        if (entryId <= 0L) return

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        val action = intent.action

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val coordinator = ScheduleCoordinator(appContext)
                when (action) {
                    ACTION_CONFIRM -> coordinator.confirmEntry(entryId)
                    ACTION_DISMISS_VETO -> coordinator.dismissAndVeto(entryId)
                    ACTION_ACKNOWLEDGE -> coordinator.acknowledgeReminder(entryId)
                    ACTION_SNOOZE -> coordinator.snoozeReminder(entryId)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_CONFIRM = "com.macbernardsoft.handled.action.CONFIRM_ENTRY"
        const val ACTION_DISMISS_VETO = "com.macbernardsoft.handled.action.DISMISS_VETO_ENTRY"
        const val ACTION_ACKNOWLEDGE = "com.macbernardsoft.handled.action.ACKNOWLEDGE_REMINDER"
        const val ACTION_SNOOZE = "com.macbernardsoft.handled.action.SNOOZE_REMINDER"
    }
}
