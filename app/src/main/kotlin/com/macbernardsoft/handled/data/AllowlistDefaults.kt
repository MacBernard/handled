package com.macbernardsoft.handled.data

import android.content.Context
import android.provider.Telephony

object AllowlistDefaults {
    val staticPackages: List<AllowedPackageEntity> = listOf(
        AllowedPackageEntity("com.whatsapp", "WhatsApp", enabled = true),
        AllowedPackageEntity("com.whatsapp.w4b", "WhatsApp Business", enabled = true),
        AllowedPackageEntity("com.google.android.apps.messaging", "Google Messages", enabled = true),
        AllowedPackageEntity("org.telegram.messenger", "Telegram", enabled = true),
        AllowedPackageEntity("com.facebook.orca", "Messenger", enabled = true),
        AllowedPackageEntity("org.thoughtcrime.securesms", "Signal", enabled = true),
    )

    fun buildInitialList(context: Context): List<AllowedPackageEntity> {
        val list = staticPackages.toMutableList()
        val defaultSmsPkg = runCatching { Telephony.Sms.getDefaultSmsPackage(context) }.getOrNull()
        if (!defaultSmsPkg.isNullOrBlank()) {
            val existingIndex = list.indexOfFirst { it.packageName == defaultSmsPkg }
            if (existingIndex >= 0) {
                list[existingIndex] = list[existingIndex].copy(isDefaultSms = true)
            } else {
                val appLabel = runCatching {
                    val pm = context.packageManager
                    val appInfo = pm.getApplicationInfo(defaultSmsPkg, 0)
                    pm.getApplicationLabel(appInfo).toString()
                }.getOrDefault("SMS ($defaultSmsPkg)")
                list.add(
                    AllowedPackageEntity(
                        packageName = defaultSmsPkg,
                        label = appLabel,
                        enabled = true,
                        isDefaultSms = true,
                    ),
                )
            }
        }
        return list
    }
}
