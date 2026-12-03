package com.macbernardsoft.handled.extract

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Prompt R1 unit tests:
 * - Gemma prompt formatting with all 6 Nigerian phrasing few-shot examples
 * - Strict JSON parsing via kotlinx.serialization (commitments, {"none":true}, malformed JSON)
 * - Dual-run routing (model overrides when confidence differs; fallback on malformed JSON / timeout / exception)
 * - Auto-disable callback when model throws
 * - Runtime.maxMemory + total RAM eligibility check
 */
class OnDeviceGemmaExtractorTest {
    private val utc = ZoneId.of("UTC")
    private val refNow = ZonedDateTime.of(2026, 12, 2, 10, 0, 0, 0, utc).toInstant().toEpochMilli()

    private fun sampleSignal(text: String, sender: String = "Tunde", isSelf: Boolean = false) = SignalInput(
        id = 42L,
        packageName = "com.whatsapp",
        title = sender,
        sender = sender,
        text = text,
        postedAt = refNow,
        isGroup = false,
        isSelf = isSelf,
    )

    @Test
    fun promptContainsAllSixNigerianFewShotExamples() {
        val prompt = GemmaPromptAndParser.buildPrompt(sampleSignal("make we see tomorrow 4pm"), utc)
        assertTrue(prompt.contains("make we see tomorrow 4pm"))
        assertTrue(prompt.contains("I go call you by 12"))
        assertTrue(prompt.contains("check on me next week"))
        assertTrue(prompt.contains("meeting don shift to Friday"))
        assertTrue(prompt.contains("abeg remind me about the payment on Monday"))
        assertTrue(prompt.contains("{\"none\":true}"))
        assertTrue(prompt.contains("2026-12-02"))
    }

    @Test
    fun parsesCommitmentJsonAndNoneJsonAndRejectsMalformedJson() {
        val signal = sampleSignal("make we see tomorrow 4pm")
        val validJson = """
            {"person":"Tunde","action":"Meet Tunde","date_iso":"2026-12-03","time_iso":"16:00","confidence":0.92,"reasoning":"Clear meetup plan"}
        """.trimIndent()

        val parsed = GemmaPromptAndParser.parseResponse(validJson, signal, utc)
        assertNotNull(parsed)
        assertEquals("Tunde", parsed!!.person)
        assertEquals("Meet Tunde", parsed.action)
        assertEquals(0.92f, parsed.confidence, 0.001f)
        assertEquals(GemmaPromptAndParser.ENGINE_NAME, parsed.engineName)
        assertNotNull(parsed.dateTime)

        val noneParsed = GemmaPromptAndParser.parseResponse("""{"none":true}""", sampleSignal("How far bro?"), utc)
        assertNotNull(noneParsed)
        assertTrue(noneParsed!!.confidence < 0.10f)
        assertNull(noneParsed.dateTime)

        val malformed = GemmaPromptAndParser.parseResponse("Sorry I cannot answer that as an AI.", signal, utc)
        assertNull(malformed)
    }

    @Test
    fun routerTakesModelResultWhenConfidenceDiffersAndFallsBackOnMalformedOrThrow() = runTest {
        val rules = RuleBasedExtractor(zoneId = utc)
        val signal = sampleSignal("check on me next week", sender = "Ada")

        // 1. Model succeeds with distinct confidence -> router picks Gemma result directly
        val gemmaOk = OnDeviceModelExtractor(
            isFeatureEnabled = { true },
            modelFilePathProvider = { "/fake/gemma2-2b-it-int4.task" },
            runner = OnDeviceLlmRunner { _, _ ->
                """{"person":"Ada","action":"Check on Ada","date_iso":"2026-12-09","time_iso":"10:00","confidence":0.87,"reasoning":"Model understood casual Nigerian follow-up"}"""
            },
            fallback = rules,
            zoneId = utc,
            requireExistingFileOnDisk = false,
            inferenceDispatcher = Dispatchers.Unconfined,
        )
        val routerOk = ExtractionEngineRouter(
            ruleBasedExtractor = rules,
            onDeviceModelExtractor = gemmaOk,
            configProvider = { ExtractionConfig(useOnDeviceModel = true) },
        )
        val okRes = routerOk.extract(signal, refNow)
        assertEquals(GemmaPromptAndParser.ENGINE_NAME, okRes.engineName)
        assertEquals(0.87f, okRes.confidence, 0.001f)

        // 2. Model returns malformed JSON -> falls back cleanly to rules
        val gemmaBadJson = OnDeviceModelExtractor(
            isFeatureEnabled = { true },
            modelFilePathProvider = { "/fake/gemma2-2b-it-int4.task" },
            runner = OnDeviceLlmRunner { _, _ -> "{broken json without closing" },
            fallback = rules,
            zoneId = utc,
            requireExistingFileOnDisk = false,
            inferenceDispatcher = Dispatchers.Unconfined,
        )
        val routerBadJson = ExtractionEngineRouter(
            ruleBasedExtractor = rules,
            onDeviceModelExtractor = gemmaBadJson,
            configProvider = { ExtractionConfig(useOnDeviceModel = true) },
        )
        val fallbackRes = routerBadJson.extract(signal, refNow)
        assertEquals(rules.engineName, fallbackRes.engineName)

        // 3. Model throws -> auto-disable callback fires AND falls back to rules
        var autoDisabledReason: String? = null
        val gemmaThrow = OnDeviceModelExtractor(
            isFeatureEnabled = { true },
            modelFilePathProvider = { "/fake/gemma2-2b-it-int4.task" },
            runner = OnDeviceLlmRunner { _, _ -> throw IllegalStateException("Native OOM") },
            onModelFailure = { reason -> autoDisabledReason = reason },
            fallback = rules,
            zoneId = utc,
            requireExistingFileOnDisk = false,
            inferenceDispatcher = Dispatchers.Unconfined,
        )
        val routerThrow = ExtractionEngineRouter(
            ruleBasedExtractor = rules,
            onDeviceModelExtractor = gemmaThrow,
            configProvider = { ExtractionConfig(useOnDeviceModel = true) },
        )
        val throwRes = routerThrow.extract(signal, refNow)
        assertEquals(rules.engineName, throwRes.engineName)
        assertNotNull(autoDisabledReason)
        assertTrue(autoDisabledReason!!.contains("IllegalStateException"))
    }

    @Test
    fun checksDeviceRamEligibilityAccurately() {
        val lowRam = GemmaModelManager.evaluateMemoryEligibility(
            maxHeapBytes = 128L * 1024L * 1024L,
            totalDeviceRamBytes = 2048L * 1024L * 1024L,
        )
        assertFalse(lowRam.eligible)

        val goodRam = GemmaModelManager.evaluateMemoryEligibility(
            maxHeapBytes = 256L * 1024L * 1024L,
            totalDeviceRamBytes = 4096L * 1024L * 1024L,
        )
        assertTrue(goodRam.eligible)
    }

    @Test
    fun ruleEngineAlsoCatchesCasualNigerianPhrasingAsSafetyNet() = runTest {
        val rules = RuleBasedExtractor(zoneId = utc)
        val r1 = rules.extract(sampleSignal("make we see tomorrow 4pm"), refNow)
        val r2 = rules.extract(sampleSignal("abeg remind me about the payment on Monday"), refNow)
        assertTrue("Expected high confidence for 'make we see tomorrow 4pm', got ${r1.confidence}", r1.confidence >= 0.80f)
        assertTrue("Expected at least provisional for Nigerian reminder, got ${r2.confidence}", r2.confidence >= 0.65f)
    }
}
