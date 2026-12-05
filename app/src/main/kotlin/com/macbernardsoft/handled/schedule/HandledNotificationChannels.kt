package com.macbernardsoft.handled.schedule

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.net.Uri
import android.provider.Settings
import com.macbernardsoft.handled.R

object HandledNotificationChannels {
    const val CHANNEL_PROVISIONAL = "handled_confirmation_prompts_v2"
    private const val LEGACY_CHANNEL_PROVISIONAL_V1 = "handled_provisional_v1"
    const val CHANNEL_HEADS_UP = "handled_heads_up_v1"
    const val CHANNEL_FULL_ALARM = "handled_full_alarm_v1"
    const val CHANNEL_ACTIVITY_ALARMS = "handled_activity_alarms_v1"
    const val CHANNEL_BRIEFING = "handled_daily_briefing_v1"
    const val CHANNEL_CONFLICT = "handled_conflict_counselor_v1"
    private const val LEGACY_CHANNEL_LOCKSCREEN_TODAY_V1 = "handled_lockscreen_today_v1"
    private const val LEGACY_CHANNEL_LOCKSCREEN_TODAY_V2 = "handled_lockscreen_today_v2"
    const val CHANNEL_LOCKSCREEN_TODAY = "handled_lockscreen_today_v3"
    const val CHANNEL_WEEKLY_DIGEST = "handled_weekly_digest_v1"
    const val CHANNEL_MAIL_DIGEST = "handled_mail_needing_you_v1"
    const val CHANNEL_LISTENER_KEEPALIVE = "handled_listener_keepalive_v1"

    fun ensureCreated(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        // Remove legacy silent channels (Android 12/13+ demotes sound=null channels to importance=2 and hides them on lock screens).
        runCatching { manager.deleteNotificationChannel(LEGACY_CHANNEL_LOCKSCREEN_TODAY_V1) }
        runCatching { manager.deleteNotificationChannel(LEGACY_CHANNEL_LOCKSCREEN_TODAY_V2) }
        runCatching { manager.deleteNotificationChannel(LEGACY_CHANNEL_PROVISIONAL_V1) }

        val silentAudioUri = Uri.parse("android.resource://${context.packageName}/${R.raw.handled_silence}")
        val silentAudioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val channels = listOf(
            NotificationChannel(
                CHANNEL_PROVISIONAL,
                "Confirmation prompts",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Instant heads-up Yes / Change / Dismiss confirmation prompts over any app and on the lock screen."
                enableVibration(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
            NotificationChannel(
                CHANNEL_HEADS_UP,
                "Heads-up reminders (T-1h)",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Gentle one-hour heads-up before a scheduled commitment."
            },
            NotificationChannel(
                CHANNEL_FULL_ALARM,
                "Full alarms & escalations (T-15m)",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "High-priority reminders 15 minutes before and every 10 minutes until acknowledged."
                enableVibration(true)
            },
            NotificationChannel(
                CHANNEL_ACTIVITY_ALARMS,
                "Activity alarms",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Insistent alarm-grade pre-activity rings on the ALARM audio stream before scheduled commitments."
                val alarmAudioAttrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                setSound(Settings.System.DEFAULT_ALARM_ALERT_URI, alarmAudioAttrs)
                enableVibration(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setBypassDnd(true)
            },
            NotificationChannel(
                CHANNEL_BRIEFING,
                "Morning briefing (7 AM)",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Daily 7 AM summary of today's confirmed schedule."
            },
            NotificationChannel(
                CHANNEL_CONFLICT,
                "Schedule conflict advisor",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "AI-suggested resolution options when commitments overlap by 30 minutes or more."
            },
            NotificationChannel(
                CHANNEL_LOCKSCREEN_TODAY,
                "Today's plan (Lock screen)",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Persistent silent lock-screen overview of activities remaining today."
                setSound(silentAudioUri, silentAudioAttrs)
                enableVibration(false)
                enableLights(false)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
            NotificationChannel(
                CHANNEL_WEEKLY_DIGEST,
                "Sunday pending digest",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Weekly Sunday evening review of unanswered commitments, unsent drafts, and bill flags."
            },
            NotificationChannel(
                CHANNEL_MAIL_DIGEST,
                "Mail needing you",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Batched daily digest of unanswered and action-needed email threads awaiting your reply."
            },
            NotificationChannel(
                CHANNEL_LISTENER_KEEPALIVE,
                "Listener health alerts",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Silent alert (at most once per day) if Android revokes Handled's notification access."
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            },
        )
        manager.createNotificationChannels(channels)
    }
}
