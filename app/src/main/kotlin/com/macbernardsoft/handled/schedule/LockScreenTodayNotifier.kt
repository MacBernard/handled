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
import com.macbernardsoft.handled.data.HandledSettingsStore
import com.macbernardsoft.handled.data.ScheduleSurfaceRepository

/**
 * Prompt F3 Layer 1:
 * Persistent, silent, low-priority, expandable lock-screen notification titled "Today's plan"
 * listing every activity left today.
 *
 * Privacy rule: shows activity title, time, and optional location ONLY — never raw message
 * excerpts, signal content, or extra contact names. Can only be dismissed from Settings.
 */
object LockScreenTodayNotifier {
    const val NOTIFICATION_ID = 75_001

    suspend fun refresh(context: Context) {
        val appContext = context.applicationContext
        val enabled = HandledSettingsStore(appContext).current().showLockScreenToday
        if (!enabled || !canPostNotifications(appContext)) {
            NotificationManagerCompat.from(appContext).cancel(NOTIFICATION_ID)
            return
        }

        HandledNotificationChannels.ensureCreated(appContext)
        val items = ScheduleSurfaceRepository.from(appContext).getRemainingTodayItems(maxItems = 12)

        val openAppIntent = PendingIntent.getActivity(
            appContext,
            NOTIFICATION_ID,
            Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val lines = if (items.isEmpty()) {
            listOf("Clear for the rest of today")
        } else {
            items.map { ScheduleSurfaceRepository.formatLockScreenLine(it) }
        }

        val inboxStyle = NotificationCompat.InboxStyle()
            .setBigContentTitle("Today's plan")
        lines.take(8).forEach { inboxStyle.addLine(it) }
        if (lines.size > 8) {
            inboxStyle.setSummaryText("+${lines.size - 8} more today")
        }

        val notification = NotificationCompat.Builder(
            appContext,
            HandledNotificationChannels.CHANNEL_LOCKSCREEN_TODAY,
        )
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("Today's plan")
            .setContentText(
                if (items.isEmpty()) {
                    "Clear for the rest of today"
                } else {
                    "${items.size} left · ${lines.first()}"
                },
            )
            .setStyle(inboxStyle)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setDefaults(0)
            .setSound(null)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setContentIntent(openAppIntent)
            .build()

        NotificationManagerCompat.from(appContext).notify(NOTIFICATION_ID, notification)
    }

    fun dismiss(context: Context) {
        NotificationManagerCompat.from(context.applicationContext).cancel(NOTIFICATION_ID)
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
