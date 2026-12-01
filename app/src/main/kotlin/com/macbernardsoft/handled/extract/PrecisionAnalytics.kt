package com.macbernardsoft.handled.extract

import com.macbernardsoft.handled.data.ExtractionLogEntity
import com.macbernardsoft.handled.data.HandledSettings
import java.util.Locale
import kotlin.math.roundToInt

data class WeeklyPrecisionSummary(
    val raisedCount: Int,
    val acceptedCount: Int,
    val vetoedCount: Int,
    val provisionalPendingCount: Int,
    val ignoredCount: Int,
    val manualCaptureCount: Int,
    val linkedManualCount: Int,
    val autoTierVetoCount: Int,
    val precision: Float?,
    val suggestedProvisionalThreshold: Float?,
    val suggestedAutoConfirmThreshold: Float?,
    val recommendation: String,
)

/**
 * Computes trailing 7-day extraction precision and advisory-only threshold suggestions.
 * Never modifies thresholds automatically.
 */
object PrecisionAnalytics {
    const val SEVEN_DAYS_MS = 7L * 24L * 60L * 60L * 1000L

    private val RAISED_OUTCOMES = setOf(
        ExtractionLogEntity.OUTCOME_CONFIRMED,
        ExtractionLogEntity.OUTCOME_COMPLETED,
        ExtractionLogEntity.OUTCOME_PROVISIONAL,
        ExtractionLogEntity.OUTCOME_VETOED,
    )

    private val ACCEPTED_OUTCOMES = setOf(
        ExtractionLogEntity.OUTCOME_CONFIRMED,
        ExtractionLogEntity.OUTCOME_COMPLETED,
    )

    fun computeWeeklySummary(
        logs: List<ExtractionLogEntity>,
        currentSettings: HandledSettings,
        nowMillis: Long = System.currentTimeMillis(),
    ): WeeklyPrecisionSummary {
        val cutoff = nowMillis - SEVEN_DAYS_MS
        val windowLogs = logs.filter { it.createdAt >= cutoff }

        val raised = windowLogs.filter { it.outcome in RAISED_OUTCOMES }
        val accepted = raised.filter { it.outcome in ACCEPTED_OUTCOMES }
        val vetoed = raised.filter { it.outcome == ExtractionLogEntity.OUTCOME_VETOED }
        val pending = raised.filter { it.outcome == ExtractionLogEntity.OUTCOME_PROVISIONAL }
        val ignored = windowLogs.filter { it.outcome == ExtractionLogEntity.OUTCOME_IGNORED }
        val manual = windowLogs.filter { it.outcome == ExtractionLogEntity.OUTCOME_MANUAL_CAPTURE }
        val linkedManual = manual.filter { it.signalId != null }

        val autoTierVetoes = vetoed.count { it.confidence >= currentSettings.autoConfirmThreshold }
        val precision = if (raised.isNotEmpty()) {
            accepted.size.toFloat() / raised.size.toFloat()
        } else {
            null
        }

        var suggestedProv: Float? = null
        var suggestedAuto: Float? = null
        val adviceParts = mutableListOf<String>()

        if (raised.size < 5) {
            adviceParts += "Log at least 5 raised items over 7 days before adjusting thresholds (${raised.size}/5 so far)."
        } else {
            if (autoTierVetoes >= 2) {
                val nextAuto = roundStep((currentSettings.autoConfirmThreshold + 0.05f).coerceAtMost(0.95f))
                if (nextAuto > currentSettings.autoConfirmThreshold) {
                    suggestedAuto = nextAuto
                    adviceParts += String.format(
                        Locale.US,
                        "%d auto-confirmed items were vetoed. Consider raising Auto-confirm from %.2f to %.2f in Settings.",
                        autoTierVetoes,
                        currentSettings.autoConfirmThreshold,
                        nextAuto,
                    )
                }
            }

            if (precision != null && precision < 0.70f) {
                val maxProv = (currentSettings.autoConfirmThreshold - 0.05f).coerceAtLeast(0.20f)
                val nextProv = roundStep((currentSettings.provisionalThreshold + 0.05f).coerceAtMost(maxProv))
                if (nextProv > currentSettings.provisionalThreshold) {
                    suggestedProv = nextProv
                    adviceParts += String.format(
                        Locale.US,
                        "7-day precision is %d%%. Consider raising Provisional from %.2f to %.2f to cut noise.",
                        (precision * 100f).roundToInt(),
                        currentSettings.provisionalThreshold,
                        nextProv,
                    )
                }
            } else if (precision != null && precision >= 0.90f && linkedManual.size >= 2) {
                val nextProv = roundStep((currentSettings.provisionalThreshold - 0.05f).coerceAtLeast(0.25f))
                if (nextProv < currentSettings.provisionalThreshold) {
                    suggestedProv = nextProv
                    adviceParts += String.format(
                        Locale.US,
                        "Precision is %d%% with %d missed signal(s) added via Quick Capture. Consider lowering Provisional from %.2f to %.2f.",
                        (precision * 100f).roundToInt(),
                        linkedManual.size,
                        currentSettings.provisionalThreshold,
                        nextProv,
                    )
                }
            } else if (precision != null && precision >= 0.92f && vetoed.isEmpty() && raised.size >= 10) {
                val minAuto = (currentSettings.provisionalThreshold + 0.10f).coerceAtMost(0.90f)
                val nextAuto = roundStep((currentSettings.autoConfirmThreshold - 0.05f).coerceAtLeast(minAuto))
                if (nextAuto < currentSettings.autoConfirmThreshold) {
                    suggestedAuto = nextAuto
                    adviceParts += String.format(
                        Locale.US,
                        "Zero vetoes across %d items. You can safely loosen Auto-confirm from %.2f to %.2f.",
                        raised.size,
                        currentSettings.autoConfirmThreshold,
                        nextAuto,
                    )
                }
            }

            if (adviceParts.isEmpty()) {
                adviceParts += "Current thresholds look well calibrated for your trailing 7-day log."
            }
        }

        return WeeklyPrecisionSummary(
            raisedCount = raised.size,
            acceptedCount = accepted.size,
            vetoedCount = vetoed.size,
            provisionalPendingCount = pending.size,
            ignoredCount = ignored.size,
            manualCaptureCount = manual.size,
            linkedManualCount = linkedManual.size,
            autoTierVetoCount = autoTierVetoes,
            precision = precision,
            suggestedProvisionalThreshold = suggestedProv,
            suggestedAutoConfirmThreshold = suggestedAuto,
            recommendation = adviceParts.joinToString(" "),
        )
    }

    private fun roundStep(value: Float): Float = (value * 20f).roundToInt() / 20f
}
