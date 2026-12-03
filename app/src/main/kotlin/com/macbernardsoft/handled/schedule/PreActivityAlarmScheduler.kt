package com.macbernardsoft.handled.schedule

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.macbernardsoft.handled.MainActivity
import com.macbernardsoft.handled.R
import com.macbernardsoft.handled.comm.SourceDeepLinkLauncher
import com.macbernardsoft.handled.comm.SourceDeepLinkResolver
import com.macbernardsoft.handled.comm.SourceKind
import com.macbernardsoft.handled.data.ExtractionLogEntity
import com.macbernardsoft.handled.data.HandledDatabase
import com.macbernardsoft.handled.data.HandledSettingsStore
import com.macbernardsoft.handled.data.PreActivityAlertMode
import com.macbernardsoft.handled.data.ScheduledEntryEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

data class PreAlarmTrigger(
    val offsetMinutes: Int,
    val triggerAtMillis: Long,
)

/**
 * Prompt S1: Pure JVM-testable schedule planner for pre-activity alarm-grade alerts.
 */
object PreActivityAlarmPlanner {
    const val SNOOZE_MINUTES = 10
    val KNOWN_OFFSETS = listOf(30, 15, SNOOZE_MINUTES)

    fun computePreAlarmTriggers(
        scheduledForMillis: Long,
        mode: PreActivityAlertMode,
        nowMillis: Long,
    ): List<PreAlarmTrigger> {
        if (mode == PreActivityAlertMode.OFF) return emptyList()
        return mode.offsetsMinutes.mapNotNull { offsetMin ->
            val triggerAt = scheduledForMillis - (offsetMin * 60_000L)
            if (triggerAt > nowMillis) {
                PreAlarmTrigger(offsetMinutes = offsetMin, triggerAtMillis = triggerAt)
            } else {
                null
            }
        }
    }
}

/**
 * Prompt S1: Schedules pre-activity alarm-grade alerts using `AlarmManager.setAlarmClock`
 * (highest Android wake priority, separate from the existing T-1h / T-15m / T-10m reminder ladder).
 */
class PreActivityAlarmScheduler(context: Context) {
    private val appContext = context.applicationContext
    private val alarmManager = appContext.getSystemService(AlarmManager::class.java)

    fun scheduleForEntry(
        entry: ScheduledEntryEntity,
        nowMillis: Long = System.currentTimeMillis(),
    ) {
        cancelForEntry(entry.id)
        if (entry.status != ScheduledEntryEntity.STATUS_CONFIRMED) return
        if (entry.reminderState == ScheduledEntryEntity.REMINDER_ACKNOWLEDGED ||
            entry.reminderState == ScheduledEntryEntity.REMINDER_CANCELLED ||
            entry.reminderState == ScheduledEntryEntity.REMINDER_SNOOZED_IGNORED
        ) {
            return
        }

        val mode = HandledSettingsStore(appContext).current().preActivityAlertMode
        val triggers = PreActivityAlarmPlanner.computePreAlarmTriggers(
            scheduledForMillis = entry.scheduledFor,
            mode = mode,
            nowMillis = nowMillis,
        )
        triggers.forEach { trigger ->
            scheduleAlarmClock(
                entryId = entry.id,
                offsetMinutes = trigger.offsetMinutes,
                triggerAtMillis = trigger.triggerAtMillis,
                isSnooze = false,
            )
        }
    }

    fun scheduleSnooze10m(
        entryId: Long,
        originalOffsetMinutes: Int,
        nowMillis: Long = System.currentTimeMillis(),
    ) {
        val triggerAt = nowMillis + (PreActivityAlarmPlanner.SNOOZE_MINUTES * 60_000L)
        scheduleAlarmClock(
            entryId = entryId,
            offsetMinutes = originalOffsetMinutes,
            triggerAtMillis = triggerAt,
            isSnooze = true,
        )
    }

    fun cancelForEntry(entryId: Long) {
        PreActivityAlarmNotifier.cancel(appContext, entryId)
        val manager = alarmManager ?: return
        PreActivityAlarmPlanner.KNOWN_OFFSETS.forEach { offset ->
            manager.cancel(buildReceiverPendingIntent(entryId, offset, isSnooze = false))
            manager.cancel(buildReceiverPendingIntent(entryId, offset, isSnooze = true))
        }
    }

    suspend fun rescheduleAllFutureConfirmed(
        database: HandledDatabase,
        nowMillis: Long = System.currentTimeMillis(),
    ) {
        val future = database.scheduledEntryDao().getFutureConfirmed(nowMillis)
        future.forEach { entry ->
            scheduleForEntry(entry, nowMillis = nowMillis)
        }
    }

    private fun scheduleAlarmClock(
        entryId: Long,
        offsetMinutes: Int,
        triggerAtMillis: Long,
        isSnooze: Boolean,
    ) {
        val manager = alarmManager ?: return
        val showIntent = PendingIntent.getActivity(
            appContext,
            requestCode(entryId, offsetMinutes, isSnooze) + 700_000,
            Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(MainActivity.EXTRA_DETAIL_ENTRY_ID, entryId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val triggerPi = buildReceiverPendingIntent(entryId, offsetMinutes, isSnooze)
        val clockInfo = AlarmManager.AlarmClockInfo(triggerAtMillis, showIntent)
        runCatching {
            manager.setAlarmClock(clockInfo, triggerPi)
        }
    }

    private fun buildReceiverPendingIntent(
        entryId: Long,
        offsetMinutes: Int,
        isSnooze: Boolean,
    ): PendingIntent {
        val intent = Intent(appContext, PreActivityAlarmReceiver::class.java).apply {
            action = ACTION_FIRE_PRE_ALARM
            putExtra(EXTRA_ENTRY_ID, entryId)
            putExtra(EXTRA_OFFSET_MINUTES, offsetMinutes)
            putExtra(EXTRA_IS_SNOOZE, isSnooze)
        }
        return PendingIntent.getBroadcast(
            appContext,
            requestCode(entryId, offsetMinutes, isSnooze),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun requestCode(entryId: Long, offsetMinutes: Int, isSnooze: Boolean): Int {
        val base = ((entryId % 100_000L).toInt()) * 100
        val snoozeBit = if (isSnooze) 50 else 0
        return 600_000 + base + snoozeBit + (offsetMinutes.coerceIn(0, 49))
    }

    companion object {
        const val ACTION_FIRE_PRE_ALARM = "com.macbernardsoft.handled.ACTION_FIRE_PRE_ACTIVITY_ALARM"
        const val EXTRA_ENTRY_ID = "extra_pre_alarm_entry_id"
        const val EXTRA_OFFSET_MINUTES = "extra_pre_alarm_offset_minutes"
        const val EXTRA_IS_SNOOZE = "extra_pre_alarm_is_snooze"
        const val EXTRA_FIRED_AT = "extra_pre_alarm_fired_at"

        fun buildChannelDndSettingsIntent(context: Context): Intent {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    putExtra(Settings.EXTRA_CHANNEL_ID, HandledNotificationChannels.CHANNEL_ACTIVITY_ALARMS)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            } else {
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
        }
    }
}

/**
 * Prompt S1: Posts & cancels the insistent full-screen pre-activity alarm notification.
 * Sets `Notification.FLAG_INSISTENT` so the ALARM ringtone repeats until user action.
 */
object PreActivityAlarmNotifier {
    fun notificationId(entryId: Long): Int = 52_000 + (entryId % 10_000L).toInt()

    fun cancel(context: Context, entryId: Long) {
        NotificationManagerCompat.from(context.applicationContext).cancel(notificationId(entryId))
    }

    fun show(
        context: Context,
        entry: ScheduledEntryEntity,
        offsetMinutes: Int,
        firedAtMillis: Long,
        isSnooze: Boolean,
    ) {
        val appCtx = context.applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(appCtx, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        HandledNotificationChannels.ensureCreated(appCtx)

        val timeText = HandledNotifier.formatHumanTime(entry.scheduledFor)
        val locationPart = entry.location?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
        val label = if (isSnooze) "Snoozed alarm" else "$offsetMinutes min before"

        val fullScreenIntent = Intent(appCtx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_PRE_ALARM_ENTRY_ID, entry.id)
            putExtra(MainActivity.EXTRA_PRE_ALARM_OFFSET, offsetMinutes)
            putExtra(MainActivity.EXTRA_PRE_ALARM_FIRED_AT, firedAtMillis)
        }
        val fullScreenPi = PendingIntent.getActivity(
            appCtx,
            notificationId(entry.id) + 100,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val donePi = buildActionPi(appCtx, entry.id, offsetMinutes, firedAtMillis, PreActivityAlarmActionReceiver.ACTION_DONE, 1)
        val snoozePi = buildActionPi(appCtx, entry.id, offsetMinutes, firedAtMillis, PreActivityAlarmActionReceiver.ACTION_SNOOZE_10M, 2)
        val openSourcePi = buildActionPi(appCtx, entry.id, offsetMinutes, firedAtMillis, PreActivityAlarmActionReceiver.ACTION_OPEN_SOURCE, 3)

        val builder = NotificationCompat.Builder(appCtx, HandledNotificationChannels.CHANNEL_ACTIVITY_ALARMS)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("${entry.title} ($label)")
            .setContentText("$timeText$locationPart")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("${entry.title}\n$timeText$locationPart\nTap Done, Snooze 10 min, or Open source to silence."),
            )
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(fullScreenPi)
            .setFullScreenIntent(fullScreenPi, true)
            .addAction(0, "Done", donePi)
            .addAction(0, "Snooze 10m", snoozePi)

        val spec = SourceDeepLinkResolver.buildSpec(entry = entry, calendarEvent = null)
        if (spec.sourceKind != SourceKind.MANUAL) {
            builder.addAction(0, "Open source", openSourcePi)
        }

        val notification = builder.build().apply {
            // Prompt S1: Repeat ringtone on ALARM stream until user acts.
            flags = flags or Notification.FLAG_INSISTENT
        }
        NotificationManagerCompat.from(appCtx).notify(notificationId(entry.id), notification)
    }

    private fun buildActionPi(
        context: Context,
        entryId: Long,
        offsetMinutes: Int,
        firedAtMillis: Long,
        action: String,
        slot: Int,
    ): PendingIntent {
        val intent = Intent(context, PreActivityAlarmActionReceiver::class.java).apply {
            this.action = action
            putExtra(PreActivityAlarmScheduler.EXTRA_ENTRY_ID, entryId)
            putExtra(PreActivityAlarmScheduler.EXTRA_OFFSET_MINUTES, offsetMinutes)
            putExtra(PreActivityAlarmScheduler.EXTRA_FIRED_AT, firedAtMillis)
        }
        return PendingIntent.getBroadcast(
            context,
            notificationId(entryId) * 10 + slot,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    suspend fun logPreAlarmEvent(
        database: HandledDatabase,
        entry: ScheduledEntryEntity?,
        entryId: Long,
        offsetMinutes: Int,
        firedAtMillis: Long,
        userAction: String,
    ) {
        val now = System.currentTimeMillis()
        database.extractionLogDao().insert(
            ExtractionLogEntity(
                signalId = entry?.sourceSignalId,
                packageName = entry?.sourcePackage ?: "handled.pre_alarm",
                sender = entry?.person ?: "Self",
                inputText = entry?.title ?: "Entry #$entryId",
                engineName = "pre_activity_alarm_v1",
                candidatePerson = entry?.person ?: "Self",
                candidateAction = entry?.title ?: "Entry #$entryId",
                candidateDateTime = entry?.scheduledFor,
                confidence = entry?.confidence ?: 1.0f,
                tier = "PRE_ALARM",
                outcome = ExtractionLogEntity.OUTCOME_PRE_ALARM,
                reasoning = "Pre-activity alarm (${offsetMinutes}m before): $userAction.",
                scheduledEntryId = entryId,
                alertType = "pre_alarm",
                alertOffsetMinutes = offsetMinutes,
                alertFiredAt = firedAtMillis,
                alertUserAction = userAction,
                createdAt = now,
            ),
        )
    }
}

class PreActivityAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val entryId = intent.getLongExtra(PreActivityAlarmScheduler.EXTRA_ENTRY_ID, -1L)
        if (entryId <= 0L) return
        val offsetMinutes = intent.getIntExtra(PreActivityAlarmScheduler.EXTRA_OFFSET_MINUTES, 30)
        val isSnooze = intent.getBooleanExtra(PreActivityAlarmScheduler.EXTRA_IS_SNOOZE, false)
        val firedAt = System.currentTimeMillis()

        val pendingResult = goAsync()
        val appCtx = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val db = HandledDatabase.tryGetInstance(appCtx) ?: return@launch
                val entry = db.scheduledEntryDao().getById(entryId) ?: return@launch
                if (entry.status != ScheduledEntryEntity.STATUS_CONFIRMED) return@launch
                if (entry.reminderState == ScheduledEntryEntity.REMINDER_ACKNOWLEDGED ||
                    entry.reminderState == ScheduledEntryEntity.REMINDER_CANCELLED ||
                    entry.reminderState == ScheduledEntryEntity.REMINDER_SNOOZED_IGNORED
                ) {
                    return@launch
                }
                PreActivityAlarmNotifier.show(appCtx, entry, offsetMinutes, firedAt, isSnooze)
                PreActivityAlarmNotifier.logPreAlarmEvent(
                    database = db,
                    entry = entry,
                    entryId = entryId,
                    offsetMinutes = offsetMinutes,
                    firedAtMillis = firedAt,
                    userAction = if (isSnooze) "fired_snooze" else "fired",
                )
            } finally {
                pendingResult.finish()
            }
        }
    }
}

class PreActivityAlarmActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val entryId = intent.getLongExtra(PreActivityAlarmScheduler.EXTRA_ENTRY_ID, -1L)
        if (entryId <= 0L) return
        val offsetMinutes = intent.getIntExtra(PreActivityAlarmScheduler.EXTRA_OFFSET_MINUTES, 30)
        val firedAt = intent.getLongExtra(PreActivityAlarmScheduler.EXTRA_FIRED_AT, System.currentTimeMillis())
        val action = intent.action ?: return

        // Stop insistent ringing immediately on any user action.
        PreActivityAlarmNotifier.cancel(context, entryId)

        val pendingResult = goAsync()
        val appCtx = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val db = HandledDatabase.tryGetInstance(appCtx) ?: return@launch
                val entry = db.scheduledEntryDao().getById(entryId)
                val coordinator = ScheduleCoordinator(appCtx, database = db)
                val loggedAction = when (action) {
                    ACTION_DONE -> {
                        coordinator.markDone(entryId)
                        "done"
                    }
                    ACTION_SNOOZE_10M -> {
                        PreActivityAlarmScheduler(appCtx).scheduleSnooze10m(
                            entryId = entryId,
                            originalOffsetMinutes = offsetMinutes,
                        )
                        "snooze_10m"
                    }
                    ACTION_OPEN_SOURCE -> {
                        if (entry != null) {
                            val spec = SourceDeepLinkResolver.buildSpec(entry = entry, calendarEvent = null)
                            SourceDeepLinkLauncher.openSource(appCtx, spec, approvedDraftText = null)
                        }
                        "open_source"
                    }
                    else -> "dismissed"
                }
                PreActivityAlarmNotifier.logPreAlarmEvent(
                    database = db,
                    entry = entry,
                    entryId = entryId,
                    offsetMinutes = offsetMinutes,
                    firedAtMillis = firedAt,
                    userAction = loggedAction,
                )
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_DONE = "com.macbernardsoft.handled.PRE_ALARM_DONE"
        const val ACTION_SNOOZE_10M = "com.macbernardsoft.handled.PRE_ALARM_SNOOZE_10M"
        const val ACTION_OPEN_SOURCE = "com.macbernardsoft.handled.PRE_ALARM_OPEN_SOURCE"
    }
}
