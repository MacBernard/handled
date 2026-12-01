package com.macbernardsoft.handled.comm

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.macbernardsoft.handled.data.ExtractionLogEntity
import com.macbernardsoft.handled.data.HandledDatabase

/**
 * Prompt G1: Intents-and-share-sheets-only outbound handoff.
 * Handled holds zero credentials and touches zero servers; the user always taps send.
 */
object OutboundIntentLauncher {
    fun buildIntent(
        context: Context,
        channel: DraftChannel,
        recipient: String,
        subject: String,
        body: String,
        sourcePackage: String?,
    ): Intent {
        val cleanRecipient = recipient.trim()
        val cleanSubject = subject.trim()
        val cleanBody = body.trim()

        return when (channel) {
            DraftChannel.EMAIL -> {
                val mailtoUri = Uri.parse("mailto:${Uri.encode(cleanRecipient)}")
                val emailIntent = Intent(Intent.ACTION_SENDTO, mailtoUri).apply {
                    putExtra(Intent.EXTRA_SUBJECT, cleanSubject)
                    putExtra(Intent.EXTRA_TEXT, cleanBody)
                }
                if (emailIntent.resolveActivity(context.packageManager) != null) {
                    emailIntent
                } else {
                    val shareFallback = Intent(Intent.ACTION_SEND).apply {
                        type = "message/rfc822"
                        if (cleanRecipient.isNotEmpty()) {
                            putExtra(Intent.EXTRA_EMAIL, arrayOf(cleanRecipient))
                        }
                        putExtra(Intent.EXTRA_SUBJECT, cleanSubject)
                        putExtra(Intent.EXTRA_TEXT, cleanBody)
                    }
                    Intent.createChooser(shareFallback, "Send email draft via")
                }
            }

            DraftChannel.SMS -> {
                val digits = cleanRecipient.filter { it.isDigit() || it == '+' }
                if (digits.length >= 6) {
                    Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(digits)}")).apply {
                        putExtra("sms_body", cleanBody)
                    }
                } else {
                    val smsGeneric = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")).apply {
                        putExtra("sms_body", cleanBody)
                    }
                    if (smsGeneric.resolveActivity(context.packageManager) != null) {
                        smsGeneric
                    } else {
                        shareTextChooser(cleanBody, "Send SMS draft via")
                    }
                }
            }

            DraftChannel.WHATSAPP -> {
                val targetPkg = if (sourcePackage == "com.whatsapp.w4b") "com.whatsapp.w4b" else "com.whatsapp"
                buildTargetedShareOrChooser(context, targetPkg, cleanBody, "Send WhatsApp draft via")
            }

            DraftChannel.REPLY -> {
                when (sourcePackage) {
                    "com.whatsapp",
                    "com.whatsapp.w4b",
                    "org.telegram.messenger",
                    "org.thoughtcrime.securesms",
                    "com.facebook.orca",
                    -> buildTargetedShareOrChooser(context, sourcePackage, cleanBody, "Send reply via")

                    "sms.inbox.observer",
                    "com.google.android.apps.messaging",
                    -> buildIntent(context, DraftChannel.SMS, cleanRecipient, cleanSubject, cleanBody, sourcePackage)

                    else -> shareTextChooser(cleanBody, "Send reply via")
                }
            }
        }
    }

    fun launch(
        context: Context,
        channel: DraftChannel,
        recipient: String,
        subject: String,
        body: String,
        sourcePackage: String?,
    ): Boolean {
        return runCatching {
            val intent = buildIntent(context, channel, recipient, subject, body, sourcePackage).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrElse {
            runCatching {
                val fallback = shareTextChooser(body.trim(), "Share draft via").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallback)
                true
            }.getOrDefault(false)
        }
    }

    private fun buildTargetedShareOrChooser(
        context: Context,
        targetPackage: String,
        body: String,
        chooserTitle: String,
    ): Intent {
        val targeted = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            `package` = targetPackage
            putExtra(Intent.EXTRA_TEXT, body)
        }
        return if (targeted.resolveActivity(context.packageManager) != null) {
            targeted
        } else {
            shareTextChooser(body, chooserTitle)
        }
    }

    private fun shareTextChooser(body: String, title: String): Intent {
        val share = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, body)
        }
        return Intent.createChooser(share, title)
    }
}

/**
 * Logs every draft confirmation outcome to `extraction_log` as
 * (activity_id, channel, recipient_hash, drafted_at, outcome in sent, edited, discarded).
 */
object DraftLogRecorder {
    suspend fun record(
        database: HandledDatabase,
        seed: OutboundDraftSeed,
        channel: DraftChannel,
        finalRecipient: String,
        finalBody: String,
        outcome: DraftOutcome,
        draftedAtMillis: Long = System.currentTimeMillis(),
    ) {
        val recipientHash = DraftComposer.hashRecipient(finalRecipient.ifBlank { seed.person })
        val outcomeConstant = when (outcome) {
            DraftOutcome.SENT -> ExtractionLogEntity.OUTCOME_DRAFT_SENT
            DraftOutcome.EDITED -> ExtractionLogEntity.OUTCOME_DRAFT_EDITED
            DraftOutcome.DISCARDED -> ExtractionLogEntity.OUTCOME_DRAFT_DISCARDED
        }
        database.extractionLogDao().insert(
            ExtractionLogEntity(
                signalId = null,
                packageName = seed.sourcePackage ?: "handled.comm.${channel.key}",
                sender = finalRecipient.ifBlank { seed.person.ifBlank { "Unspecified" } },
                inputText = finalBody.trim(),
                engineName = "communication-draft-v1",
                candidatePerson = finalRecipient.ifBlank { seed.person },
                candidateAction = seed.activityTitle,
                candidateDateTime = seed.startMillis,
                confidence = 1.0f,
                tier = "DRAFT",
                outcome = outcomeConstant,
                reasoning = "User ${outcome.key} ${channel.key} draft (recipient_hash=$recipientHash).",
                scheduledEntryId = seed.activityId,
                draftChannel = channel.key,
                recipientHash = recipientHash,
                draftedAt = draftedAtMillis,
                draftOutcome = outcome.key,
                createdAt = draftedAtMillis,
            ),
        )
    }
}
