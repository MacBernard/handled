package com.macbernardsoft.handled.extract

import com.macbernardsoft.handled.data.CapturedSignalEntity
import com.macbernardsoft.handled.data.ExtractionLogEntity
import com.macbernardsoft.handled.data.ExtractionLogExporter
import com.macbernardsoft.handled.data.HandledSettings
import com.macbernardsoft.handled.schedule.QuickCaptureMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrecisionLoopTest {
    private val now = 1_796_130_000_000L
    private val defaults = HandledSettings(
        provisionalThreshold = 0.40f,
        autoConfirmThreshold = 0.80f,
    )

    private fun logRow(
        id: Long,
        outcome: String,
        confidence: Float,
        ageDays: Long = 1,
        signalId: Long? = id,
        text: String = "Sample \"message\"\nline2",
    ) = ExtractionLogEntity(
        id = id,
        signalId = signalId,
        packageName = "com.whatsapp",
        sender = "Mom",
        inputText = text,
        engineName = "rule_based_v1",
        candidatePerson = "Mom",
        candidateAction = "Meet",
        candidateDateTime = now + 3_600_000L,
        confidence = confidence,
        tier = "PROVISIONAL_ASK",
        outcome = outcome,
        reasoning = "test",
        scheduledEntryId = id,
        createdAt = now - (ageDays * 24L * 60L * 60L * 1000L),
    )

    @Test
    fun precisionFormula_computesAcceptedOverRaisedInTrailing7DaysOnly() {
        val logs = listOf(
            logRow(1, ExtractionLogEntity.OUTCOME_CONFIRMED, 0.85f, ageDays = 1),
            logRow(2, ExtractionLogEntity.OUTCOME_COMPLETED, 0.72f, ageDays = 2),
            logRow(3, ExtractionLogEntity.OUTCOME_CONFIRMED, 0.65f, ageDays = 3),
            logRow(4, ExtractionLogEntity.OUTCOME_VETOED, 0.55f, ageDays = 4),
            logRow(5, ExtractionLogEntity.OUTCOME_PROVISIONAL, 0.50f, ageDays = 1),
            logRow(6, ExtractionLogEntity.OUTCOME_IGNORED, 0.15f, ageDays = 1),
            logRow(7, ExtractionLogEntity.OUTCOME_MANUAL_CAPTURE, 1.0f, ageDays = 1, signalId = 99L),
            // Outside 7-day window — must be excluded
            logRow(8, ExtractionLogEntity.OUTCOME_VETOED, 0.90f, ageDays = 10),
        )

        val summary = PrecisionAnalytics.computeWeeklySummary(logs, defaults, nowMillis = now)
        assertEquals(5, summary.raisedCount)
        assertEquals(3, summary.acceptedCount)
        assertEquals(1, summary.vetoedCount)
        assertEquals(1, summary.ignoredCount)
        assertEquals(1, summary.manualCaptureCount)
        assertEquals(1, summary.linkedManualCount)
        assertEquals(0.60f, summary.precision!!, 0.001f)
        // Low precision (< 70%) suggests raising provisional threshold manually
        assertEquals(0.45f, summary.suggestedProvisionalThreshold!!, 0.001f)
        // Never mutates the original settings object
        assertEquals(0.40f, defaults.provisionalThreshold, 0.001f)
    }

    @Test
    fun autoTierVetoes_suggestRaisingAutoConfirmThreshold() {
        val logs = listOf(
            logRow(1, ExtractionLogEntity.OUTCOME_CONFIRMED, 0.90f),
            logRow(2, ExtractionLogEntity.OUTCOME_CONFIRMED, 0.88f),
            logRow(3, ExtractionLogEntity.OUTCOME_CONFIRMED, 0.85f),
            logRow(4, ExtractionLogEntity.OUTCOME_VETOED, 0.84f),
            logRow(5, ExtractionLogEntity.OUTCOME_VETOED, 0.82f),
        )
        val summary = PrecisionAnalytics.computeWeeklySummary(logs, defaults, nowMillis = now)
        assertEquals(2, summary.autoTierVetoCount)
        assertEquals(0.85f, summary.suggestedAutoConfirmThreshold!!, 0.001f)
    }

    @Test
    fun highPrecisionWithLinkedManualCaptures_suggestsLoweringProvisionalThreshold() {
        val logs = listOf(
            logRow(1, ExtractionLogEntity.OUTCOME_CONFIRMED, 0.88f),
            logRow(2, ExtractionLogEntity.OUTCOME_COMPLETED, 0.86f),
            logRow(3, ExtractionLogEntity.OUTCOME_CONFIRMED, 0.72f),
            logRow(4, ExtractionLogEntity.OUTCOME_CONFIRMED, 0.65f),
            logRow(5, ExtractionLogEntity.OUTCOME_COMPLETED, 0.60f),
            logRow(6, ExtractionLogEntity.OUTCOME_MANUAL_CAPTURE, 1.0f, signalId = 101L),
            logRow(7, ExtractionLogEntity.OUTCOME_MANUAL_CAPTURE, 1.0f, signalId = 102L),
        )
        val summary = PrecisionAnalytics.computeWeeklySummary(logs, defaults, nowMillis = now)
        assertEquals(1.0f, summary.precision!!, 0.001f)
        assertEquals(0.35f, summary.suggestedProvisionalThreshold!!, 0.001f)
    }

    @Test
    fun jsonlExporter_escapesStringsAndTagsVetoes() {
        val logs = listOf(
            logRow(1, ExtractionLogEntity.OUTCOME_CONFIRMED, 0.85f, text = "Meeting \"A\"\nRoom 2"),
            logRow(2, ExtractionLogEntity.OUTCOME_VETOED, 0.55f, text = "Not a plan"),
        )
        val jsonl = ExtractionLogExporter.formatAsJsonl(logs)
        val lines = jsonl.lines()
        assertEquals(2, lines.size)
        assertTrue(lines[0].contains("\"record_type\":\"extraction\""))
        assertTrue(lines[0].contains("Meeting \\\"A\\\"\\nRoom 2"))
        assertTrue(lines[1].contains("\"record_type\":\"veto\""))
    }

    @Test
    fun quickCaptureMatcher_linksBackToMatchingRecentSignal() {
        val signals = listOf(
            CapturedSignalEntity(
                id = 10,
                packageName = "com.whatsapp",
                title = "David",
                sender = "David",
                text = "Can you drop the contract at reception later?",
                postedAt = now - 60_000L,
                isGroup = false,
                processed = true,
            ),
            CapturedSignalEntity(
                id = 11,
                packageName = "com.whatsapp",
                title = "Mom",
                sender = "Mom",
                text = "Happy birthday!",
                postedAt = now - 30_000L,
                isGroup = false,
                processed = true,
            ),
        )

        val matched = QuickCaptureMatcher.findBestMatchingSignal(
            person = "David",
            title = "Drop contract at reception",
            recentSignals = signals,
        )
        assertNotNull(matched)
        assertEquals(10L, matched!!.id)

        val noMatch = QuickCaptureMatcher.findBestMatchingSignal(
            person = "Dentist",
            title = "Buy toothpaste",
            recentSignals = signals,
        )
        assertNull(noMatch)
    }
}
