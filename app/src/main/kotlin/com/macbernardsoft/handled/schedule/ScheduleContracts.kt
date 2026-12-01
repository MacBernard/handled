package com.macbernardsoft.handled.schedule

/**
 * Lifecycle state for entries managed by the Handled scheduler.
 * Step 06 implements ScheduledEntry persistence and AlarmManager reminders in this package.
 */
enum class EntryStatus {
    CONFIRMED,
    PROVISIONAL,
    DISMISSED,
    DONE,
}
