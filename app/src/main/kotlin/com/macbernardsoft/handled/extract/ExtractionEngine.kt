package com.macbernardsoft.handled.extract

/**
 * Normalized signal passed into an [ExtractionEngine].
 */
data class SignalInput(
    val id: Long,
    val packageName: String,
    val title: String,
    val sender: String,
    val text: String,
    val postedAt: Long,
    val isGroup: Boolean,
    val isSelf: Boolean = false,
)

/**
 * Structured commitment candidate returned by an [ExtractionEngine].
 */
data class CommitmentCandidate(
    val person: String,
    val action: String,
    val dateTime: Long?,
    val sourceSignalId: Long,
    val confidence: Float,
    val reasoning: String,
    val engineName: String = "rule_based_v1",
) {
    val clampedConfidence: Float
        get() = confidence.coerceIn(0f, 1f)
}

/**
 * Threshold and backend configuration for the extraction pipeline.
 */
data class ExtractionConfig(
    val provisionalThreshold: Float = DEFAULT_PROVISIONAL_THRESHOLD,
    val autoConfirmThreshold: Float = DEFAULT_AUTO_CONFIRM_THRESHOLD,
    val useOnDeviceModel: Boolean = false,
) {
    fun classify(confidence: Float): AutonomyTier {
        val c = confidence.coerceIn(0f, 1f)
        return when {
            c >= autoConfirmThreshold -> AutonomyTier.AUTO_CONFIRM
            c >= provisionalThreshold -> AutonomyTier.PROVISIONAL_ASK
            else -> AutonomyTier.IGNORE
        }
    }

    companion object {
        const val DEFAULT_PROVISIONAL_THRESHOLD = 0.40f
        const val DEFAULT_AUTO_CONFIRM_THRESHOLD = 0.80f
    }
}

interface ExtractionEngine {
    val engineName: String

    suspend fun extract(
        signal: SignalInput,
        nowMillis: Long = signal.postedAt,
    ): CommitmentCandidate
}
