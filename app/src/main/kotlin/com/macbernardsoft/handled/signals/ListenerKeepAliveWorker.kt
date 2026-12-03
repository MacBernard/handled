package com.macbernardsoft.handled.signals

import android.Manifest
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.macbernardsoft.handled.R
import com.macbernardsoft.handled.schedule.HandledNotificationChannels
import java.util.concurrent.TimeUnit

/**
 * Pure rate-limit & keep-alive decision helper (Prompt R2).
 * Never nags more than once per 24 hours if the notification listener was unbound/revoked.
 */
object ListenerKeepAlivePolicy {
    const val MIN_NAG_INTERVAL_MS: Long = 24L * 60L * 60L * 1000L

    fun shouldPostUnboundAlert(
        isListenerEnabled: Boolean,
        lastAlertedAtMillis: Long,
        nowMillis: Long,
    ): Boolean {
        if (isListenerEnabled) return false
        if (lastAlertedAtMillis <= 0L) return true
        return (nowMillis - lastAlertedAtMillis) >= MIN_NAG_INTERVAL_MS
    }
}

/**
 * Prompt R2: Periodic 15-minute WorkManager job + boot check that ensures Handled's
 * NotificationListenerService stays bound and alerts the user silently (at most once/day)
 * with a one-tap deep link if Android or an OEM battery manager revoked it.
 */
class ListenerKeepAliveWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val enabledPackages = NotificationManagerCompat.getEnabledListenerPackages(ctx)
        val isBoundEnabled = ctx.packageName in enabledPackages

        if (isBoundEnabled) {
            // Gently ask Android to rebind the listener if an OEM battery manager killed the service process.
            runCatching {
                NotificationListenerService.requestRebind(
                    ComponentName(ctx, HandledSignalListener::class.java),
                )
            }
            NotificationManagerCompat.from(ctx).cancel(NOTIFICATION_ID)
            return Result.success()
        }

        val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastAlerted = prefs.getLong(KEY_LAST_ALERTED_AT, 0L)
        val now = System.currentTimeMillis()
        if (!ListenerKeepAlivePolicy.shouldPostUnboundAlert(false, lastAlerted, now)) {
            return Result.success()
        }

        if (canPostNotifications(ctx)) {
            postSilentReenableNotification(ctx)
            prefs.edit().putLong(KEY_LAST_ALERTED_AT, now).apply()
        }
        return Result.success()
    }

    private fun postSilentReenableNotification(context: Context) {
        HandledNotificationChannels.ensureCreated(context)
        val settingsIntent = HandledPermissionInspector.buildNotificationListenerSettingsIntent()
        val pi = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            settingsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(
            context,
            HandledNotificationChannels.CHANNEL_LISTENER_KEEPALIVE,
        )
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("Handled paused watching messages")
            .setContentText("Notification access was turned off by the system. Tap to re-enable.")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .addAction(0, "Re-enable access", pi)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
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

    companion object {
        const val NOTIFICATION_ID = 76_001
        private const val PREFS_NAME = "handled_listener_keepalive"
        private const val KEY_LAST_ALERTED_AT = "last_unbound_alert_at"
    }
}

object ListenerKeepAliveScheduler {
    private const val UNIQUE_PERIODIC_WORK = "handled_listener_keepalive_15m"

    fun scheduleEvery15Minutes(context: Context) {
        val request = PeriodicWorkRequestBuilder<ListenerKeepAliveWorker>(15, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            UNIQUE_PERIODIC_WORK,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    fun checkNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<ListenerKeepAliveWorker>().build()
        WorkManager.getInstance(context.applicationContext).enqueue(request)
    }
}
