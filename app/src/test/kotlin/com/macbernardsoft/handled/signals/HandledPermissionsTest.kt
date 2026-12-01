package com.macbernardsoft.handled.signals

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HandledPermissionsTest {

    @Test
    fun onboardingOrder_matchesSpecExactly() {
        assertEquals(
            listOf(
                HandledPermission.POST_NOTIFICATIONS,
                HandledPermission.NOTIFICATION_LISTENER,
                HandledPermission.READ_CALL_LOG,
                HandledPermission.READ_CALENDAR,
                HandledPermission.SCHEDULE_EXACT_ALARM,
            ),
            HandledPermission.onboardingOrder,
        )
    }

    @Test
    fun privacyPromise_matchesVerbatimSpec() {
        assertEquals(
            "All processing happens on this device. Nothing is uploaded. No account is required.",
            PRIVACY_PROMISE_VERBATIM,
        )
    }

    @Test
    fun everyPermission_explainsReasonInOneSentence() {
        HandledPermission.onboardingOrder.forEach { permission ->
            val sentenceEndings = permission.oneSentenceReason.count { it == '.' }
            assertEquals("Expected one sentence for ${permission.name}", 1, sentenceEndings)
        }
    }

    @Test
    fun notificationListenerCheck_matchesFullAndShortComponentNames() {
        val pkg = "com.macbernardsoft.handled"
        val fullClass = "com.macbernardsoft.handled.signals.HandledSignalListener"

        assertTrue(
            PermissionPolicy.isNotificationListenerEnabledInString(
                enabledListeners = "com.other.app/.Listener:$pkg/$fullClass",
                packageName = pkg,
                listenerClassName = fullClass,
            ),
        )
        assertTrue(
            PermissionPolicy.isNotificationListenerEnabledInString(
                enabledListeners = "$pkg/.signals.HandledSignalListener",
                packageName = pkg,
                listenerClassName = fullClass,
            ),
        )
        assertFalse(
            PermissionPolicy.isNotificationListenerEnabledInString(
                enabledListeners = "com.other.app/.Listener",
                packageName = pkg,
                listenerClassName = fullClass,
            ),
        )
        assertFalse(
            PermissionPolicy.isNotificationListenerEnabledInString(
                enabledListeners = null,
                packageName = pkg,
                listenerClassName = fullClass,
            ),
        )
    }

    @Test
    fun exactAlarmMode_usesAndroid14FallbackWhenDeniedOnApi34Plus() {
        assertEquals(
            ExactAlarmMode.EXACT,
            PermissionPolicy.resolveExactAlarmMode(sdkInt = 30, canScheduleExactAlarms = false),
        )
        assertEquals(
            ExactAlarmMode.EXACT,
            PermissionPolicy.resolveExactAlarmMode(sdkInt = 35, canScheduleExactAlarms = true),
        )
        assertEquals(
            ExactAlarmMode.INEXACT_FALLBACK,
            PermissionPolicy.resolveExactAlarmMode(sdkInt = 33, canScheduleExactAlarms = false),
        )
        assertEquals(
            ExactAlarmMode.ANDROID_14_INEXACT_FALLBACK,
            PermissionPolicy.resolveExactAlarmMode(sdkInt = 34, canScheduleExactAlarms = false),
        )
        assertEquals(
            ExactAlarmMode.ANDROID_14_INEXACT_FALLBACK,
            PermissionPolicy.resolveExactAlarmMode(sdkInt = 35, canScheduleExactAlarms = false),
        )
    }

    @Test
    fun snapshot_marksDegradedWhenAnyPermissionSkippedOrMissing() {
        val allGranted = HandledPermission.onboardingOrder.associateWith { true }
        val healthy = PermissionPolicy.evaluateSnapshot(
            grantMap = allGranted,
            skipped = emptySet(),
            sdkInt = 35,
        )
        assertFalse(healthy.isDegraded)
        assertEquals(0, healthy.missingCount)

        val partial = allGranted.toMutableMap().apply {
            this[HandledPermission.READ_CALL_LOG] = false
            this[HandledPermission.SCHEDULE_EXACT_ALARM] = false
        }
        val degraded = PermissionPolicy.evaluateSnapshot(
            grantMap = partial,
            skipped = setOf(HandledPermission.READ_CALL_LOG),
            sdkInt = 35,
        )
        assertTrue(degraded.isDegraded)
        assertEquals(2, degraded.missingCount)
        assertEquals(
            PermissionGrantState.SKIPPED,
            degraded.diagnosticFor(HandledPermission.READ_CALL_LOG).state,
        )
        assertEquals(
            PermissionGrantState.INEXACT_FALLBACK,
            degraded.diagnosticFor(HandledPermission.SCHEDULE_EXACT_ALARM).state,
        )
        assertEquals(ExactAlarmMode.ANDROID_14_INEXACT_FALLBACK, degraded.exactAlarmMode)
    }
}
