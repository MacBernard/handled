package com.macbernardsoft.handled.schedule

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context

object HandledNotificationChannels {
    const val CHANNEL_PROVISIONAL = "handled_provisional_v1"
    const val CHANNEL_HEADS_UP = "handled_heads_up_v1"
    const val CHANNEL_FULL_ALARM = "handled_full_alarm_v1"
    const val CHANNEL_BRIEFING = "handled_daily_briefing_v1"

    fun ensureCreated(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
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
        )
        manager.createNotificationChannels(channels)
    }
}
