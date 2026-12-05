package com.macbernardsoft.handled.data

import android.content.Context
import com.macbernardsoft.handled.extract.ExtractionConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class PreActivityAlertMode(
    val key: String,
    val label: String,
    val offsetsMinutes: List<Int>,
) {
    OFF("off", "Off", emptyList()),
    MIN_30("30m", "30 min", listOf(30)),
    MIN_15("15m", "15 min", listOf(15)),
    BOTH("both", "Both", listOf(30, 15));

    companion object {
        fun fromKey(key: String?): PreActivityAlertMode =
            entries.firstOrNull { it.key == key } ?: MIN_30
    }
}

enum class EmailDeadlineLeadMode(
    val key: String,
    val label: String,
    val offsetsMinutes: List<Int>,
) {
    MIN_15("15m", "15 min", listOf(15)),
    MIN_30("30m", "30 min", listOf(30)),
    MIN_60("60m", "1 hour", listOf(60)),
    BOTH_30_15("both", "Both (30m & 15m)", listOf(30, 15));

    companion object {
        fun fromKey(key: String?): EmailDeadlineLeadMode =
            entries.firstOrNull { it.key == key } ?: MIN_30
    }
}

data class HandledSettings(
    val provisionalThreshold: Float = ExtractionConfig.DEFAULT_PROVISIONAL_THRESHOLD,
    val autoConfirmThreshold: Float = ExtractionConfig.DEFAULT_AUTO_CONFIRM_THRESHOLD,
    val askBeforeScheduling: Boolean = true,
    val showLockScreenToday: Boolean = true,
    val smsIngestionEnabled: Boolean = false,
    val useOnDeviceModel: Boolean = false,
    val preActivityAlertMode: PreActivityAlertMode = PreActivityAlertMode.MIN_30,
    val emailDeadlineLeadMode: EmailDeadlineLeadMode = EmailDeadlineLeadMode.MIN_30,
    val emailDigestHour: Int = 18,
) {
    fun toExtractionConfig(): ExtractionConfig = ExtractionConfig(
        provisionalThreshold = provisionalThreshold,
        autoConfirmThreshold = autoConfirmThreshold,
        useOnDeviceModel = useOnDeviceModel,
    )
}

/**
 * Local app-private store for autonomy thresholds, silent-mode toggle, and extractor flag.
 */
class HandledSettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE,
    )

    private val _settings = MutableStateFlow(readCurrent())
    val settings: StateFlow<HandledSettings> = _settings.asStateFlow()

    fun current(): HandledSettings = readCurrent().also { _settings.value = it }

    fun setProvisionalThreshold(value: Float) {
        val current = readCurrent()
        val clamped = value.coerceIn(0.10f, (current.autoConfirmThreshold - 0.05f).coerceAtLeast(0.15f))
        prefs.edit().putFloat(KEY_PROVISIONAL_THRESHOLD, clamped).apply()
        _settings.value = readCurrent()
    }

    fun setAutoConfirmThreshold(value: Float) {
        val current = readCurrent()
        val clamped = value.coerceIn((current.provisionalThreshold + 0.05f).coerceAtMost(0.95f), 0.98f)
        prefs.edit().putFloat(KEY_AUTO_CONFIRM_THRESHOLD, clamped).apply()
        _settings.value = readCurrent()
    }

    fun setAskBeforeScheduling(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ASK_BEFORE_SCHEDULING, enabled).apply()
        _settings.value = readCurrent()
    }

    fun setShowLockScreenToday(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_LOCK_SCREEN_TODAY, enabled).apply()
        _settings.value = readCurrent()
    }

    fun setSmsIngestionEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SMS_INGESTION_ENABLED, enabled).apply()
        _settings.value = readCurrent()
    }

    fun setUseOnDeviceModel(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_USE_ON_DEVICE_MODEL, enabled).apply()
        _settings.value = readCurrent()
    }

    fun setPreActivityAlertMode(mode: PreActivityAlertMode) {
        prefs.edit().putString(KEY_PRE_ACTIVITY_ALERT_MODE, mode.key).apply()
        _settings.value = readCurrent()
    }

    fun setEmailDeadlineLeadMode(mode: EmailDeadlineLeadMode) {
        prefs.edit().putString(KEY_EMAIL_DEADLINE_LEAD_MODE, mode.key).apply()
        _settings.value = readCurrent()
    }

    fun setEmailDigestHour(hourOfDay: Int) {
        prefs.edit().putInt(KEY_EMAIL_DIGEST_HOUR, hourOfDay.coerceIn(0, 23)).apply()
        _settings.value = readCurrent()
    }

    private fun readCurrent(): HandledSettings = HandledSettings(
        provisionalThreshold = prefs.getFloat(
            KEY_PROVISIONAL_THRESHOLD,
            ExtractionConfig.DEFAULT_PROVISIONAL_THRESHOLD,
        ),
        autoConfirmThreshold = prefs.getFloat(
            KEY_AUTO_CONFIRM_THRESHOLD,
            ExtractionConfig.DEFAULT_AUTO_CONFIRM_THRESHOLD,
        ),
        askBeforeScheduling = prefs.getBoolean(KEY_ASK_BEFORE_SCHEDULING, true),
        showLockScreenToday = prefs.getBoolean(KEY_SHOW_LOCK_SCREEN_TODAY, true),
        smsIngestionEnabled = prefs.getBoolean(KEY_SMS_INGESTION_ENABLED, false),
        useOnDeviceModel = prefs.getBoolean(KEY_USE_ON_DEVICE_MODEL, false),
        preActivityAlertMode = PreActivityAlertMode.fromKey(
            prefs.getString(KEY_PRE_ACTIVITY_ALERT_MODE, PreActivityAlertMode.MIN_30.key),
        ),
        emailDeadlineLeadMode = EmailDeadlineLeadMode.fromKey(
            prefs.getString(KEY_EMAIL_DEADLINE_LEAD_MODE, EmailDeadlineLeadMode.MIN_30.key),
        ),
        emailDigestHour = prefs.getInt(KEY_EMAIL_DIGEST_HOUR, 18).coerceIn(0, 23),
    )

    companion object {
        private const val PREFS_NAME = "handled_settings_prefs"
        private const val KEY_PROVISIONAL_THRESHOLD = "provisional_threshold"
        private const val KEY_AUTO_CONFIRM_THRESHOLD = "auto_confirm_threshold"
        private const val KEY_ASK_BEFORE_SCHEDULING = "ask_before_scheduling"
        private const val KEY_SHOW_LOCK_SCREEN_TODAY = "show_lock_screen_today"
        private const val KEY_SMS_INGESTION_ENABLED = "sms_ingestion_enabled"
        private const val KEY_USE_ON_DEVICE_MODEL = "use_on_device_model"
        private const val KEY_PRE_ACTIVITY_ALERT_MODE = "pre_activity_alert_mode"
        private const val KEY_EMAIL_DEADLINE_LEAD_MODE = "email_deadline_lead_mode"
        private const val KEY_EMAIL_DIGEST_HOUR = "email_digest_hour"
    }
}
