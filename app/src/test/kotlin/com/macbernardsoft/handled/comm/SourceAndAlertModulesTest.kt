package com.macbernardsoft.handled.comm

import com.macbernardsoft.handled.data.ExtractionLogEntity
import com.macbernardsoft.handled.data.ExtractionLogExporter
import com.macbernardsoft.handled.data.PreActivityAlertMode
import com.macbernardsoft.handled.data.ScheduledEntryEntity
import com.macbernardsoft.handled.records.WeeklyDigestAnalyzer
import com.macbernardsoft.handled.schedule.PreActivityAlarmPlanner
import com.macbernardsoft.handled.signals.ConversationMessageInput
import com.macbernardsoft.handled.signals.NotificationFilter
import com.macbernardsoft.handled.signals.RawNotificationInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM unit tests covering Prompts S2 (source deep links & phone fallback chain),
 * S3 (one-tap approved send & Records weekly digest accounting), and
 * S1 (alarm-grade pre-activity trigger planning).
 */
class SourceAndAlertModulesTest {

    @Test
    fun s2PhoneResolutionFollowsStoredThenExactThenNormalizedThenUnresolved() {
        val contacts = listOf(
            ContactPhoneRecord(displayName = "Emeka Okafor", phoneNumber = "0803 123 4567"),
            ContactPhoneRecord(displayName = "Dr. Tunde (Clinic) 🏥", phoneNumber = "+234 809 555 1212"),
        )

        // 1. Direct stored phone number (local Nigerian -> 234 E.164 digits)
        val direct = SourceDeepLinkResolver.resolvePhoneNumber("0801 222 3333", contacts)
        assertTrue(direct is PhoneResolutionResult.Resolved)
        val directRes = direct as PhoneResolutionResult.Resolved
        assertEquals("2348012223333", directRes.e164Digits)
        assertEquals("stored_number", directRes.source)

        // 2. Exact contact name match (case-insensitive)
        val exact = SourceDeepLinkResolver.resolvePhoneNumber("emeka okafor", contacts)
        assertTrue(exact is PhoneResolutionResult.Resolved)
        val exactRes = exact as PhoneResolutionResult.Resolved
        assertEquals("2348031234567", exactRes.e164Digits)
        assertEquals("contact_exact", exactRes.source)

        // 3. Normalized contact name match (punctuation/emoji stripped)
        val fuzzy = SourceDeepLinkResolver.resolvePhoneNumber("Dr Tunde", contacts)
        assertTrue(fuzzy is PhoneResolutionResult.Resolved)
        val fuzzyRes = fuzzy as PhoneResolutionResult.Resolved
        assertEquals("2348095551212", fuzzyRes.e164Digits)
        assertEquals("contact_normalized", fuzzyRes.source)

        // 4. Unresolved sender name + W1 neutral hint copy
        val missing = SourceDeepLinkResolver.resolvePhoneNumber("Oga Heman", contacts)
        assertTrue(missing is PhoneResolutionResult.Unresolved)
        assertEquals("Oga Heman", (missing as PhoneResolutionResult.Unresolved).senderName)
        assertEquals(
            "Opened WhatsApp. Save Oga Heman in contacts with their number and Handled will open the chat directly next time.",
            SourceDeepLinkResolver.buildUnresolvedWhatsAppHint("Oga Heman"),
        )
    }

    @Test
    fun w1SenderKeyExtractsJidAndPrefixedPhoneFormats() {
        // WhatsApp JID format (`2348012345678@s.whatsapp.net`)
        val jidRes = SourceDeepLinkResolver.resolvePhoneNumber(
            senderIdentifier = "Oga Heman",
            contacts = emptyList(),
            senderKey = "2348012345678@s.whatsapp.net",
        )
        assertTrue(jidRes is PhoneResolutionResult.Resolved)
        jidRes as PhoneResolutionResult.Resolved
        assertEquals("2348012345678", jidRes.e164Digits)
        assertEquals("sender_key", jidRes.source)

        // `s:` prefixed E.164 format (`s:+2348091112222`)
        val sColonRes = SourceDeepLinkResolver.resolvePhoneNumber(
            senderIdentifier = "Oga Heman",
            contacts = emptyList(),
            senderKey = "s:+2348091112222",
        )
        assertTrue(sColonRes is PhoneResolutionResult.Resolved)
        sColonRes as PhoneResolutionResult.Resolved
        assertEquals("2348091112222", sColonRes.e164Digits)
        assertEquals("sender_key", sColonRes.source)

        // `s.` prefixed local Nigerian format (`s.08035556666`)
        val sDotRes = SourceDeepLinkResolver.resolvePhoneNumber(
            senderIdentifier = "Oga Heman",
            contacts = emptyList(),
            senderKey = "s.08035556666",
        )
        assertTrue(sDotRes is PhoneResolutionResult.Resolved)
        sDotRes as PhoneResolutionResult.Resolved
        assertEquals("2348035556666", sDotRes.e164Digits)
        assertEquals("sender_key", sDotRes.source)
    }

    @Test
    fun w1TokenMatchingRulesRespectAllTokensSinglePrefixAndThreeLetterMinimum() {
        val contacts = listOf(
            ContactPhoneRecord(displayName = "Heman Oga (Lagos)", phoneNumber = "+2348021110000"),
            ContactPhoneRecord(displayName = "Alexander Obi", phoneNumber = "08039998888"),
            ContactPhoneRecord(displayName = "Jo", phoneNumber = "08051112222"),
        )

        // Reordered multi-token match ("Oga Heman" -> "Heman Oga (Lagos)")
        val reordered = SourceDeepLinkResolver.resolvePhoneNumber("Oga Heman", contacts)
        assertTrue(reordered is PhoneResolutionResult.Resolved)
        assertEquals("2348021110000", (reordered as PhoneResolutionResult.Resolved).e164Digits)
        assertEquals("contact_normalized", reordered.source)

        // Single-token 3+ letter prefix match ("Hem" -> "Heman Oga (Lagos)")
        val prefix = SourceDeepLinkResolver.resolvePhoneNumber("Hem", contacts)
        assertTrue(prefix is PhoneResolutionResult.Resolved)
        assertEquals("2348021110000", (prefix as PhoneResolutionResult.Resolved).e164Digits)

        // Single-token shorter than 3 letters ("Al" vs "Alexander Obi") must NOT match
        val shortToken = SourceDeepLinkResolver.resolvePhoneNumber("Al", contacts)
        assertTrue(shortToken is PhoneResolutionResult.Unresolved)

        // Punctuated 2-letter sender ("Jo!") must NOT match via normalized fallback
        val shortNormalized = SourceDeepLinkResolver.resolvePhoneNumber("Jo!", contacts)
        assertTrue(shortNormalized is PhoneResolutionResult.Unresolved)

        // Partial multi-token mismatch ("Oga Emeka" vs "Heman Oga (Lagos)") must NOT match
        val partialMismatch = SourceDeepLinkResolver.resolvePhoneNumber("Oga Emeka", contacts)
        assertTrue(partialMismatch is PhoneResolutionResult.Unresolved)
    }

    @Test
    fun w1WhatsAppSignalWithJidSenderKeyResolvesToDirectWaMeUrl() {
        val raw = RawNotificationInput(
            packageName = "com.whatsapp",
            postTime = 1_800_000_000_000L,
            isOngoing = false,
            isForegroundService = false,
            isNoClear = false,
            isGroupSummary = false,
            hasProgress = false,
            isMedia = false,
            isSilent = false,
            title = "Oga Heman",
            conversationTitle = null,
            messagingPersonName = "Oga Heman",
            messagingPersonKey = "2348012345678@s.whatsapp.net",
            latestMessageSender = "Oga Heman",
            latestMessageSenderKey = "2348012345678@s.whatsapp.net",
            latestMessageText = "Let's meet Saturday at 4pm",
            messagingMessages = listOf(
                ConversationMessageInput(
                    sender = "Oga Heman",
                    text = "Let's meet Saturday at 4pm",
                    timestamp = 1_800_000_000_000L,
                    isSelf = false,
                    senderKey = "2348012345678@s.whatsapp.net",
                ),
            ),
            bigText = null,
            text = null,
            textLines = emptyList(),
            isGroupConversation = false,
        )

        val parsed = NotificationFilter.filterAndParse(raw, setOf("com.whatsapp"))!!
        assertEquals("2348012345678@s.whatsapp.net", parsed.senderKey)

        val entry = ScheduledEntryEntity(
            id = 42L,
            title = "Meet Oga Heman",
            person = parsed.sender,
            scheduledFor = 1_800_100_000_000L,
            sourceSignalId = 7L,
            status = ScheduledEntryEntity.STATUS_CONFIRMED,
            createdAt = 1_800_000_000_000L,
            sourcePackage = parsed.packageName,
            senderIdentifier = parsed.sender,
            senderKey = parsed.senderKey,
        )
        val spec = SourceDeepLinkResolver.buildSpec(entry = entry, calendarEvent = null)
        assertEquals("2348012345678@s.whatsapp.net", spec.senderKey)

        val resolved = SourceDeepLinkResolver.resolvePhoneNumber(
            senderIdentifier = spec.senderIdentifier,
            contacts = emptyList(),
            senderKey = spec.senderKey,
        ) as PhoneResolutionResult.Resolved
        assertEquals("sender_key", resolved.source)
        assertEquals("https://wa.me/2348012345678", SourceDeepLinkResolver.buildWhatsAppUri(resolved.e164Digits))
    }

    @Test
    fun s2UrlBuildersOmitDraftByDefaultAndEncodeApprovedDraftWhenPresent() {
        assertEquals(
            "https://wa.me/2348031234567",
            SourceDeepLinkResolver.buildWhatsAppUri("2348031234567", approvedDraftText = null),
        )
        val waWithDraft = SourceDeepLinkResolver.buildWhatsAppUri("2348031234567", approvedDraftText = "See you at 5pm")
        assertTrue(waWithDraft.startsWith("https://wa.me/2348031234567?text="))
        assertTrue(waWithDraft.contains("See+you+at+5pm"))

        assertEquals(
            "sms:+2348031234567",
            SourceDeepLinkResolver.buildSmsUri("+234 803 123 4567", approvedDraftText = null),
        )
        val smsWithDraft = SourceDeepLinkResolver.buildSmsUri("+2348031234567", approvedDraftText = "On my way")
        assertTrue(smsWithDraft.startsWith("sms:+2348031234567?body="))

        assertEquals("benedict_dev", SourceDeepLinkResolver.extractTelegramUsername("@benedict_dev"))
        assertNull(SourceDeepLinkResolver.extractTelegramUsername("Benedict"))
    }

    @Test
    fun s3WeeklyDigestCountsHandedOffDraftsOnlyUntilSubsequentSentExists() {
        val now = 1_800_000_000_000L
        val handedOffUnconfirmed = ExtractionLogEntity(
            id = 1L,
            signalId = null,
            packageName = "com.whatsapp",
            sender = "Ada",
            inputText = "On my way",
            engineName = "communication-draft-v1",
            candidatePerson = "Ada",
            candidateAction = "Board review",
            candidateDateTime = now + 3_600_000L,
            confidence = 1f,
            tier = "DRAFT",
            outcome = ExtractionLogEntity.OUTCOME_DRAFT_HANDED_OFF,
            reasoning = "Handed off",
            scheduledEntryId = 101L,
            draftChannel = "whatsapp",
            recipientHash = "hash_ada",
            draftedAt = now - 60_000L,
            draftOutcome = "handed_off",
            createdAt = now - 60_000L,
        )
        val handedOffThenSent = handedOffUnconfirmed.copy(
            id = 2L,
            sender = "Emeka",
            candidatePerson = "Emeka",
            candidateAction = "Client call",
            scheduledEntryId = 202L,
            recipientHash = "hash_emeka",
            createdAt = now - 120_000L,
        )
        val confirmedSent = handedOffThenSent.copy(
            id = 3L,
            outcome = ExtractionLogEntity.OUTCOME_DRAFT_SENT,
            draftOutcome = "sent",
            createdAt = now - 30_000L,
        )
        val abandoned = handedOffUnconfirmed.copy(
            id = 4L,
            sender = "Chidi",
            candidatePerson = "Chidi",
            candidateAction = "Lunch",
            scheduledEntryId = 303L,
            recipientHash = "hash_chidi",
            outcome = ExtractionLogEntity.OUTCOME_DRAFT_ABANDONED,
            draftOutcome = "user_abandoned",
            createdAt = now - 45_000L,
        )

        val digest = WeeklyDigestAnalyzer.buildDigest(
            scheduledEntries = emptyList(),
            extractionLogs = listOf(handedOffUnconfirmed, handedOffThenSent, confirmedSent, abandoned),
            recentSignals = emptyList(),
            nowMillis = now,
        )

        assertEquals(2, digest.unsentDrafts.size)
        val ids = digest.unsentDrafts.map { it.id }.toSet()
        assertTrue(1L in ids) // handed_off without subsequent sent
        assertTrue(4L in ids) // user_abandoned
        assertTrue(2L !in ids) // handed_off cleared by subsequent sent (#3)
    }

    @Test
    fun s1PreActivityAlarmPlannerRespectsModesAndSkipsPastTriggers() {
        val now = 1_800_000_000_000L
        val inOneHour = now + (60L * 60_000L)

        assertEquals(emptyList<Any>(), PreActivityAlarmPlanner.computePreAlarmTriggers(inOneHour, PreActivityAlertMode.OFF, now))

        val min30 = PreActivityAlarmPlanner.computePreAlarmTriggers(inOneHour, PreActivityAlertMode.MIN_30, now)
        assertEquals(1, min30.size)
        assertEquals(30, min30[0].offsetMinutes)
        assertEquals(inOneHour - 30L * 60_000L, min30[0].triggerAtMillis)

        val min15 = PreActivityAlarmPlanner.computePreAlarmTriggers(inOneHour, PreActivityAlertMode.MIN_15, now)
        assertEquals(1, min15.size)
        assertEquals(15, min15[0].offsetMinutes)

        val both = PreActivityAlarmPlanner.computePreAlarmTriggers(inOneHour, PreActivityAlertMode.BOTH, now)
        assertEquals(listOf(30, 15), both.map { it.offsetMinutes })

        // Activity only 20m away with BOTH -> 30m trigger is in the past, only 15m schedules
        val inTwentyMin = now + (20L * 60_000L)
        val partialBoth = PreActivityAlarmPlanner.computePreAlarmTriggers(inTwentyMin, PreActivityAlertMode.BOTH, now)
        assertEquals(listOf(15), partialBoth.map { it.offsetMinutes })

        // Verify JSONL export emits pre_alarm alert fields cleanly
        val preAlarmLog = ExtractionLogEntity(
            id = 9L,
            signalId = null,
            packageName = "com.whatsapp",
            sender = "Ada",
            inputText = "Board meeting",
            engineName = "pre_activity_alarm_v1",
            candidatePerson = "Ada",
            candidateAction = "Board meeting",
            candidateDateTime = inOneHour,
            confidence = 0.92f,
            tier = "PRE_ALARM",
            outcome = ExtractionLogEntity.OUTCOME_PRE_ALARM,
            reasoning = "Pre-activity alarm (30m before): snooze_10m.",
            scheduledEntryId = 55L,
            alertType = "pre_alarm",
            alertOffsetMinutes = 30,
            alertFiredAt = now,
            alertUserAction = "snooze_10m",
            createdAt = now,
        )
        val jsonl = ExtractionLogExporter.formatAsJsonl(listOf(preAlarmLog))
        assertTrue(jsonl.contains("\"record_type\":\"pre_alarm\""))
        assertTrue(jsonl.contains("\"alert_type\":\"pre_alarm\""))
        assertTrue(jsonl.contains("\"alert_offset_minutes\":30"))
        assertTrue(jsonl.contains("\"alert_user_action\":\"snooze_10m\""))
    }
}
