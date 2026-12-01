package com.macbernardsoft.handled.data

import android.content.Context
import com.macbernardsoft.handled.extract.ExtractionConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class HandledSettings(
    val provisionalThreshold: Float = ExtractionConfig.DEFAULT_PROVISIONAL_THRESHOLD,
    val autoConfirmThreshold: Float = ExtractionConfig.DEFAULT_AUTO_CONFIRM_THRESHOLD,
    val askBeforeScheduling: Boolean = true,
    val showLockScreenToday: Boolean = true,
    val smsIngestionEnabled: Boolean = false,
    val useOnDeviceModel: Boolean = false,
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
    )

    companion object {
        private const val PREFS_NAME = "handled_settings_prefs"
        private const val KEY_PROVISIONAL_THRESHOLD = "provisional_threshold"
        private const val KEY_AUTO_CONFIRM_THRESHOLD = "auto_confirm_threshold"
        private const val KEY_ASK_BEFORE_SCHEDULING = "ask_before_scheduling"
        private const val KEY_SHOW_LOCK_SCREEN_TODAY = "show_lock_screen_today"
        private const val KEY_SMS_INGESTION_ENABLED = "sms_ingestion_enabled"
        private const val KEY_USE_ON_DEVICE_MODEL = "use_on_device_model"
    }
}
