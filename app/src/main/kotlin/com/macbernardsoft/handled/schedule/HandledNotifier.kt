package com.macbernardsoft.handled.schedule

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.macbernardsoft.handled.MainActivity
import com.macbernardsoft.handled.R
import com.macbernardsoft.handled.data.ScheduledEntryEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class HandledNotifier(private val context: Context) {

    /**
     * Prompt H2: Instant heads-up confirmation banner for provisional items (0.40–0.79)
     * over any app and on the lock screen (VISIBILITY_PUBLIC + full-screen intent).
     * Never uses SYSTEM_ALERT_WINDOW.
     */
    fun showProvisionalQuestion(
        entry: ScheduledEntryEntity,
        signalSummary: String? = null,
    ) {
        if (!canPostNotifications()) return
        HandledNotificationChannels.ensureCreated(context)

        val timeText = formatHumanTime(entry.scheduledFor)
        val confirmTitle = "Confirm: ${entry.title}"
        val summaryLine = signalSummary?.trim()?.takeIf { it.isNotEmpty() }?.let {
            "${entry.person} · $timeText — ${it.take(90)}"
        } ?: "${entry.person} · $timeText"

        val yesIntent = buildActionBroadcast(entry.id, ScheduleActionReceiver.ACTION_CONFIRM, 1)
        val dismissIntent = buildActionBroadcast(entry.id, ScheduleActionReceiver.ACTION_DISMISS_VETO, 2)
        val changeIntent = buildEditActivityIntent(entry.id)
        val fullScreenConfirmIntent = buildConfirmActivityIntent(entry.id)

        val notification = NotificationCompat.Builder(context, HandledNotificationChannels.CHANNEL_PROVISIONAL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(confirmTitle)
            .setContentText(summaryLine)
            .setStyle(NotificationCompat.BigTextStyle().bigText(summaryLine))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setFullScreenIntent(fullScreenConfirmIntent, true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setContentIntent(fullScreenConfirmIntent)
            .addAction(0, "Yes, schedule", yesIntent)
            .addAction(0, "Change", changeIntent)
            .addAction(0, "Dismiss", dismissIntent)
            .build()

        NotificationManagerCompat.from(context).notify(provisionalNotificationId(entry.id), notification)
    }

    fun showHeadsUpNotification(entry: ScheduledEntryEntity) {
        if (!canPostNotifications()) return
        HandledNotificationChannels.ensureCreated(context)

        val timeText = formatHumanTime(entry.scheduledFor)
        val ackIntent = buildActionBroadcast(entry.id, ScheduleActionReceiver.ACTION_ACKNOWLEDGE, 3)
        val snoozeIntent = buildActionBroadcast(entry.id, ScheduleActionReceiver.ACTION_SNOOZE, 4)
        val cantMakeItIntent = buildConflictActivityIntent(entry.id)

        val notification = NotificationCompat.Builder(context, HandledNotificationChannels.CHANNEL_HEADS_UP)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("In 1 hour: ${entry.person}")
            .setContentText("${entry.title} · $timeText")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .addAction(0, "Got it", ackIntent)
            .addAction(0, "Can't make it", cantMakeItIntent)
            .addAction(0, "Snooze 10m", snoozeIntent)
            .build()

        NotificationManagerCompat.from(context).notify(reminderNotificationId(entry.id), notification)
    }

    fun showFullAlarmNotification(entry: ScheduledEntryEntity, escalationCount: Int) {
        if (!canPostNotifications()) return
        HandledNotificationChannels.ensureCreated(context)

        val timeText = formatHumanTime(entry.scheduledFor)
        val prefix = if (escalationCount > 1) "Reminder #$escalationCount" else "Starting soon"
        val ackIntent = buildActionBroadcast(entry.id, ScheduleActionReceiver.ACTION_ACKNOWLEDGE, 5)
        val snoozeIntent = buildActionBroadcast(entry.id, ScheduleActionReceiver.ACTION_SNOOZE, 6)
        val cantMakeItIntent = buildConflictActivityIntent(entry.id)

        val notification = NotificationCompat.Builder(context, HandledNotificationChannels.CHANNEL_FULL_ALARM)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("$prefix: ${entry.person} ($timeText)")
            .setContentText(entry.title)
            .setStyle(NotificationCompat.BigTextStyle().bigText(entry.title))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(false)
            .setOnlyAlertOnce(false)
            .addAction(0, "Acknowledge", ackIntent)
            .addAction(0, "Can't make it", cantMakeItIntent)
            .addAction(0, "Snooze 10m", snoozeIntent)
            .build()

        NotificationManagerCompat.from(context).notify(reminderNotificationId(entry.id), notification)
    }

    fun showConflictNotification(entry: ScheduledEntryEntity, summary: String) {
        if (!canPostNotifications()) return
        HandledNotificationChannels.ensureCreated(context)

        val conflictIntent = buildConflictActivityIntent(entry.id)
        val notification = NotificationCompat.Builder(context, HandledNotificationChannels.CHANNEL_CONFLICT)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Schedule conflict: ${entry.title}")
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(conflictIntent)
            .addAction(0, "Resolve conflict", conflictIntent)
            .build()

        NotificationManagerCompat.from(context).notify(conflictNotificationId(entry.id), notification)
    }

    fun cancelConflictNotification(entryId: Long) {
        NotificationManagerCompat.from(context).cancel(conflictNotificationId(entryId))
    }

    fun cancelProvisionalNotification(entryId: Long) {
        NotificationManagerCompat.from(context).cancel(provisionalNotificationId(entryId))
    }

    fun cancelReminderNotification(entryId: Long) {
        NotificationManagerCompat.from(context).cancel(reminderNotificationId(entryId))
    }

    private fun canPostNotifications(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }

    private fun buildActionBroadcast(entryId: Long, action: String, salt: Int): PendingIntent {
        val intent = Intent(context, ScheduleActionReceiver::class.java).apply {
            this.action = action
            putExtra(ReminderScheduler.EXTRA_ENTRY_ID, entryId)
        }
        val requestCode = ((entryId.toInt() and 0x0FFF) shl 4) + salt
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun buildEditActivityIntent(entryId: Long): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_EDIT_ENTRY_ID, entryId)
        }
        val requestCode = ((entryId.toInt() and 0x0FFF) shl 4) + 9
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun buildConfirmActivityIntent(entryId: Long): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_CONFIRM_PROVISIONAL_ENTRY_ID, entryId)
        }
        val requestCode = ((entryId.toInt() and 0x0FFF) shl 4) + 13
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun buildConflictActivityIntent(entryId: Long): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_CONFLICT_ENTRY_ID, entryId)
        }
        val requestCode = ((entryId.toInt() and 0x0FFF) shl 4) + 11
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        fun provisionalNotificationId(entryId: Long): Int = 10_000 + (entryId.toInt() and 0x3FFF)
        fun reminderNotificationId(entryId: Long): Int = 30_000 + (entryId.toInt() and 0x3FFF)
        fun conflictNotificationId(entryId: Long): Int = 50_000 + (entryId.toInt() and 0x3FFF)

        fun formatHumanTime(epochMillis: Long, zoneId: ZoneId = ZoneId.systemDefault()): String {
            val zdt = Instant.ofEpochMilli(epochMillis).atZone(zoneId)
            val today = LocalDate.now(zoneId)
            val timePart = DateTimeFormatter.ofPattern("h:mm a").format(zdt)
            return when (zdt.toLocalDate()) {
                today -> "today $timePart"
                today.plusDays(1) -> "tomorrow $timePart"
                else -> "${DateTimeFormatter.ofPattern("EEE MMM d").format(zdt)} $timePart"
            }
        }
    }
}
