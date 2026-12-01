package com.macbernardsoft.handled.schedule

enum class ReminderStage {
    HEADS_UP,
    FULL_ALARM,
    REESCALATE,
    SNOOZE,
}

data class ReminderSchedulePlan(
    val headsUpAtMillis: Long?,
    val fullAlarmAtMillis: Long,
)

/**
 * Pure JVM-testable timing rules for Handled's escalating reminders:
 * - Heads-up at T-1h
 * - Full alarm at T-15m
 * - Re-escalate every 10 minutes until acknowledged
 * - Snooze shifts next alarm by 10 minutes
 */
object ReminderPlan {
    const val HEADS_UP_LEAD_MS = 60L * 60L * 1000L
    const val FULL_ALARM_LEAD_MS = 15L * 60L * 1000L
    const val REESCALATION_INTERVAL_MS = 10L * 60L * 1000L
    const val SNOOZE_DURATION_MS = 10L * 60L * 1000L
    const val MAX_ESCALATIONS = 12

    fun computeInitialPlan(
        scheduledForMillis: Long,
        nowMillis: Long,
    ): ReminderSchedulePlan {
        val rawHeadsUp = scheduledForMillis - HEADS_UP_LEAD_MS
        val rawFullAlarm = scheduledForMillis - FULL_ALARM_LEAD_MS

        val headsUpAt = if (rawHeadsUp > nowMillis) rawHeadsUp else null
        val fullAlarmAt = maxOf(rawFullAlarm, nowMillis + 5_000L)

        return ReminderSchedulePlan(
            headsUpAtMillis = headsUpAt,
            fullAlarmAtMillis = fullAlarmAt,
        )
    }

    fun nextReescalationMillis(fromMillis: Long): Long = fromMillis + REESCALATION_INTERVAL_MS

    fun nextSnoozeMillis(fromMillis: Long): Long = fromMillis + SNOOZE_DURATION_MS
}
