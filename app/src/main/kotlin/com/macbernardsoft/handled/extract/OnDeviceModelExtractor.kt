package com.macbernardsoft.handled.extract

/**
 * Backend 2: stub behind a feature flag for Phase 2 on-device Gemma extraction
 * via MediaPipe LLM Inference.
 *
 * Model download and MediaPipe native wiring are intentionally deferred so v1 builds cleanly
 * and ships fully offline with [RuleBasedExtractor] active by default.
 */
class OnDeviceModelExtractor(
    private val isFeatureEnabled: () -> Boolean,
    private val modelFilePathProvider: () -> String? = { null },
    private val fallback: ExtractionEngine? = null,
) : ExtractionEngine {

    override val engineName: String = "mediapipe_gemma_stub_v1"

    fun isModelAvailable(): Boolean = isFeatureEnabled() && !modelFilePathProvider().isNullOrBlank()

    override suspend fun extract(
        signal: SignalInput,
        nowMillis: Long,
    ): CommitmentCandidate {
        if (!isFeatureEnabled()) {
            return fallback?.extract(signal, nowMillis) ?: CommitmentCandidate(
                person = signal.sender.ifBlank { signal.title.ifBlank { "Unknown" } },
                action = signal.text.trim(),
                dateTime = null,
                sourceSignalId = signal.id,
                confidence = 0f,
                reasoning = "On-device Gemma extractor disabled by feature flag.",
            )
        }

        val modelPath = modelFilePathProvider()
        if (modelPath.isNullOrBlank()) {
            return fallback?.extract(signal, nowMillis)?.copy(
                reasoning = "Gemma model not downloaded yet (MediaPipe stub); fell back to rule-based extractor.",
            ) ?: CommitmentCandidate(
                person = signal.sender.ifBlank { signal.title.ifBlank { "Unknown" } },
                action = signal.text.trim(),
                dateTime = null,
                sourceSignalId = signal.id,
                confidence = 0f,
                reasoning = "MediaPipe LLM Inference (Gemma) stub: model file not provisioned.",
            )
        }

        // Phase 2: initialize com.google.mediapipe.tasks.genai.llminference.LlmInference with modelPath
        // and parse structured JSON commitment output here.
        return fallback?.extract(signal, nowMillis)?.copy(
            reasoning = "MediaPipe Gemma inference stub active for $modelPath; using fallback result.",
        ) ?: CommitmentCandidate(
            person = signal.sender.ifBlank { signal.title.ifBlank { "Unknown" } },
            action = signal.text.trim(),
            dateTime = null,
            sourceSignalId = signal.id,
            confidence = 0f,
            reasoning = "MediaPipe Gemma inference stub pending Phase 2 wiring.",
        )
    }
}

/**
 * Selects between the active [RuleBasedExtractor] and feature-flagged [OnDeviceModelExtractor].
 */
class ExtractionEngineRouter(
    private val ruleBasedExtractor: RuleBasedExtractor = RuleBasedExtractor(),
    private val onDeviceModelExtractor: OnDeviceModelExtractor,
    private val configProvider: () -> ExtractionConfig,
) : ExtractionEngine {

    override val engineName: String
        get() = activeEngine().engineName

    private fun activeEngine(): ExtractionEngine {
        val cfg = configProvider()
        return if (cfg.useOnDeviceModel) onDeviceModelExtractor else ruleBasedExtractor
    }

    override suspend fun extract(
        signal: SignalInput,
        nowMillis: Long,
    ): CommitmentCandidate = activeEngine().extract(signal, nowMillis)
}
