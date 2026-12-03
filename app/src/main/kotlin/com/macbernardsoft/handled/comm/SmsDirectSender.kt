package com.macbernardsoft.handled.comm

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import com.macbernardsoft.handled.BuildConfig

data class SmsSendResult(
    val success: Boolean,
    val destinationNumber: String? = null,
    val errorMessage: String? = null,
)

/**
 * Prompt S3: Sideload-only true one-tap SMS sender.
 * Strictly gated behind `BuildConfig.ENABLE_SIDELOAD_SMS_INGESTION` (debug/sideload builds only)
 * AND runtime `Manifest.permission.SEND_SMS` AND an explicit user approval tap.
 * Never sends autonomously or in the background.
 */
object SmsDirectSender {
    const val RATIONALE_TITLE = "Send approved SMS in one tap"
    const val RATIONALE_BODY =
        "Handled can send an SMS directly after you review and tap OK — no switching apps. " +
            "Handled never sends any message automatically or in the background, and stays 100% offline."

    fun isSideloadSmsSupported(): Boolean = BuildConfig.ENABLE_SIDELOAD_SMS_INGESTION

    fun hasSendSmsPermission(context: Context): Boolean {
        if (!isSideloadSmsSupported()) return false
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.SEND_SMS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun resolveSmsDestination(
        context: Context,
        recipientOrSender: String?,
        senderKey: String? = null,
    ): PhoneResolutionResult {
        val contacts = SourceDeepLinkLauncher.loadDeviceContacts(context.applicationContext)
        return SourceDeepLinkResolver.resolvePhoneNumber(
            senderIdentifier = recipientOrSender,
            contacts = contacts,
            senderKey = senderKey,
        )
    }

    @Suppress("DEPRECATION")
    fun sendApprovedSms(
        context: Context,
        destinationNumber: String,
        approvedBody: String,
    ): SmsSendResult {
        if (!isSideloadSmsSupported()) {
            return SmsSendResult(false, errorMessage = "Direct SMS send is only enabled in sideload builds.")
        }
        if (!hasSendSmsPermission(context)) {
            return SmsSendResult(false, errorMessage = "SEND_SMS permission not granted.")
        }
        val cleanDest = destinationNumber.filter { it.isDigit() || it == '+' }
        val cleanBody = approvedBody.trim()
        if (cleanDest.count { it.isDigit() } < 7) {
            return SmsSendResult(false, errorMessage = "Invalid destination phone number.")
        }
        if (cleanBody.isEmpty()) {
            return SmsSendResult(false, errorMessage = "Message body is empty.")
        }

        return runCatching {
            val smsManager: SmsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(SmsManager::class.java) ?: SmsManager.getDefault()
            } else {
                SmsManager.getDefault()
            }
            val parts = smsManager.divideMessage(cleanBody)
            if (parts.size > 1) {
                smsManager.sendMultipartTextMessage(cleanDest, null, parts, null, null)
            } else {
                smsManager.sendTextMessage(cleanDest, null, cleanBody, null, null)
            }
            SmsSendResult(success = true, destinationNumber = cleanDest)
        }.getOrElse { err ->
            SmsSendResult(success = false, destinationNumber = cleanDest, errorMessage = err.message ?: "SMS send failed")
        }
    }
}
