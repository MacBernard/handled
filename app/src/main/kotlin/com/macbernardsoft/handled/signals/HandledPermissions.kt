package com.macbernardsoft.handled.signals

import android.Manifest
import android.app.AlarmManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.macbernardsoft.handled.BuildConfig

/**
 * Verbatim privacy promise displayed on the final onboarding screen.
 */
const val PRIVACY_PROMISE_VERBATIM: String =
    "All processing happens on this device. Nothing is uploaded. No account is required."

/**
 * Ordered permissions requested during onboarding and audited on the diagnostics screen.
 * Order is strictly: POST_NOTIFICATIONS, notification listener access, READ_CALL_LOG,
 * READ_CALENDAR, and exact-alarm permission (SCHEDULE_EXACT_ALARM).
 */
enum class HandledPermission(
    val title: String,
    val oneSentenceReason: String,
    val degradedImpact: String,
    val runtimePermission: String?,
) {
    POST_NOTIFICATIONS(
        title = "Post notifications",
        oneSentenceReason =
            "Handled posts reminders, one-tap confirmation questions, and your morning briefing as notifications.",
        degradedImpact = "Reminders, one-tap prompts, and morning briefings cannot be displayed.",
        runtimePermission = Manifest.permission.POST_NOTIFICATIONS,
    ),
    NOTIFICATION_LISTENER(
        title = "Notification access",
        oneSentenceReason =
            "Handled reads incoming message notifications from apps you allow so it can spot commitments without you typing.",
        degradedImpact = "Incoming messages from WhatsApp, SMS, Telegram, and Messenger will not be captured.",
        runtimePermission = null,
    ),
    READ_CALL_LOG(
        title = "Call log access",
        oneSentenceReason =
            "Handled reads recent call entries so missed calls and promised follow-ups can be tracked automatically.",
        degradedImpact = "Recent and missed call signals will be skipped.",
        runtimePermission = Manifest.permission.READ_CALL_LOG,
    ),
    READ_CALENDAR(
        title = "Calendar access",
        oneSentenceReason =
            "Handled shows your day in one place; your calendar events are read on-device only.",
        degradedImpact = "Existing calendar events will not be merged into your day or conflict checks.",
        runtimePermission = Manifest.permission.READ_CALENDAR,
    ),
    SCHEDULE_EXACT_ALARM(
        title = "Exact alarms",
        oneSentenceReason =
            "Handled uses exact alarms so your T-1h heads-up and T-15m full reminders fire on time.",
        degradedImpact = "Reminders fall back to inexact scheduling and may be delayed by battery optimization.",
        runtimePermission = null,
    );

    companion object {
        val onboardingOrder: List<HandledPermission> = listOf(
            POST_NOTIFICATIONS,
            NOTIFICATION_LISTENER,
            READ_CALL_LOG,
            READ_CALENDAR,
            SCHEDULE_EXACT_ALARM,
        )
    }
}

enum class PermissionGrantState {
    GRANTED,
    SKIPPED,
    DENIED_OR_MISSING,
    INEXACT_FALLBACK,
}

enum class ExactAlarmMode {
    EXACT,
    ANDROID_14_INEXACT_FALLBACK,
    INEXACT_FALLBACK,
}

data class PermissionDiagnostic(
    val permission: HandledPermission,
    val state: PermissionGrantState,
    val detail: String,
) {
    val isGranted: Boolean
        get() = state == PermissionGrantState.GRANTED
}

data class PermissionsSnapshot(
    val diagnostics: List<PermissionDiagnostic>,
    val exactAlarmMode: ExactAlarmMode,
) {
    val missingCount: Int
        get() = diagnostics.count { !it.isGranted }

    val isDegraded: Boolean
        get() = missingCount > 0

    fun diagnosticFor(permission: HandledPermission): PermissionDiagnostic =
        diagnostics.first { it.permission == permission }
}

/**
 * Pure, JVM-testable permission helpers.
 */
object PermissionPolicy {
    fun isNotificationListenerEnabledInString(
        enabledListeners: String?,
        packageName: String,
        listenerClassName: String,
    ): Boolean {
        if (enabledListeners.isNullOrBlank()) return false
        val expectedFull = "$packageName/$listenerClassName"
        val shortClass = if (listenerClassName.startsWith(packageName)) {
            listenerClassName.removePrefix(packageName)
        } else {
            listenerClassName
        }
        val expectedShort = "$packageName/$shortClass"

        return enabledListeners
            .split(':')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .any { entry ->
                entry == expectedFull ||
                    entry == expectedShort ||
                    entry.startsWith("$packageName/") && entry.endsWith(shortClass)
            }
    }

    fun resolveExactAlarmMode(
        sdkInt: Int,
        canScheduleExactAlarms: Boolean,
    ): ExactAlarmMode {
        if (sdkInt < Build.VERSION_CODES.S || canScheduleExactAlarms) {
            return ExactAlarmMode.EXACT
        }
        return if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ExactAlarmMode.ANDROID_14_INEXACT_FALLBACK
        } else {
            ExactAlarmMode.INEXACT_FALLBACK
        }
    }

    fun evaluateSnapshot(
        grantMap: Map<HandledPermission, Boolean>,
        skipped: Set<HandledPermission>,
        sdkInt: Int,
    ): PermissionsSnapshot {
        val exactGranted = grantMap[HandledPermission.SCHEDULE_EXACT_ALARM] == true
        val exactMode = resolveExactAlarmMode(sdkInt = sdkInt, canScheduleExactAlarms = exactGranted)

        val items = HandledPermission.onboardingOrder.map { permission ->
            val granted = grantMap[permission] == true
            val wasSkipped = permission in skipped
            val state = when {
                granted -> PermissionGrantState.GRANTED
                permission == HandledPermission.SCHEDULE_EXACT_ALARM &&
                    exactMode != ExactAlarmMode.EXACT -> PermissionGrantState.INEXACT_FALLBACK
                wasSkipped -> PermissionGrantState.SKIPPED
                else -> PermissionGrantState.DENIED_OR_MISSING
            }
            val detail = when (state) {
                PermissionGrantState.GRANTED -> "Active"
                PermissionGrantState.INEXACT_FALLBACK ->
                    if (exactMode == ExactAlarmMode.ANDROID_14_INEXACT_FALLBACK) {
                        "Android 14+ fallback active: reminders use inexact alarms until granted."
                    } else {
                        "Fallback active: reminders use inexact alarms until granted."
                    }
                PermissionGrantState.SKIPPED -> "Skipped during setup — ${permission.degradedImpact}"
                PermissionGrantState.DENIED_OR_MISSING -> "Not granted — ${permission.degradedImpact}"
            }
            PermissionDiagnostic(
                permission = permission,
                state = state,
                detail = detail,
            )
        }

        return PermissionsSnapshot(
            diagnostics = items,
            exactAlarmMode = exactMode,
        )
    }
}

/**
 * Android system permission checker and settings-intent launcher.
 */
object HandledPermissionInspector {
    fun inspect(
        context: Context,
        skippedPermissions: Set<HandledPermission>,
    ): PermissionsSnapshot {
        val grantMap = mapOf(
            HandledPermission.POST_NOTIFICATIONS to isPostNotificationsGranted(context),
            HandledPermission.NOTIFICATION_LISTENER to isNotificationListenerEnabled(context),
            HandledPermission.READ_CALL_LOG to isRuntimePermissionGranted(context, Manifest.permission.READ_CALL_LOG),
            HandledPermission.READ_CALENDAR to isRuntimePermissionGranted(context, Manifest.permission.READ_CALENDAR),
            HandledPermission.SCHEDULE_EXACT_ALARM to canScheduleExactAlarms(context),
        )
        return PermissionPolicy.evaluateSnapshot(
            grantMap = grantMap,
            skipped = skippedPermissions,
            sdkInt = Build.VERSION.SDK_INT,
        )
    }

    fun isPostNotificationsGranted(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            isRuntimePermissionGranted(context, Manifest.permission.POST_NOTIFICATIONS)
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }

    fun isNotificationListenerEnabled(context: Context): Boolean {
        val flat = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners",
        )
        val component = ComponentName(context, HandledSignalListener::class.java)
        if (PermissionPolicy.isNotificationListenerEnabledInString(
                enabledListeners = flat,
                packageName = context.packageName,
                listenerClassName = component.className,
            )
        ) {
            return true
        }
        return NotificationManagerCompat.getEnabledListenerPackages(context)
            .contains(context.packageName)
    }

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return false
        return alarmManager.canScheduleExactAlarms()
    }

    fun isRuntimePermissionGranted(context: Context, permission: String): Boolean {
        return ContextCompat.checkSelfPermission(context, permission) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun buildNotificationListenerSettingsIntent(): Intent =
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun buildExactAlarmSettingsIntent(context: Context): Intent {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val exactIntent = Intent(
                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                Uri.parse("package:${context.packageName}"),
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (exactIntent.resolveActivity(context.packageManager) != null) {
                return exactIntent
            }
        }
        return buildAppDetailsSettingsIntent(context)
    }

    fun isBatteryOptimizationExempt(context: Context): Boolean {
        val pm = context.getSystemService(PowerManager::class.java) ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun buildBatteryExemptionIntent(context: Context): Intent {
        if (BuildConfig.ALLOW_DIRECT_BATTERY_EXEMPTION_PROMPT) {
            val direct = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:${context.packageName}"),
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (direct.resolveActivity(context.packageManager) != null) {
                return direct
            }
        }
        val settingsList = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return if (settingsList.resolveActivity(context.packageManager) != null) {
            settingsList
        } else {
            buildAppDetailsSettingsIntent(context)
        }
    }

    fun buildAppDetailsSettingsIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}"),
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
}
