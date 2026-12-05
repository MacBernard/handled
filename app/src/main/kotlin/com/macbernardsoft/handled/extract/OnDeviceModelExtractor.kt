package com.macbernardsoft.handled.extract

import android.content.Context
import android.util.Log
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.time.ZoneId
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * Abstraction over MediaPipe [LlmInference] so [OnDeviceModelExtractor] and
 * [ExtractionEngineRouter] guard rails (5s timeout, malformed JSON fallback,
 * auto-disable on throw, dual-run routing) are 100% JVM-unit-testable.
 */
fun interface OnDeviceLlmRunner {
    fun generate(modelPath: String, prompt: String): String
}

/**
 * Real MediaPipe LLM Inference runtime for Gemma 2 2B IT (int4 quantized `.task` / `.bin`).
 * Initializes [LlmInference] with `maxTokens = 512` lazily and caches the session for the
 * loaded model path.
 */
class MediaPipeGemmaRunner(
    private val context: Context,
) : OnDeviceLlmRunner {
    private val appContext = context.applicationContext

    @Volatile
    private var cachedPath: String? = null

    @Volatile
    private var cachedInference: LlmInference? = null

    @Synchronized
    override fun generate(modelPath: String, prompt: String): String {
        val inference = getOrCreateInference(modelPath)
        return inference.generateResponse(prompt).orEmpty()
    }

    private fun getOrCreateInference(modelPath: String): LlmInference {
        val existing = cachedInference
        if (existing != null && cachedPath == modelPath) {
            return existing
        }
        runCatching { cachedInference?.close() }
        val options = LlmInference.LlmInferenceOptions.builder()
            .setModelPath(modelPath)
            .setMaxTokens(MAX_TOKENS)
            .build()
        val created = LlmInference.createFromOptions(appContext, options)
        cachedPath = modelPath
        cachedInference = created
        return created
    }

    @Synchronized
    fun close() {
        runCatching { cachedInference?.close() }
        cachedInference = null
        cachedPath = null
    }

    companion object {
        const val MAX_TOKENS = 512
    }
}

/**
 * Prompt R1: On-device Gemma 2 2B IT extractor backed by MediaPipe LLM Inference.
 * - Dedicated single-thread executor for inference
 * - Strict 5-second timeout per extraction
 * - Strict JSON parsing via kotlinx.serialization
 * - Malformed JSON -> graceful null return so router falls back to rules
 * - Model exception -> logs error + invokes [onModelFailure] to auto-disable toggle
 */
class OnDeviceModelExtractor(
    private val isFeatureEnabled: () -> Boolean,
    private val modelFilePathProvider: () -> String? = { null },
    private val runner: OnDeviceLlmRunner? = null,
    private val onModelFailure: (String) -> Unit = {},
    private val fallback: ExtractionEngine? = null,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    private val timeoutMillis: Long = DEFAULT_TIMEOUT_MS,
    private val requireExistingFileOnDisk: Boolean = true,
    private val inferenceDispatcher: CoroutineDispatcher = llmDispatcher,
    private val fewShotProvider: suspend (sourceApp: String) -> List<UserFewShotExample> = { emptyList() },
) : ExtractionEngine {

    override val engineName: String = GemmaPromptAndParser.ENGINE_NAME

    fun isModelAvailable(): Boolean {
        if (!isFeatureEnabled()) return false
        val path = modelFilePathProvider()?.trim().orEmpty()
        if (path.isEmpty()) return false
        if (runner == null) return false
        return if (requireExistingFileOnDisk) File(path).exists() else true
    }

    /**
     * Runs on-device Gemma extraction returning `null` if unavailable, timed out, malformed JSON,
     * or if the model threw an exception (in which case [onModelFailure] auto-disables the toggle).
     */
    suspend fun extractOrNull(
        signal: SignalInput,
    ): CommitmentCandidate? {
        if (!isModelAvailable()) return null
        val path = modelFilePathProvider() ?: return null
        val activeRunner = runner ?: return null

        val userExamples = runCatching { fewShotProvider(signal.packageName) }.getOrDefault(emptyList())
        val prompt = GemmaPromptAndParser.buildPrompt(signal, zoneId, userExamples = userExamples)
        val rawResponse = try {
            withTimeout(timeoutMillis) {
                withContext(inferenceDispatcher) {
                    activeRunner.generate(path, prompt)
                }
            }
        } catch (t: Throwable) {
            val isTimeout = t is kotlinx.coroutines.TimeoutCancellationException
            val msg = if (isTimeout) {
                "Gemma extraction timed out after ${timeoutMillis}ms"
            } else {
                "Gemma runtime error: ${t.javaClass.simpleName}: ${t.message}"
            }
            runCatching { Log.w(TAG, msg, t) }
            if (!isTimeout) {
                // Guard rail (Prompt R1 #5): if the model throws, auto-disable toggle and log.
                onModelFailure(msg)
            }
            return null
        }

        val parsed = GemmaPromptAndParser.parseResponse(
            rawOutput = rawResponse,
            signal = signal,
            zoneId = zoneId,
        )
        if (parsed == null) {
            runCatching { Log.w(TAG, "Malformed JSON from Gemma; falling back to rule_based_v1.") }
        }
        return parsed
    }

    override suspend fun extract(
        signal: SignalInput,
        nowMillis: Long,
    ): CommitmentCandidate {
        val modelResult = extractOrNull(signal)
        if (modelResult != null) return modelResult

        return fallback?.extract(signal, nowMillis) ?: CommitmentCandidate(
            person = signal.sender.ifBlank { signal.title.ifBlank { "Unknown" } },
            action = signal.text.trim().take(72),
            dateTime = null,
            sourceSignalId = signal.id,
            confidence = 0f,
            reasoning = "On-device Gemma model unavailable; no fallback configured.",
            engineName = "rule_based_v1",
        )
    }

    companion object {
        private const val TAG = "HandledGemmaExtractor"
        const val DEFAULT_TIMEOUT_MS = 5_000L

        private val llmDispatcher = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "handled-gemma-llm").apply { isDaemon = true }
        }.asCoroutineDispatcher()

        fun createDefault(
            context: Context,
            isFeatureEnabled: () -> Boolean,
            fallback: ExtractionEngine,
            fewShotProvider: suspend (sourceApp: String) -> List<UserFewShotExample> = { emptyList() },
        ): OnDeviceModelExtractor {
            val appCtx = context.applicationContext
            return OnDeviceModelExtractor(
                isFeatureEnabled = isFeatureEnabled,
                modelFilePathProvider = { GemmaModelManager.getInstalledModelPath(appCtx) },
                runner = MediaPipeGemmaRunner(appCtx),
                onModelFailure = { reason -> GemmaModelManager.recordAutoDisableReason(appCtx, reason) },
                fallback = fallback,
                fewShotProvider = fewShotProvider,
            )
        }
    }
}

/**
 * Prompt R1 #4 Dual-Run Routing:
 * - When the on-device Gemma model is available, run BOTH [ruleBasedExtractor] and [onDeviceModelExtractor].
 * - Take the model result whenever its confidence differs from the rule score, using model confidence directly.
 * - On malformed JSON, 5s timeout, model error, or when unavailable, use [ruleBasedExtractor] seamlessly.
 */
class ExtractionEngineRouter(
    private val ruleBasedExtractor: RuleBasedExtractor = RuleBasedExtractor(),
    private val onDeviceModelExtractor: OnDeviceModelExtractor,
    private val configProvider: () -> ExtractionConfig,
) : ExtractionEngine {

    override val engineName: String
        get() = if (configProvider().useOnDeviceModel && onDeviceModelExtractor.isModelAvailable()) {
            onDeviceModelExtractor.engineName
        } else {
            ruleBasedExtractor.engineName
        }

    override suspend fun extract(
        signal: SignalInput,
        nowMillis: Long,
    ): CommitmentCandidate {
        val ruleCandidate = ruleBasedExtractor.extract(signal, nowMillis)
            .copy(engineName = ruleBasedExtractor.engineName)

        val cfg = configProvider()
        if (!cfg.useOnDeviceModel || !onDeviceModelExtractor.isModelAvailable()) {
            return ruleCandidate
        }

        val modelCandidate = onDeviceModelExtractor.extractOrNull(signal)
            ?: return ruleCandidate.copy(
                reasoning = "${ruleCandidate.reasoning} (Gemma fallback -> rules)",
            )

        return if (abs(modelCandidate.clampedConfidence - ruleCandidate.clampedConfidence) > 0.0001f) {
            modelCandidate.copy(engineName = onDeviceModelExtractor.engineName)
        } else {
            // Identical confidence -> still preserve richer model action/date if present
            modelCandidate.copy(
                dateTime = modelCandidate.dateTime ?: ruleCandidate.dateTime,
                engineName = onDeviceModelExtractor.engineName,
            )
        }
    }
}
