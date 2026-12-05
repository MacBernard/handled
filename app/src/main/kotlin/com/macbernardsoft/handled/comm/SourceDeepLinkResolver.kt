package com.macbernardsoft.handled.comm

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.macbernardsoft.handled.data.CalendarEventEntity
import com.macbernardsoft.handled.data.ScheduledEntryEntity
import java.net.URLEncoder
import java.util.Locale

data class ContactPhoneRecord(
    val displayName: String,
    val phoneNumber: String,
)

sealed interface PhoneResolutionResult {
    data class Resolved(val e164Digits: String, val rawNumber: String, val source: String) : PhoneResolutionResult
    data class Unresolved(val senderName: String) : PhoneResolutionResult
}

data class SourceDeepLinkSpec(
    val sourceKind: SourceKind,
    val appBadgeLabel: String,
    val appIconGlyph: String,
    val sourcePackage: String?,
    val senderIdentifier: String?,
    val sourceUri: String?,
    val calendarEventId: Long? = null,
    val senderKey: String? = null,
)

enum class SourceKind {
    WHATSAPP,
    SMS,
    TELEGRAM,
    MESSENGER,
    SIGNAL,
    EMAIL,
    CALENDAR,
    MANUAL,
    OTHER,
}

/**
 * Prompt S2 + W1: Pure, JVM-testable phone number resolution fallback chain and deep-link URL builder.
 * Resolution order:
 * 1) Direct stored phone number in `senderIdentifier` (`stored_number`)
 * 2) Captured notification Person `senderKey` (e.g. `2348012345678@s.whatsapp.net` or `s:+2348012345678`) (`sender_key`)
 * 3) Exact display-name lookup in contacts (`contact_exact`)
 * 4) Normalized & token-level display-name lookup in contacts (`contact_normalized`)
 * 5) Unresolved
 */
object SourceDeepLinkResolver {
    const val CONTACTS_PERMISSION_RATIONALE =
        "Handled matches message senders to your contacts to open the right chat."

    private const val MIN_MATCH_TOKEN_LENGTH = 3

    fun buildUnresolvedWhatsAppHint(senderName: String): String {
        val clean = senderName.trim().ifEmpty { "this contact" }
        return "Opened WhatsApp. Save $clean in contacts with their number and Handled will open the chat directly next time."
    }

    fun resolvePhoneNumber(
        senderIdentifier: String?,
        contacts: List<ContactPhoneRecord>,
        defaultCountryDialCode: String = "234",
        senderKey: String? = null,
    ): PhoneResolutionResult {
        val raw = senderIdentifier?.trim().orEmpty()

        // 1. Direct stored phone number in senderIdentifier
        if (raw.isNotEmpty()) {
            extractDirectPhone(raw)?.let { direct ->
                val e164 = normalizeToWaDigits(direct, defaultCountryDialCode)
                if (e164.length >= 7) {
                    return PhoneResolutionResult.Resolved(e164, direct, "stored_number")
                }
            }
        }

        // 2. Prompt W1: Captured sender Person.getKey() (WhatsApp JID or `s:` / `s.` prefixed phone)
        extractPhoneFromSenderKey(senderKey)?.let { fromKey ->
            val e164 = normalizeToWaDigits(fromKey, defaultCountryDialCode)
            if (e164.length >= 7) {
                return PhoneResolutionResult.Resolved(e164, fromKey, "sender_key")
            }
        }

        if (raw.isEmpty()) return PhoneResolutionResult.Unresolved("Unknown")

        // 3. Exact display-name match (case-insensitive)
        contacts.firstOrNull { it.displayName.trim().equals(raw, ignoreCase = true) }?.let { exact ->
            val e164 = normalizeToWaDigits(exact.phoneNumber, defaultCountryDialCode)
            if (e164.length >= 7) {
                return PhoneResolutionResult.Resolved(e164, exact.phoneNumber, "contact_exact")
            }
        }

        // 4. Prompt W1: Normalized + token-level display-name match (never matches tokens < 3 letters)
        val normSender = normalizeName(raw)
        if (normSender.isNotEmpty()) {
            contacts.firstOrNull { contact ->
                matchesNormalizedOrTokens(normSender, normalizeName(contact.displayName))
            }?.let { fuzzy ->
                val e164 = normalizeToWaDigits(fuzzy.phoneNumber, defaultCountryDialCode)
                if (e164.length >= 7) {
                    return PhoneResolutionResult.Resolved(e164, fuzzy.phoneNumber, "contact_normalized")
                }
            }
        }

        return PhoneResolutionResult.Unresolved(raw)
    }

    internal fun extractPhoneFromSenderKey(senderKey: String?): String? {
        val rawKey = senderKey?.trim().orEmpty()
        if (rawKey.isEmpty()) return null
        // Strip everything after '@' (e.g. `2348012345678@s.whatsapp.net` -> `2348012345678`)
        var stripped = rawKey.substringBefore('@').trim()
        // Strip leading 's.' or 's:' marker (e.g. `s:+2348012345678` -> `+2348012345678`)
        if (stripped.startsWith("s:", ignoreCase = true) || stripped.startsWith("s.", ignoreCase = true)) {
            stripped = stripped.substring(2).trim()
        }
        return extractDirectPhone(stripped)
    }

    internal fun matchesNormalizedOrTokens(normSender: String, normContact: String): Boolean {
        if (normSender.isEmpty() || normContact.isEmpty()) return false
        val allSenderTokens = normSender.split(' ').filter { it.isNotEmpty() }
        val allContactTokens = normContact.split(' ').filter { it.isNotEmpty() }
        if (allSenderTokens.isEmpty() || allContactTokens.isEmpty()) return false

        val eligibleContactTokens = allContactTokens.filter { it.length >= MIN_MATCH_TOKEN_LENGTH }
        if (eligibleContactTokens.isEmpty()) return false

        // Single-token sender: must be >= 3 chars and exact- or prefix-match one contact token (>= 3 chars)
        if (allSenderTokens.size == 1) {
            val single = allSenderTokens[0]
            if (single.length < MIN_MATCH_TOKEN_LENGTH) return false
            return eligibleContactTokens.any { contactTok ->
                contactTok == single || contactTok.startsWith(single)
            }
        }

        // Multi-token sender: every eligible sender token (>= 3 chars) must appear among contact tokens
        val eligibleSenderTokens = allSenderTokens.filter { it.length >= MIN_MATCH_TOKEN_LENGTH }
        if (eligibleSenderTokens.isEmpty()) return false
        val contactTokenSet = eligibleContactTokens.toSet()
        return eligibleSenderTokens.all { it in contactTokenSet }
    }

    fun classifySource(
        sourcePackage: String?,
        isCalendar: Boolean = false,
        isManual: Boolean = false,
    ): SourceKind = when {
        isCalendar || sourcePackage.equals("calendar", ignoreCase = true) -> SourceKind.CALENDAR
        sourcePackage == "com.whatsapp" || sourcePackage == "com.whatsapp.w4b" -> SourceKind.WHATSAPP
        sourcePackage == "com.google.android.apps.messaging" ||
            sourcePackage == "sms.inbox.observer" ||
            sourcePackage == "sms.sent.observer" ||
            sourcePackage.equals("sms", ignoreCase = true) -> SourceKind.SMS
        sourcePackage == "org.telegram.messenger" || sourcePackage == "com.telegram.android" -> SourceKind.TELEGRAM
        sourcePackage == "com.facebook.orca" -> SourceKind.MESSENGER
        sourcePackage == "org.thoughtcrime.securesms" -> SourceKind.SIGNAL
        sourcePackage == "email.gmail" ||
            sourcePackage == "email.outlook" ||
            sourcePackage == "email.imap" ||
            sourcePackage.equals("email", ignoreCase = true) ||
            sourcePackage == "com.google.android.gm" ||
            sourcePackage == "com.microsoft.office.outlook" -> SourceKind.EMAIL
        isManual || sourcePackage.equals("manual", ignoreCase = true) -> SourceKind.MANUAL
        else -> SourceKind.OTHER
    }

    fun buildSpec(
        entry: ScheduledEntryEntity?,
        calendarEvent: CalendarEventEntity?,
        fallbackPackage: String? = null,
        senderKey: String? = null,
    ): SourceDeepLinkSpec {
        val pkg = entry?.sourcePackage ?: fallbackPackage ?: if (calendarEvent != null) "calendar" else "manual"
        val kind = classifySource(
            sourcePackage = pkg,
            isCalendar = entry == null && calendarEvent != null,
            isManual = entry?.isManualCapture == true && fallbackPackage == null,
        )
        val (glyph, label) = when (kind) {
            SourceKind.WHATSAPP -> "💬" to if (pkg == "com.whatsapp.w4b") "WA Business" else "WhatsApp"
            SourceKind.SMS -> "✉" to "SMS"
            SourceKind.TELEGRAM -> "✈" to "Telegram"
            SourceKind.MESSENGER -> "⚡" to "Messenger"
            SourceKind.SIGNAL -> "🔒" to "Signal"
            SourceKind.EMAIL -> "✉" to when (pkg) {
                "email.gmail", "com.google.android.gm" -> "Gmail"
                "email.outlook", "com.microsoft.office.outlook" -> "Outlook"
                else -> "Email"
            }
            SourceKind.CALENDAR -> "📅" to "Calendar"
            SourceKind.MANUAL -> "✎" to "Manual"
            SourceKind.OTHER -> "↗" to (pkg.substringAfterLast('.').ifBlank { "Source" })
        }
        return SourceDeepLinkSpec(
            sourceKind = kind,
            appBadgeLabel = label,
            appIconGlyph = glyph,
            sourcePackage = pkg,
            senderIdentifier = entry?.senderIdentifier ?: entry?.person,
            sourceUri = entry?.sourceUri,
            calendarEventId = calendarEvent?.calendarEventId,
            senderKey = entry?.senderKey ?: senderKey,
        )
    }

    fun buildWhatsAppUri(e164Digits: String, approvedDraftText: String? = null): String {
        val base = "https://wa.me/$e164Digits"
        val draft = approvedDraftText?.trim().orEmpty()
        return if (draft.isNotEmpty()) {
            "$base?text=${URLEncoder.encode(draft, "UTF-8")}"
        } else {
            base
        }
    }

    fun buildSmsUri(rawNumber: String?, approvedDraftText: String? = null): String {
        val numberPart = rawNumber?.filter { it.isDigit() || it == '+' }.orEmpty()
        val base = "sms:$numberPart"
        val draft = approvedDraftText?.trim().orEmpty()
        return if (draft.isNotEmpty()) {
            "$base?body=${URLEncoder.encode(draft, "UTF-8")}"
        } else {
            base
        }
    }

    fun extractTelegramUsername(senderIdentifier: String?): String? {
        val raw = senderIdentifier?.trim().orEmpty()
        if (raw.startsWith("@") && raw.length >= 4 && !raw.contains(' ')) {
            return raw.removePrefix("@").filter { it.isLetterOrDigit() || it == '_' }
        }
        return null
    }

    fun normalizeToWaDigits(rawPhone: String, defaultCountryDialCode: String = "234"): String {
        val trimmed = rawPhone.trim()
        val hasPlus = trimmed.startsWith("+")
        val digits = trimmed.filter { it.isDigit() }
        if (digits.isEmpty()) return ""
        return when {
            hasPlus -> digits
            digits.startsWith("00") && digits.length > 4 -> digits.removePrefix("00")
            digits.startsWith("0") && digits.length in 10..11 -> defaultCountryDialCode + digits.removePrefix("0")
            else -> digits
        }
    }

    private fun extractDirectPhone(raw: String): String? {
        val candidate = raw.filter { it.isDigit() || it == '+' }
        val digitCount = candidate.count { it.isDigit() }
        return if (digitCount in 7..15) candidate else null
    }

    internal fun normalizeName(raw: String): String =
        raw.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
}

/**
 * Prompt S2 + W1: Launches the exact source app/chat/event for any activity card.
 * Never injects unapproved text — `approvedDraftText` is only supplied after explicit S3 user approval.
 */
object SourceDeepLinkLauncher {
    fun hasContactsPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context.applicationContext,
            Manifest.permission.READ_CONTACTS,
        ) == PackageManager.PERMISSION_GRANTED

    fun loadDeviceContacts(context: Context): List<ContactPhoneRecord> {
        if (!hasContactsPermission(context)) return emptyList()

        val result = mutableListOf<ContactPhoneRecord>()
        runCatching {
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
            )
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                null,
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty().trim() else ""
                    val num = if (numIdx >= 0) cursor.getString(numIdx).orEmpty().trim() else ""
                    if (name.isNotEmpty() && num.isNotEmpty()) {
                        result += ContactPhoneRecord(name, num)
                    }
                }
            }
        }
        return result
    }

    fun openSource(
        context: Context,
        spec: SourceDeepLinkSpec,
        approvedDraftText: String? = null,
    ): Boolean {
        val appCtx = context.applicationContext
        val contacts = if (spec.sourceKind == SourceKind.WHATSAPP || spec.sourceKind == SourceKind.SMS) {
            loadDeviceContacts(appCtx)
        } else {
            emptyList()
        }

        return when (spec.sourceKind) {
            SourceKind.CALENDAR -> openCalendarEvent(appCtx, spec.calendarEventId, spec.sourceUri)
            SourceKind.SMS -> openSmsThread(appCtx, spec.senderIdentifier, spec.senderKey, contacts, approvedDraftText)
            SourceKind.WHATSAPP -> openWhatsAppChat(appCtx, spec.sourcePackage, spec.senderIdentifier, spec.senderKey, contacts, approvedDraftText)
            SourceKind.TELEGRAM -> openTelegramChat(appCtx, spec.sourcePackage, spec.senderIdentifier, approvedDraftText)
            SourceKind.EMAIL -> openEmailThread(appCtx, spec.sourcePackage, spec.senderIdentifier, spec.sourceUri, approvedDraftText)
            SourceKind.MESSENGER, SourceKind.SIGNAL, SourceKind.OTHER ->
                openGenericMessagingApp(appCtx, spec.sourcePackage, approvedDraftText)
            SourceKind.MANUAL -> false
        }
    }

    private fun openCalendarEvent(context: Context, eventId: Long?, sourceUri: String?): Boolean {
        val uri = when {
            eventId != null && eventId > 0L -> ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
            !sourceUri.isNullOrBlank() -> Uri.parse(sourceUri)
            else -> CalendarContract.CONTENT_URI.buildUpon().appendPath("time").build()
        }
        return startSafe(context, Intent(Intent.ACTION_VIEW, uri))
    }

    private fun openSmsThread(
        context: Context,
        senderIdentifier: String?,
        senderKey: String?,
        contacts: List<ContactPhoneRecord>,
        approvedDraftText: String?,
    ): Boolean {
        val resolved = SourceDeepLinkResolver.resolvePhoneNumber(
            senderIdentifier = senderIdentifier,
            contacts = contacts,
            senderKey = senderKey,
        )
        val rawNum = (resolved as? PhoneResolutionResult.Resolved)?.rawNumber
        val smsUri = SourceDeepLinkResolver.buildSmsUri(rawNum, approvedDraftText)
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse(smsUri)).apply {
            if (!approvedDraftText.isNullOrBlank()) {
                putExtra("sms_body", approvedDraftText.trim())
            }
        }
        if (startSafe(context, intent)) return true
        val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(smsUri))
        return startSafe(context, viewIntent)
    }

    private fun openWhatsAppChat(
        context: Context,
        sourcePackage: String?,
        senderIdentifier: String?,
        senderKey: String?,
        contacts: List<ContactPhoneRecord>,
        approvedDraftText: String?,
    ): Boolean {
        val targetPkg = if (sourcePackage == "com.whatsapp.w4b") "com.whatsapp.w4b" else "com.whatsapp"
        val resolved = SourceDeepLinkResolver.resolvePhoneNumber(
            senderIdentifier = senderIdentifier,
            contacts = contacts,
            senderKey = senderKey,
        )

        return when (resolved) {
            is PhoneResolutionResult.Resolved -> {
                val waUrl = SourceDeepLinkResolver.buildWhatsAppUri(resolved.e164Digits, approvedDraftText)
                val targeted = Intent(Intent.ACTION_VIEW, Uri.parse(waUrl)).apply {
                    `package` = targetPkg
                }
                if (startSafe(context, targeted)) {
                    true
                } else {
                    startSafe(context, Intent(Intent.ACTION_VIEW, Uri.parse(waUrl)))
                }
            }
            is PhoneResolutionResult.Unresolved -> {
                Toast.makeText(
                    context,
                    SourceDeepLinkResolver.buildUnresolvedWhatsAppHint(resolved.senderName),
                    Toast.LENGTH_LONG,
                ).show()
                if (!approvedDraftText.isNullOrBlank()) {
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        `package` = targetPkg
                        putExtra(Intent.EXTRA_TEXT, approvedDraftText.trim())
                    }
                    if (startSafe(context, share)) return true
                }
                val launch = context.packageManager.getLaunchIntentForPackage(targetPkg)
                if (launch != null) {
                    startSafe(context, launch)
                } else {
                    false
                }
            }
        }
    }

    private fun openTelegramChat(
        context: Context,
        sourcePackage: String?,
        senderIdentifier: String?,
        approvedDraftText: String?,
    ): Boolean {
        val targetPkg = sourcePackage?.takeIf { it == "org.telegram.messenger" || it == "com.telegram.android" }
            ?: "org.telegram.messenger"
        val username = SourceDeepLinkResolver.extractTelegramUsername(senderIdentifier)
        if (username != null) {
            val tgUri = if (!approvedDraftText.isNullOrBlank()) {
                "tg://resolve?domain=$username&text=${URLEncoder.encode(approvedDraftText.trim(), "UTF-8")}"
            } else {
                "tg://resolve?domain=$username"
            }
            if (startSafe(context, Intent(Intent.ACTION_VIEW, Uri.parse(tgUri)))) return true
        }
        if (!approvedDraftText.isNullOrBlank()) {
            val share = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                `package` = targetPkg
                putExtra(Intent.EXTRA_TEXT, approvedDraftText.trim())
            }
            if (startSafe(context, share)) return true
        }
        val launch = context.packageManager.getLaunchIntentForPackage(targetPkg)
        return launch != null && startSafe(context, launch)
    }

    fun openEmailMessage(
        context: Context,
        provider: String?,
        fromAddress: String,
        subject: String,
        providerMessageUri: String?,
    ): Boolean {
        val pkg = when (provider?.uppercase(Locale.US)) {
            "GMAIL" -> "email.gmail"
            "OUTLOOK" -> "email.outlook"
            else -> "email.imap"
        }
        return openEmailThread(
            context = context.applicationContext,
            sourcePackage = pkg,
            senderIdentifier = fromAddress,
            sourceUri = providerMessageUri,
            approvedDraftText = null,
            subjectHint = subject,
        )
    }

    private fun openEmailThread(
        context: Context,
        sourcePackage: String?,
        senderIdentifier: String?,
        sourceUri: String?,
        approvedDraftText: String?,
        subjectHint: String? = null,
    ): Boolean {
        val cleanEmail = senderIdentifier?.trim().orEmpty()
        val draft = approvedDraftText?.trim().orEmpty()
        if (draft.isNotEmpty()) {
            val mailto = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${Uri.encode(cleanEmail)}")).apply {
                if (!subjectHint.isNullOrBlank()) putExtra(Intent.EXTRA_SUBJECT, "Re: $subjectHint")
                putExtra(Intent.EXTRA_TEXT, draft)
            }
            if (startSafe(context, mailto)) return true
        }

        // Prompt E4: Provider-specific email deep links (Gmail, Outlook, IMAP mailto chooser)
        when (sourcePackage) {
            "email.gmail", "com.google.android.gm" -> {
                if (!sourceUri.isNullOrBlank()) {
                    val gmUriIntent = Intent(Intent.ACTION_VIEW, Uri.parse(sourceUri)).apply {
                        `package` = "com.google.android.gm"
                    }
                    if (startSafe(context, gmUriIntent)) return true
                }
                if (startSafe(context, Intent(Intent.ACTION_VIEW, Uri.parse("googlemail://")))) return true
                val gmLaunch = context.packageManager.getLaunchIntentForPackage("com.google.android.gm")
                if (gmLaunch != null && startSafe(context, gmLaunch)) return true
            }
            "email.outlook", "com.microsoft.office.outlook" -> {
                if (!sourceUri.isNullOrBlank()) {
                    val outlookUri = Intent(Intent.ACTION_VIEW, Uri.parse(sourceUri)).apply {
                        `package` = "com.microsoft.office.outlook"
                    }
                    if (startSafe(context, outlookUri)) return true
                }
                if (startSafe(context, Intent(Intent.ACTION_VIEW, Uri.parse("ms-outlook://")))) return true
                val outlookLaunch = context.packageManager.getLaunchIntentForPackage("com.microsoft.office.outlook")
                if (outlookLaunch != null && startSafe(context, outlookLaunch)) return true
            }
        }

        val mailtoIntent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${Uri.encode(cleanEmail)}")).apply {
            if (!subjectHint.isNullOrBlank()) putExtra(Intent.EXTRA_SUBJECT, "Re: $subjectHint")
        }
        return startSafe(context, Intent.createChooser(mailtoIntent, "Open email"))
    }

    private fun openGenericMessagingApp(
        context: Context,
        sourcePackage: String?,
        approvedDraftText: String?,
    ): Boolean {
        if (!approvedDraftText.isNullOrBlank()) {
            val share = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                if (!sourcePackage.isNullOrBlank()) `package` = sourcePackage
                putExtra(Intent.EXTRA_TEXT, approvedDraftText.trim())
            }
            if (startSafe(context, share)) return true
            return startSafe(context, Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, approvedDraftText.trim())
            }, "Send approved message via"))
        }
        val pkg = sourcePackage ?: return false
        val launch = context.packageManager.getLaunchIntentForPackage(pkg)
        return launch != null && startSafe(context, launch)
    }

    private fun startSafe(context: Context, intent: Intent): Boolean {
        return runCatching {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
