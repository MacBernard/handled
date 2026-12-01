package com.macbernardsoft.handled.signals

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * NotificationListenerService registration stub for Step 03 so Android's
 * Notification Access settings lists Handled and onboarding can verify access.
 *
 * Full signal capture, allowlist filtering, and SQLCipher persistence are implemented in Step 04.
 */
class HandledSignalListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        // Step 04 wires allowlist filtering and encrypted Room capture here.
    }
}
