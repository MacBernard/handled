package com.macbernardsoft.handled.signals

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListenerKeepAlivePolicyTest {
    @Test
    fun doesNotAlertWhenListenerIsEnabled() {
        assertFalse(
            ListenerKeepAlivePolicy.shouldPostUnboundAlert(
                isListenerEnabled = true,
                lastAlertedAtMillis = 0L,
                nowMillis = 1_796_300_000_000L,
            ),
        )
    }

    @Test
    fun alertsOnceWhenUnboundAndRateLimitsToOncePer24Hours() {
        val t0 = 1_796_300_000_000L
        assertTrue(
            ListenerKeepAlivePolicy.shouldPostUnboundAlert(
                isListenerEnabled = false,
                lastAlertedAtMillis = 0L,
                nowMillis = t0,
            ),
        )
        // 6 hours later: must NOT nag again
        assertFalse(
            ListenerKeepAlivePolicy.shouldPostUnboundAlert(
                isListenerEnabled = false,
                lastAlertedAtMillis = t0,
                nowMillis = t0 + (6L * 60L * 60L * 1000L),
            ),
        )
        // 24 hours later: allowed to alert once more
        assertTrue(
            ListenerKeepAlivePolicy.shouldPostUnboundAlert(
                isListenerEnabled = false,
                lastAlertedAtMillis = t0,
                nowMillis = t0 + ListenerKeepAlivePolicy.MIN_NAG_INTERVAL_MS,
            ),
        )
    }
}
