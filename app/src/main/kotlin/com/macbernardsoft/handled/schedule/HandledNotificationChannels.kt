package com.macbernardsoft.handled.schedule

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context

object HandledNotificationChannels {
    const val CHANNEL_PROVISIONAL = "handled_provisional_v1"
    const val CHANNEL_HEADS_UP = "handled_heads_up_v1"
    const val CHANNEL_FULL_ALARM = "handled_full_alarm_v1"
    const val CHANNEL_BRIEFING = "handled_daily_briefing_v1"
    const val CHANNEL_CONFLICT = "handled_conflict_counselor_v1"
    private const val LEGACY_CHANNEL_LOCKSCREEN_TODAY_V1 = "handled_lockscreen_today_v1"
    const val CHANNEL_LOCKSCREEN_TODAY = "handled_lockscreen_today_v2"
    const val CHANNEL_WEEKLY_DIGEST = "handled_weekly_digest_v1"

    fun ensureCreated(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        // Remove v1 LOW-importance channel (Android 12/13+ hides IMPORTANCE_LOW notifications on lock screens).
        runCatching { manager.deleteNotificationChannel(LEGACY_CHANNEL_LOCKSCREEN_TODAY_V1) }
        val channels = listOf(
            NotificationChannel(
                CHANNEL_PROVISIONAL,
                "One-tap confirmations",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Quick Yes / Change / Dismiss questions for ambiguous commitments."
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
                setSound(null, null)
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
        )
        manager.createNotificationChannels(channels)
    }
}
