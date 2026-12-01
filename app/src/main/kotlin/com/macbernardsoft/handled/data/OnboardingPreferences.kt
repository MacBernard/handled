package com.macbernardsoft.handled.data

import android.content.Context
import com.macbernardsoft.handled.signals.HandledPermission

/**
 * Local app-private persistence for onboarding completion and skipped-permission markers.
 */
class OnboardingPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE,
    )

    fun isOnboardingCompleted(): Boolean =
        prefs.getBoolean(KEY_ONBOARDING_COMPLETED, false)

    fun setOnboardingCompleted(completed: Boolean) {
        prefs.edit().putBoolean(KEY_ONBOARDING_COMPLETED, completed).apply()
    }

    fun getSkippedPermissions(): Set<HandledPermission> {
        val raw = prefs.getStringSet(KEY_SKIPPED_PERMISSIONS, emptySet()).orEmpty()
        return raw.mapNotNull { name ->
            runCatching { HandledPermission.valueOf(name) }.getOrNull()
        }.toSet()
    }

    fun markSkipped(permission: HandledPermission) {
        val updated = getSkippedPermissions().map { it.name }.toMutableSet()
        updated.add(permission.name)
        prefs.edit().putStringSet(KEY_SKIPPED_PERMISSIONS, updated).apply()
    }

    fun clearSkipped(permission: HandledPermission) {
        val updated = getSkippedPermissions().map { it.name }.toMutableSet()
        updated.remove(permission.name)
        prefs.edit().putStringSet(KEY_SKIPPED_PERMISSIONS, updated).apply()
    }

    companion object {
        private const val PREFS_NAME = "handled_onboarding_prefs"
        private const val KEY_ONBOARDING_COMPLETED = "onboarding_completed"
        private const val KEY_SKIPPED_PERMISSIONS = "skipped_permissions"
    }
}
