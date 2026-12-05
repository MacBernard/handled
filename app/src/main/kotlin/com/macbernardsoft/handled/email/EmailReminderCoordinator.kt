package com.macbernardsoft.handled.email

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.macbernardsoft.handled.MainActivity
import com.macbernardsoft.handled.R
import com.macbernardsoft.handled.data.EmailAccountEntity
import com.macbernardsoft.handled.data.EmailDeadlineLeadMode
import com.macbernardsoft.handled.data.EmailMessageEntity
import com.macbernardsoft.handled.data.HandledDatabase
import com.macbernardsoft.handled.data.HandledSettingsStore
import com.macbernardsoft.handled.data.ScheduledEntryEntity
import com.macbernardsoft.handled.schedule.HandledNotificationChannels
import com.macbernardsoft.handled.schedule.HandledNotifier
import com.macbernardsoft.handled.schedule.PreActivityAlarmActionReceiver
import com.macbernardsoft.handled.schedule.PreActivityAlarmNotifier
import com.macbernardsoft.handled.schedule.PreActivityAlarmScheduler
import com.macbernardsoft.handled.schedule.ReminderScheduler
import com.macbernardsoft.handled.schedule.SurfaceRefreshReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

data class EmailDeadlineTrigger(
    val offsetMinutes: Int,
    val triggerAtMillis: Long,
)

/**
 * Prompt E3: Pure JVM-testable alarm trigger planner & alarm-clearing coordinator for email deadlines.
 */
object EmailDeadlineAlarmPlanner {
    val ALL_LEAD_OFFSETS = listOf(15, 30, 60)

    fun computeTriggers(
        deadlineMillis: Long,
        leadMode: EmailDeadlineLeadMode,
        nowMillis: Long,
    ): List<EmailDeadlineTrigger> {
        return leadMode.offsetsMinutes.mapNotNull { offsetMin ->
            val triggerAt = deadlineMillis - (offsetMin * 60_000L)
            if (triggerAt > nowMillis) {
                EmailDeadlineTrigger(offsetMinutes = offsetMin, triggerAtMillis = triggerAt)
            } else {
                null
            }
        }
    }
}

interface EmailAlarmCanceller {
    fun cancelAllAlarmsForEntry(entryId: Long)
}

/**
 * Prompt E3: Pure testable coordinator that marks an email thread/entry handled and guarantees
 * all pending alarms for that entry are cancelled so a handled thread can never ring again.
 */
object EmailHandledStateCoordinator {
    suspend fun markHandledAndClearAlarms(
        isAlreadyHandled: Boolean,
        scheduledEntryId: Long?,
        onMarkDbHandled: suspend () -> Unit,
        alarmCanceller: EmailAlarmCanceller,
    ): Boolean {
        if (!isAlreadyHandled) {
            onMarkDbHandled()
        }
        if (scheduledEntryId != null && scheduledEntryId > 0L) {
            alarmCanceller.cancelAllAlarmsForEntry(scheduledEntryId)
            return true
        }
        return false
    }
}

/**
 * Prompt E3: Schedules exact deadline alarms via `AlarmManager.setExactAndAllowWhileIdle`
 * under SCHEDULE_EXACT_ALARM and fires on S1's alarm-grade channel (`CHANNEL_ACTIVITY_ALARMS`)
 * with title `"Deadline: <subject>"`.
 */
class EmailDeadlineAlarmScheduler(context: Context) : EmailAlarmCanceller {
    private val appContext = context.applicationContext
    private val alarmManager = appContext.getSystemService(AlarmManager::class.java)

    fun scheduleForDeadlineEntry(
        entry: ScheduledEntryEntity,
        nowMillis: Long = System.currentTimeMillis(),
    ) {
        cancelForEntry(entry.id)
        if (entry.status != ScheduledEntryEntity.STATUS_CONFIRMED) return
        val leadMode = HandledSettingsStore(appContext).current().emailDeadlineLeadMode
        val triggers = EmailDeadlineAlarmPlanner.computeTriggers(
            deadlineMillis = entry.scheduledFor,
            leadMode = leadMode,
            nowMillis = nowMillis,
        )
        val manager = alarmManager ?: return
        val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            manager.canScheduleExactAlarms()
        } else {
            true
        }
        triggers.forEach { trigger ->
            val pi = buildReceiverPi(entry.id, trigger.offsetMinutes)
            runCatching {
                if (canExact) {
                    manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger.triggerAtMillis, pi)
                } else {
                    manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger.triggerAtMillis, pi)
                }
            }
        }
    }

    fun cancelForEntry(entryId: Long) {
        PreActivityAlarmNotifier.cancel(appContext, entryId)
        val manager = alarmManager ?: return
        EmailDeadlineAlarmPlanner.ALL_LEAD_OFFSETS.forEach { offset ->
            manager.cancel(buildReceiverPi(entryId, offset))
        }
    }

    override fun cancelAllAlarmsForEntry(entryId: Long) {
        cancelForEntry(entryId)
        ReminderScheduler(appContext).cancelAllForEntry(entryId)
        PreActivityAlarmScheduler(appContext).cancelForEntry(entryId)
    }

    private fun buildReceiverPi(entryId: Long, offsetMinutes: Int): PendingIntent {
        val intent = Intent(appContext, EmailDeadlineAlarmReceiver::class.java).apply {
            action = ACTION_FIRE_EMAIL_DEADLINE
            putExtra(EXTRA_ENTRY_ID, entryId)
            putExtra(EXTRA_OFFSET_MINUTES, offsetMinutes)
        }
        val rc = 810_000 + ((entryId % 50_000L).toInt() * 100) + offsetMinutes
        return PendingIntent.getBroadcast(
            appContext,
            rc,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val ACTION_FIRE_EMAIL_DEADLINE = "com.macbernardsoft.handled.ACTION_FIRE_EMAIL_DEADLINE"
        const val EXTRA_ENTRY_ID = "extra_email_deadline_entry_id"
        const val EXTRA_OFFSET_MINUTES = "extra_email_deadline_offset"
    }
}

class EmailDeadlineAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val entryId = intent.getLongExtra(EmailDeadlineAlarmScheduler.EXTRA_ENTRY_ID, -1L)
        if (entryId <= 0L) return
        val offsetMinutes = intent.getIntExtra(EmailDeadlineAlarmScheduler.EXTRA_OFFSET_MINUTES, 30)
        val firedAt = System.currentTimeMillis()
        val pendingResult = goAsync()
        val appCtx = context.applicationContext

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val db = HandledDatabase.tryGetInstance(appCtx) ?: return@launch
                val entry = db.scheduledEntryDao().getById(entryId) ?: return@launch
                if (entry.status != ScheduledEntryEntity.STATUS_CONFIRMED) return@launch
                val linkedMsg = db.emailDao().getByScheduledEntryId(entryId)
                if (linkedMsg != null && linkedMsg.isHandled) return@launch

                PreActivityAlarmNotifier.show(
                    context = appCtx,
                    entry = entry,
                    offsetMinutes = offsetMinutes,
                    firedAtMillis = firedAt,
                    isSnooze = false,
                )
                PreActivityAlarmNotifier.logPreAlarmEvent(
                    database = db,
                    entry = entry,
                    entryId = entryId,
                    offsetMinutes = offsetMinutes,
                    firedAtMillis = firedAt,
                    userAction = "fired_email_deadline",
                )
            } finally {
                pendingResult.finish()
            }
        }
    }
}

/**
 * Prompt E3: Posts the at-most-once 48h alarm-grade nudge for unhandled ACTION_NEEDED threads,
 * and handles clearing pending alarms/digests when a thread is replied to or marked handled.
 */
object EmailReminderCoordinator {
    private const val ACTION_48H_NOTIFICATION_BASE = 84_000
    private const val DIGEST_NOTIFICATION_BASE = 86_000

    fun postOneTime48hActionNudge(
        context: Context,
        account: EmailAccountEntity,
        message: EmailMessageEntity,
    ) {
        val appCtx = context.applicationContext
        if (!account.deadlineAlarmsEnabled) return
        if (!canPostNotifications(appCtx)) return
        HandledNotificationChannels.ensureCreated(appCtx)

        val openAppPi = PendingIntent.getActivity(
            appCtx,
            ACTION_48H_NOTIFICATION_BASE + (message.id % 1000).toInt(),
            Intent(appCtx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(appCtx, HandledNotificationChannels.CHANNEL_ACTIVITY_ALARMS)
            .setSmallIcon(R.mipmap.ic_launcher_monochrome)
            .setContentTitle("Action needed (48h+): ${message.subject}")
            .setContentText("From ${message.fromName.ifBlank { message.fromAddress }} · ${account.address}")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(openAppPi)
            .build()

        NotificationManagerCompat.from(appCtx).notify(
            ACTION_48H_NOTIFICATION_BASE + (message.id % 1000).toInt(),
            notification,
        )
    }

    suspend fun markMessageOrThreadHandled(
        context: Context,
        database: HandledDatabase,
        message: EmailMessageEntity,
    ) {
        val appCtx = context.applicationContext
        val canceller = EmailDeadlineAlarmScheduler(appCtx)
        EmailHandledStateCoordinator.markHandledAndClearAlarms(
            isAlreadyHandled = message.isHandled,
            scheduledEntryId = message.scheduledEntryId,
            onMarkDbHandled = {
                database.emailDao().markThreadHandled(message.accountId, message.threadId)
                message.scheduledEntryId?.let { entryId ->
                    database.scheduledEntryDao().updateStatus(
                        id = entryId,
                        status = ScheduledEntryEntity.STATUS_DONE,
                        updatedAt = System.currentTimeMillis(),
                    )
                }
            },
            alarmCanceller = canceller,
        )
        NotificationManagerCompat.from(appCtx).cancel(
            ACTION_48H_NOTIFICATION_BASE + (message.id % 1000).toInt(),
        )
        SurfaceRefreshReceiver.sendBroadcast(appCtx)
    }

    suspend fun postDailyDigestForAccounts(context: Context) {
        val appCtx = context.applicationContext
        if (!canPostNotifications(appCtx)) return
        HandledNotificationChannels.ensureCreated(appCtx)
        val db = HandledDatabase.tryGetInstance(appCtx) ?: return
        val accounts = db.emailDao().getEnabledAccounts().filter { it.digestEnabled }

        accounts.forEach { account ->
            val awaiting = db.emailDao().getAwaitingReplyForAccount(account.id)
            val notifId = DIGEST_NOTIFICATION_BASE + (account.id % 500).toInt()
            if (awaiting.isEmpty()) {
                NotificationManagerCompat.from(appCtx).cancel(notifId)
                return@forEach
            }

            val openAppPi = PendingIntent.getActivity(
                appCtx,
                notifId,
                Intent(appCtx, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val title = "Mail needing you · ${awaiting.size} thread(s) (${account.address})"
            val inboxStyle = NotificationCompat.InboxStyle().setBigContentTitle(title)
            awaiting.take(6).forEach { msg ->
                val tag = if (msg.isActionNeeded) "[Action] " else ""
                inboxStyle.addLine("$tag${msg.fromName.ifBlank { msg.fromAddress }}: ${msg.subject}")
            }
            if (awaiting.size > 6) {
                inboxStyle.setSummaryText("+${awaiting.size - 6} more awaiting reply")
            }

            val notification = NotificationCompat.Builder(appCtx, HandledNotificationChannels.CHANNEL_MAIL_DIGEST)
                .setSmallIcon(R.mipmap.ic_launcher_monochrome)
                .setContentTitle(title)
                .setContentText(awaiting.first().subject)
                .setStyle(inboxStyle)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .setContentIntent(openAppPi)
                .build()

            NotificationManagerCompat.from(appCtx).notify(notifId, notification)
        }
    }

    private fun canPostNotifications(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }
}

class EmailDigestWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        EmailReminderCoordinator.postDailyDigestForAccounts(applicationContext)
        return Result.success()
    }
}

object EmailDigestScheduler {
    const val UNIQUE_WORK_NAME = "handled_daily_mail_digest"

    fun computeInitialDelayMillis(now: ZonedDateTime, digestHour: Int): Long {
        val targetTime = LocalTime.of(digestHour.coerceIn(0, 23), 0)
        var nextRun = now.with(targetTime).withSecond(0).withNano(0)
        if (!nextRun.isAfter(now)) {
            nextRun = nextRun.plusDays(1)
        }
        return Duration.between(now, nextRun).toMillis().coerceAtLeast(1_000L)
    }

    fun scheduleDailyDigest(context: Context) {
        val digestHour = HandledSettingsStore(context).current().emailDigestHour
        val delayMs = computeInitialDelayMillis(ZonedDateTime.now(ZoneId.systemDefault()), digestHour)
        val req = PeriodicWorkRequestBuilder<EmailDigestWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            req,
        )
    }
}
