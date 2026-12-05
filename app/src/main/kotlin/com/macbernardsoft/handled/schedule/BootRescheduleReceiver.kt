package com.macbernardsoft.handled.schedule

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.macbernardsoft.handled.email.EmailSyncScheduler
import com.macbernardsoft.handled.records.WeeklyDigestScheduler
import com.macbernardsoft.handled.signals.ListenerKeepAliveScheduler
import com.macbernardsoft.handled.travel.TravelCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Re-registers exact alarms after device reboot or when exact-alarm permission is granted.
 */
class BootRescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
        ) {
            return
        }

        val pendingResult = goAsync()
        val appContext = context.applicationContext

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                DailyBriefingScheduler.scheduleDailyBriefing(appContext)
                SurfaceRefreshScheduler.scheduleAll(appContext)
                WeeklyDigestScheduler.scheduleSundayEvening(appContext)
                ListenerKeepAliveScheduler.scheduleEvery15Minutes(appContext)
                ListenerKeepAliveScheduler.checkNow(appContext)
                CalendarSyncRepository.syncReadOnly(appContext)
                ScheduleCoordinator(appContext).rescheduleAllFutureConfirmed()
                TravelCoordinator(appContext).rescheduleAllFutureHolds()
                EmailSyncScheduler.scheduleAllEnabled(appContext)
                LockScreenTodayNotifier.refresh(appContext)
                NextEntryWidgetProvider.requestRefresh(appContext)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
