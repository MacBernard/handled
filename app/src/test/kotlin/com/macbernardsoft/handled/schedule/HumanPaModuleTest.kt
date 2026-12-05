package com.macbernardsoft.handled.schedule

import com.macbernardsoft.handled.data.CalendarEventEntity
import com.macbernardsoft.handled.data.CapturedSignalEntity
import com.macbernardsoft.handled.data.ExtractionLogEntity
import com.macbernardsoft.handled.data.ScheduledEntryEntity
import com.macbernardsoft.handled.data.TravelItineraryEntity
import com.macbernardsoft.handled.extract.ExtractionConfig
import com.macbernardsoft.handled.extract.GemmaPromptAndParser
import com.macbernardsoft.handled.extract.PrecisionAnalytics
import com.macbernardsoft.handled.extract.SignalInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * JVM unit tests covering Prompts P1 (personalization trust model, clamp, 30-day decay, 8-shot memory, daily ledger),
 * P2 (attention triage ordering, rule overrides before trust, context mute during calendar meetings),
 * and P3 (meeting prep briefs, "Owed to you" follow-up chasing, proactive night-before travel hold).
 */
class HumanPaModuleTest {
    private val utc = ZoneId.of("UTC")
    private val nowZdt = ZonedDateTime.of(2026, 12, 5, 10, 0, 0, 0, utc)
    private val nowMillis = nowZdt.toInstant().toEpochMilli()

    private fun sampleLog(
        id: Long,
        pkg: String = "com.whatsapp",
        sender: String = "Ada",
        text: String = "Meet at 4pm",
        outcome: String = ExtractionLogEntity.OUTCOME_CONFIRMED,
        createdAt: Long = nowMillis - 60_000L,
        dateTime: Long? = nowMillis + 3_600_000L,
    ) = ExtractionLogEntity(
        id = id,
        signalId = id,
        packageName = pkg,
        sender = sender,
        inputText = text,
        engineName = "rule_based_v1",
        candidatePerson = sender,
        candidateAction = "Meeting with $sender",
        candidateDateTime = dateTime,
        confidence = 0.72f,
        tier = "PROVISIONAL_ASK",
        outcome = outcome,
        reasoning = "Test log",
        scheduledEntryId = id,
        createdAt = createdAt,
    )

    @Test
    fun p1TrustModelComputesWeightsClampsAt015AndDecaysOver30Days() {
        // 10 recent confirmations -> clamped strictly at +0.15
        val manyConfirmed = (1L..10L).map { i ->
            sampleLog(id = i, sender = "Ada", outcome = ExtractionLogEntity.OUTCOME_CONFIRMED, createdAt = nowMillis - 10_000L)
        }
        val manyVetoed = (11L..20L).map { i ->
            sampleLog(id = i, sender = "NoisyBot", outcome = ExtractionLogEntity.OUTCOME_VETOED, createdAt = nowMillis - 10_000L)
        }
        // 1 confirmation from 15 days ago -> ~50% decay (~0.025)
        val halfDecayed = sampleLog(
            id = 21L,
            sender = "MidDecay",
            outcome = ExtractionLogEntity.OUTCOME_CONFIRMED,
            createdAt = nowMillis - (15L * 24L * 60L * 60L * 1000L),
        )
        // 1 confirmation from 31 days ago -> fully decayed to 0
        val fullyExpired = sampleLog(
            id = 22L,
            sender = "OldSender",
            outcome = ExtractionLogEntity.OUTCOME_CONFIRMED,
            createdAt = nowMillis - (31L * 24L * 60L * 60L * 1000L),
        )

        val model = PrecisionAnalytics.buildTrustModel(
            logs = manyConfirmed + manyVetoed + listOf(halfDecayed, fullyExpired),
            nowMillis = nowMillis,
            zoneId = utc,
        )

        val adaSignal = SignalInput(1L, "com.whatsapp", "Ada", "Ada", "Sync at 4pm", nowMillis, false)
        val adaAdj = PrecisionAnalytics.applyTrustWeight(0.70f, adaSignal, model, utc)
        assertEquals(0.15f, adaAdj.appliedWeight, 0.001f)
        assertEquals(0.85f, adaAdj.adjustedConfidence, 0.001f)
        // Boosted above 0.80 -> skips Review!
        assertEquals(com.macbernardsoft.handled.extract.AutonomyTier.AUTO_CONFIRM, ExtractionConfig().classify(adaAdj.adjustedConfidence))

        val noisySignal = SignalInput(2L, "com.whatsapp", "NoisyBot", "NoisyBot", "Promo 5pm", nowMillis, false)
        val noisyAdj = PrecisionAnalytics.applyTrustWeight(0.45f, noisySignal, model, utc)
        assertEquals(-0.15f, noisyAdj.appliedWeight, 0.001f)
        assertEquals(0.30f, noisyAdj.adjustedConfidence, 0.001f)
        // Pushed below 0.40 -> fades out instead of nagging!
        assertEquals(com.macbernardsoft.handled.extract.AutonomyTier.IGNORE, ExtractionConfig().classify(noisyAdj.adjustedConfidence))

        val midWeight = PrecisionAnalytics.lookupTrustWeight("com.whatsapp", "MidDecay", nowMillis, model, utc)
        assertTrue(midWeight in 0.020f..0.030f)

        val expiredWeight = PrecisionAnalytics.lookupTrustWeight("com.whatsapp", "OldSender", nowMillis, model, utc)
        assertEquals(0f, expiredWeight, 0.0001f)
    }

    @Test
    fun p1FewShotSelectionCapsAtEightSameAppAndInjectsIntoPromptAndBuildsLedger() {
        val logs = (1L..12L).map { i ->
            sampleLog(
                id = i,
                pkg = if (i <= 10L) "com.whatsapp" else "org.telegram.messenger",
                sender = "Sender$i",
                text = "Unique phrasing #$i tomorrow 5pm",
                outcome = if (i % 3L == 0L) ExtractionLogEntity.OUTCOME_VETOED else ExtractionLogEntity.OUTCOME_CONFIRMED,
                createdAt = nowMillis - (i * 1000L),
            )
        }

        val selected = PrecisionAnalytics.selectFewShotExamples(logs, "com.whatsapp")
        assertEquals(8, selected.size)
        assertTrue(selected.all { it.sourceApp == "com.whatsapp" })
        assertTrue(selected.any { it.label == "VETOED" })
        assertTrue(selected.any { it.label == "ACCEPTED" })

        val prompt = GemmaPromptAndParser.buildPrompt(
            signal = SignalInput(99L, "com.whatsapp", "Tunde", "Tunde", "Call at 3pm", nowMillis, false),
            zoneId = utc,
            userExamples = selected,
        )
        assertTrue(prompt.contains("User's past decisions in this app"))
        assertTrue(prompt.contains("U8)"))
        assertFalse(prompt.contains("U9)"))

        val ledger = PrecisionAnalytics.buildDailyAuditLedger(logs, nowMillis = nowMillis, zoneId = utc)
        assertTrue(ledger.isNotEmpty())
        assertTrue(ledger.any { it.category == "Scheduled" })
        assertTrue(ledger.any { it.category == "Suppressed" })
    }

    @Test
    fun p2GatekeeperTriageOrderingRulesBeforeTrustAndCalendarContextMute() {
        // 1. Explicit rules override trust model
        val rules = listOf(
            GatekeeperRule("r1", GateRuleKind.ALWAYS_INTERRUPT, GateRuleMatchType.SENDER, "Wife"),
            GatekeeperRule("r2", GateRuleKind.NEVER_INTERRUPT, GateRuleMatchType.KEYWORD, "newsletter"),
        )

        val alwaysHit = AttentionGatekeeper.triage(
            input = TriageInput("com.whatsapp", "Wife", "Call me", confidence = 0.25f, dueMillis = null),
            rules = rules,
            senderTrustWeight = -0.15f,
            nowMillis = nowMillis,
        )
        assertEquals(TriagePriority.NOW, alwaysHit.priority)
        assertTrue(alwaysHit.mayNotifyNow)

        val neverHit = AttentionGatekeeper.triage(
            input = TriageInput("email.gmail", "Boss", "Monthly newsletter digest", confidence = 0.95f, dueMillis = nowMillis + 60_000L),
            rules = rules,
            senderTrustWeight = 0.15f,
            nowMillis = nowMillis,
        )
        assertEquals(TriagePriority.BACKGROUND, neverHit.priority)
        assertFalse(neverHit.mayNotifyNow)

        // 2. Without rules: urgent within 4h -> NOW, further provisional -> TODAY, newsletter -> BACKGROUND
        val urgent = AttentionGatekeeper.triage(
            input = TriageInput("com.whatsapp", "Emeka", "Meeting in 1h", confidence = 0.70f, dueMillis = nowMillis + 3_600_000L),
            rules = emptyList(),
            senderTrustWeight = 0f,
            nowMillis = nowMillis,
        )
        assertEquals(TriagePriority.NOW, urgent.priority)

        val deferred = AttentionGatekeeper.triage(
            input = TriageInput("com.whatsapp", "Emeka", "Lunch next week", confidence = 0.65f, dueMillis = nowMillis + (3L * 24L * 3_600_000L)),
            rules = emptyList(),
            senderTrustWeight = 0f,
            nowMillis = nowMillis,
        )
        assertEquals(TriagePriority.TODAY, deferred.priority)
        assertFalse(deferred.mayNotifyNow)

        val background = AttentionGatekeeper.triage(
            input = TriageInput("email.gmail", "promo@shop.com", "Sale", confidence = 0.20f, dueMillis = null, isNewsletterOrNoReply = true),
            rules = emptyList(),
            senderTrustWeight = 0f,
            nowMillis = nowMillis,
        )
        assertEquals(TriagePriority.BACKGROUND, background.priority)
        assertFalse(background.mayNotifyNow)

        // 3. Mute by context when calendar shows an active meeting right now
        val activeMeeting = CalendarEventEntity(
            eventKey = "ev1",
            calendarEventId = 1L,
            title = "Board Sync",
            startMillis = nowMillis - 15L * 60_000L,
            endMillis = nowMillis + 45L * 60_000L,
            location = "Boardroom",
            syncedAt = nowMillis,
        )
        val allDayEvent = CalendarEventEntity(
            eventKey = "ev2",
            calendarEventId = 2L,
            title = "Public Holiday",
            startMillis = nowMillis - 6L * 3_600_000L,
            endMillis = nowMillis + 18L * 3_600_000L,
            location = null,
            syncedAt = nowMillis,
        )
        assertTrue(AttentionGatekeeper.isUserInActiveCalendarEvent(listOf(activeMeeting), nowMillis))
        assertFalse(AttentionGatekeeper.isUserInActiveCalendarEvent(listOf(allDayEvent), nowMillis))
    }

    @Test
    fun p3AnticipatorBuildsPrepBriefsDetectsOwedToYouAndComputesNightBeforeLogistics() {
        // 1. Meeting prep brief (20m before start -> within 30m window)
        val startSoon = nowMillis + 20L * 60_000L
        val entry = ScheduledEntryEntity(
            id = 50L,
            title = "Contract review",
            person = "Chidi",
            scheduledFor = startSoon,
            location = "Victoria Island",
            sourceSignalId = 1L,
            status = ScheduledEntryEntity.STATUS_CONFIRMED,
            createdAt = nowMillis - 3_600_000L,
            sourcePackage = "com.whatsapp",
        )
        val relatedEntry = entry.copy(id = 51L, title = "Share redlines", scheduledFor = startSoon + 86_400_000L)
        val signals = listOf(
            CapturedSignalEntity(1L, "com.whatsapp", "Chidi", "Chidi", "Can we review clause 4?", nowMillis - 120_000L, false),
            CapturedSignalEntity(2L, "com.whatsapp", "Chidi", "Chidi", "See you at Victoria Island", nowMillis - 60_000L, false),
            CapturedSignalEntity(3L, "com.whatsapp", "Chidi", "Chidi", "Earlier note", nowMillis - 300_000L, false),
        )
        val activity = UnifiedActivity(
            uniqueKey = "entry_50",
            title = entry.title,
            person = entry.person,
            startMillis = startSoon,
            durationMinutes = 60,
            location = entry.location,
            confidence = 0.9f,
            isHighConfidence = true,
            sourceTags = listOf("Chidi, WhatsApp"),
            isFromCalendar = false,
            isManual = false,
            scheduledEntry = entry,
        )

        val brief = AnticipatorEngine.buildMeetingPrepBrief(activity, signals, listOf(entry, relatedEntry), nowMillis, utc)
        assertNotNull(brief)
        assertTrue(brief!!.isWithin30MinWindow)
        assertEquals(2, brief.lastTwoExchanges.size)
        assertEquals(1, brief.relatedCommitments.size)
        assertTrue(brief.confirmationPrompt.contains("Victoria Island"))

        // 2. Follow-up chasing ("Owed to you")
        val owed = AnticipatorEngine.detectOwedCommitment(
            sender = "Emeka",
            text = "I'll send the updated invoice tomorrow morning",
            postedAtMillis = nowMillis,
            isSelf = false,
            zoneId = utc,
        )
        assertNotNull(owed)
        assertEquals(LocalDate.of(2026, 12, 6), Instant.ofEpochMilli(owed!!.chaseDateMillis).atZone(utc).toLocalDate())
        assertTrue(owed.politeNudgeDraft.contains("Emeka"))
        // Self-authored promises must NOT create an "Owed to you" chase
        assertNull(AnticipatorEngine.detectOwedCommitment("Self", "I'll send it tomorrow", nowMillis, isSelf = true, zoneId = utc))

        // 3. Proactive night-before logistics (first commitment tomorrow with >30m travel hold)
        val tomorrow9am = ZonedDateTime.of(2026, 12, 6, 9, 0, 0, 0, utc).toInstant().toEpochMilli()
        val itin = TravelItineraryEntity(
            id = 9L,
            linkedActivityId = 88L,
            tripTitle = "Flight to Abuja",
            origin = "Lagos",
            destination = "Abuja",
            departureMillis = tomorrow9am - (90L * 60_000L),
            isFlight = true,
            createdAt = nowMillis,
        )
        val tomorrowAct = activity.copy(
            uniqueKey = "entry_88",
            title = "Flight to Abuja",
            startMillis = tomorrow9am,
            scheduledEntry = entry.copy(id = 88L, scheduledFor = tomorrow9am),
            travelItinerary = itin,
        )
        val travelBrief = AnticipatorEngine.buildNightBeforeTravelBrief(
            tomorrowActivities = listOf(tomorrowAct),
            travelItineraries = listOf(itin),
            nowMillis = nowMillis,
            zoneId = utc,
        )
        assertNotNull(travelBrief)
        assertTrue(travelBrief!!.summaryLine.contains("Leave by"))
        assertTrue(travelBrief.summaryLine.contains("Abuja"))
    }
}
