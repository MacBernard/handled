package com.macbernardsoft.handled.signals

/**
 * Signal sources observed by Handled.
 * Step 04 implements HandledSignalListener (NotificationListenerService) in this package.
 */
enum class SignalSource {
    NOTIFICATION,
    CALENDAR,
    CALL_LOG,
    EMAIL,
}
