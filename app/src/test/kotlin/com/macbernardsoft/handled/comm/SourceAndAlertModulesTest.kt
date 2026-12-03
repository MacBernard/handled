package com.macbernardsoft.handled.comm

import com.macbernardsoft.handled.data.ExtractionLogEntity
import com.macbernardsoft.handled.data.ExtractionLogExporter
import com.macbernardsoft.handled.data.PreActivityAlertMode
import com.macbernardsoft.handled.records.WeeklyDigestAnalyzer
import com.macbernardsoft.handled.schedule.PreActivityAlarmPlanner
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

        // 4. Unresolved sender name
        val missing = SourceDeepLinkResolver.resolvePhoneNumber("Unknown Person", contacts)
        assertTrue(missing is PhoneResolutionResult.Unresolved)
        assertEquals("Unknown Person", (missing as PhoneResolutionResult.Unresolved).senderName)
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
