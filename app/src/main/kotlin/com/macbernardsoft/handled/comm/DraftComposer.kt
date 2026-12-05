package com.macbernardsoft.handled.comm

import com.macbernardsoft.handled.schedule.HandledNotifier
import java.security.MessageDigest
import java.util.Locale

/**
 * Prompt G1: Communication module models and pure draft composer.
 * Handled drafts and stages outbound messages locally, never sending autonomously.
 */
enum class DraftChannel(val key: String, val label: String, val sendButtonLabel: String) {
    REPLY("reply", "Reply to sender", "Open app to send reply"),
    EMAIL("email", "Draft email", "Open email app to send"),
    SMS("sms", "Draft SMS", "Open SMS app to send"),
    WHATSAPP("whatsapp", "Draft WhatsApp", "Open WhatsApp to send"),
}

enum class DraftOutcome(val key: String) {
    SENT("sent"),
    HANDED_OFF("handed_off"),
    EDITED("edited"),
    DISCARDED("discarded"),
    USER_ABANDONED("user_abandoned"),
}

data class OutboundDraftSeed(
    val activityId: Long?,
    val activityTitle: String,
    val person: String,
    val startMillis: Long,
    val location: String? = null,
    val originalSignalText: String? = null,
    val sourcePackage: String? = null,
    val senderKey: String? = null,
    val defaultChannel: DraftChannel = DraftChannel.REPLY,
    val prefilledBodyOverride: String? = null,
)

data class ComposedDraft(
    val recipient: String,
    val subject: String,
    val body: String,
)

object DraftComposer {
    fun compose(seed: OutboundDraftSeed, channel: DraftChannel): ComposedDraft {
        val recipient = seed.person.trim().takeIf {
            it.isNotEmpty() && !it.equals("Self", ignoreCase = true) && !it.equals("Manual", ignoreCase = true)
        }.orEmpty()
        val timeText = HandledNotifier.formatHumanTime(seed.startMillis)
        val locationPart = seed.location?.trim()?.takeIf { it.isNotEmpty() }?.let { " at $it" }.orEmpty()
        val greeting = if (recipient.isNotEmpty()) "Hi $recipient," else "Hi,"
        val cleanTitle = seed.activityTitle.trim()

        val subject = "Re: $cleanTitle ($timeText)"

        val overrideBody = seed.prefilledBodyOverride?.trim()?.takeIf { it.isNotEmpty() }
        val body = overrideBody ?: when (channel) {
            DraftChannel.EMAIL -> buildString {
                appendLine(greeting)
                appendLine()
                appendLine("Following up on \"$cleanTitle\" scheduled for $timeText$locationPart.")
                if (!seed.originalSignalText.isNullOrBlank()) {
                    appendLine("Confirming I saw your note and have it on my schedule.")
                } else {
                    appendLine("Confirming we're still on track for this time.")
                }
                appendLine()
                append("Best regards")
            }

            DraftChannel.REPLY -> {
                if (!seed.originalSignalText.isNullOrBlank()) {
                    val salutation = if (recipient.isNotEmpty()) "Hi $recipient — " else ""
                    "${salutation}got your message. Confirming \"$cleanTitle\" for $timeText$locationPart."
                } else {
                    val salutation = if (recipient.isNotEmpty()) "Hi $recipient, " else ""
                    "${salutation}checking in on \"$cleanTitle\" for $timeText$locationPart. Still good on your end?"
                }
            }

            DraftChannel.SMS,
            DraftChannel.WHATSAPP,
            -> {
                val salutation = if (recipient.isNotEmpty()) "Hi $recipient, " else ""
                "${salutation}confirming \"$cleanTitle\" for $timeText$locationPart. Let me know if anything changes."
            }
        }

        return ComposedDraft(
            recipient = recipient,
            subject = subject,
            body = body,
        )
    }

    fun determineOutcome(
        initialSubject: String,
        finalSubject: String,
        initialBody: String,
        finalBody: String,
        handedOffToSystemIntent: Boolean,
    ): DraftOutcome {
        if (!handedOffToSystemIntent) return DraftOutcome.DISCARDED
        val bodyChanged = initialBody.trim() != finalBody.trim()
        val subjectChanged = initialSubject.trim() != finalSubject.trim()
        return if (bodyChanged || subjectChanged) DraftOutcome.EDITED else DraftOutcome.SENT
    }

    /**
     * Privacy-preserving SHA-256 prefix hash of the recipient for precision-loop logging.
     */
    fun hashRecipient(recipient: String): String {
        val normalized = recipient.trim().lowercase(Locale.US).ifEmpty { "unspecified" }
        val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }
}
