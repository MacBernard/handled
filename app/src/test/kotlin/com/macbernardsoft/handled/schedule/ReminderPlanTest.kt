package com.macbernardsoft.handled.schedule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderPlanTest {

    @Test
    fun entryFarInFuture_schedulesHeadsUpAtMinus1hAndFullAlarmAtMinus15m() {
        val now = 1_700_000_000_000L
        val eventTime = now + (3L * 60L * 60L * 1000L) // +3h
        val plan = ReminderPlan.computeInitialPlan(eventTime, now)

        assertNotNull(plan.headsUpAtMillis)
        assertEquals(eventTime - ReminderPlan.HEADS_UP_LEAD_MS, plan.headsUpAtMillis)
        assertEquals(eventTime - ReminderPlan.FULL_ALARM_LEAD_MS, plan.fullAlarmAtMillis)
    }

    @Test
    fun entryWithinOneHour_skipsHeadsUpAndSchedulesFullAlarm() {
        val now = 1_700_000_000_000L
        val eventTime = now + (30L * 60L * 1000L) // +30m
        val plan = ReminderPlan.computeInitialPlan(eventTime, now)

        assertNull(plan.headsUpAtMillis)
        assertEquals(eventTime - ReminderPlan.FULL_ALARM_LEAD_MS, plan.fullAlarmAtMillis)
    }

    @Test
    fun entryWithin15Minutes_schedulesImmediateAlarm() {
        val now = 1_700_000_000_000L
        val eventTime = now + (5L * 60L * 1000L) // +5m
        val plan = ReminderPlan.computeInitialPlan(eventTime, now)

        assertNull(plan.headsUpAtMillis)
        assertTrue(plan.fullAlarmAtMillis >= now + 5_000L)
    }

    @Test
    fun reescalationAndSnoozeAreTenMinutes() {
        val now = 1_700_000_000_000L
        assertEquals(now + 10L * 60L * 1000L, ReminderPlan.nextReescalationMillis(now))
        assertEquals(now + 10L * 60L * 1000L, ReminderPlan.nextSnoozeMillis(now))
    }
}
