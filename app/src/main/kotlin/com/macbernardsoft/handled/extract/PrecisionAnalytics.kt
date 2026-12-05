package com.macbernardsoft.handled.extract

import com.macbernardsoft.handled.data.ExtractionLogEntity
import com.macbernardsoft.handled.data.HandledSettings
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

data class TrustKey(
    val sourceApp: String,
    val sender: String,
    val hourOfDay: Int,
)

data class TrustModel(
    val weightsByKey: Map<TrustKey, Float> = emptyMap(),
    val senderFallbackWeights: Map<Pair<String, String>, Float> = emptyMap(),
)

data class TrustAdjustedScore(
    val adjustedConfidence: Float,
    val appliedWeight: Float,
)

data class UserFewShotExample(
    val sourceApp: String,
    val sender: String,
    val text: String,
    val label: String, // "ACCEPTED" or "VETOED"
    val action: String,
    val editedTimeMillis: Long?,
    val createdAt: Long,
)

data class DailyLedgerEntry(
    val id: String,
    val timestampMillis: Long,
    val category: String, // Caught, Scheduled, Reminded, Digested, Suppressed
    val sentence: String,
)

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

    const val THIRTY_DAYS_MS = 30L * 24L * 60L * 60L * 1000L
    const val MAX_TRUST_WEIGHT = 0.15f
    const val MAX_USER_FEW_SHOT_EXAMPLES = 8

    /**
     * Prompt P1 #1: Builds a deterministic trust model over (source_app, sender, hour_of_day)
     * purely from `extraction_log` history of Done/Confirmed, Manual, Vetoed, and Teach actions.
     * Weights decay linearly toward 0 over 30 days of inactivity and are clamped strictly to [-0.15, +0.15].
     */
    fun buildTrustModel(
        logs: List<ExtractionLogEntity>,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): TrustModel {
        val rawKeyScores = mutableMapOf<TrustKey, Float>()
        val rawSenderScores = mutableMapOf<Pair<String, String>, Float>()

        logs.forEach { log ->
            val delta = when (log.outcome) {
                ExtractionLogEntity.OUTCOME_TEACH_ALWAYS -> MAX_TRUST_WEIGHT
                ExtractionLogEntity.OUTCOME_TEACH_NEVER -> -MAX_TRUST_WEIGHT
                ExtractionLogEntity.OUTCOME_CONFIRMED,
                ExtractionLogEntity.OUTCOME_COMPLETED,
                ExtractionLogEntity.OUTCOME_MANUAL_CAPTURE,
                -> 0.05f
                ExtractionLogEntity.OUTCOME_VETOED -> -0.06f
                else -> 0f
            }
            if (delta == 0f) return@forEach

            val ageMs = (nowMillis - log.createdAt).coerceAtLeast(0L)
            if (ageMs >= THIRTY_DAYS_MS) return@forEach
            val decay = (1.0 - (ageMs.toDouble() / THIRTY_DAYS_MS.toDouble())).toFloat().coerceIn(0f, 1f)
            val weightedDelta = delta * decay

            val app = log.packageName.trim().lowercase(Locale.US)
            val sender = log.sender.trim().lowercase(Locale.US)
            if (app.isEmpty() || sender.isEmpty()) return@forEach
            val hour = Instant.ofEpochMilli(log.createdAt).atZone(zoneId).hour

            val key = TrustKey(sourceApp = app, sender = sender, hourOfDay = hour)
            rawKeyScores[key] = (rawKeyScores[key] ?: 0f) + weightedDelta
            val senderPair = app to sender
            rawSenderScores[senderPair] = (rawSenderScores[senderPair] ?: 0f) + weightedDelta
        }

        val clampedKeys = rawKeyScores.mapValues { (_, v) -> v.coerceIn(-MAX_TRUST_WEIGHT, MAX_TRUST_WEIGHT) }
        val clampedSenders = rawSenderScores.mapValues { (_, v) -> v.coerceIn(-MAX_TRUST_WEIGHT, MAX_TRUST_WEIGHT) }
        return TrustModel(
            weightsByKey = clampedKeys,
            senderFallbackWeights = clampedSenders,
        )
    }

    /**
     * Prompt P1 #2: Pure function from (TrustModel, SignalInput) -> adjusted confidence.
     * Always clamps the added trust boost to [-0.15, +0.15] and final confidence to [0.0, 1.0].
     */
    fun applyTrustWeight(
        baseConfidence: Float,
        signal: SignalInput,
        trustModel: TrustModel,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): TrustAdjustedScore {
        val boost = lookupTrustWeight(
            sourceApp = signal.packageName,
            sender = signal.sender.ifBlank { signal.title },
            timestampMillis = signal.postedAt,
            trustModel = trustModel,
            zoneId = zoneId,
        )
        return TrustAdjustedScore(
            adjustedConfidence = (baseConfidence + boost).coerceIn(0f, 1f),
            appliedWeight = boost,
        )
    }

    fun lookupTrustWeight(
        sourceApp: String,
        sender: String,
        timestampMillis: Long,
        trustModel: TrustModel,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Float {
        val app = sourceApp.trim().lowercase(Locale.US)
        val cleanSender = sender.trim().lowercase(Locale.US)
        if (app.isEmpty() || cleanSender.isEmpty()) return 0f
        val hour = Instant.ofEpochMilli(timestampMillis).atZone(zoneId).hour
        val exact = trustModel.weightsByKey[TrustKey(app, cleanSender, hour)]
        val fallback = trustModel.senderFallbackWeights[app to cleanSender]
        val chosen = when {
            exact != null && fallback != null -> (exact * 0.65f + fallback * 0.35f)
            exact != null -> exact
            fallback != null -> fallback
            else -> 0f
        }
        return chosen.coerceIn(-MAX_TRUST_WEIGHT, MAX_TRUST_WEIGHT)
    }

    /**
     * Prompt P1 #3: Selects up to 8 real past user examples from `extraction_log` for the same
     * `sourceApp`, labelled ACCEPTED or VETOED with edited time when the user changed it.
     */
    fun selectFewShotExamples(
        logs: List<ExtractionLogEntity>,
        sourceApp: String,
        maxExamples: Int = MAX_USER_FEW_SHOT_EXAMPLES,
    ): List<UserFewShotExample> {
        val cleanApp = sourceApp.trim().lowercase(Locale.US)
        val cap = maxExamples.coerceIn(0, MAX_USER_FEW_SHOT_EXAMPLES)
        if (cleanApp.isEmpty() || cap == 0) return emptyList()

        return logs
            .asSequence()
            .filter { log ->
                log.packageName.trim().equals(cleanApp, ignoreCase = true) &&
                    log.inputText.isNotBlank() &&
                    log.outcome in setOf(
                        ExtractionLogEntity.OUTCOME_CONFIRMED,
                        ExtractionLogEntity.OUTCOME_COMPLETED,
                        ExtractionLogEntity.OUTCOME_VETOED,
                    )
            }
            .sortedByDescending { it.createdAt }
            .distinctBy { "${it.sender.lowercase(Locale.US)}|${it.inputText.trim().lowercase(Locale.US)}" }
            .take(cap)
            .map { log ->
                val label = if (log.outcome == ExtractionLogEntity.OUTCOME_VETOED) "VETOED" else "ACCEPTED"
                UserFewShotExample(
                    sourceApp = log.packageName,
                    sender = log.sender,
                    text = log.inputText.trim().take(140),
                    label = label,
                    action = log.candidateAction.trim().take(72),
                    editedTimeMillis = log.candidateDateTime,
                    createdAt = log.createdAt,
                )
            }
            .toList()
    }

    /**
     * Prompt P1 paper trail: "What Handled did for you today" plain-sentence audit ledger.
     */
    fun buildDailyAuditLedger(
        logs: List<ExtractionLogEntity>,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<DailyLedgerEntry> {
        val today: LocalDate = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
        val startOfDay = today.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val timeFmt = DateTimeFormatter.ofPattern("h:mm a", Locale.US).withZone(zoneId)

        return logs
            .filter { it.createdAt >= startOfDay }
            .sortedByDescending { it.createdAt }
            .take(30)
            .mapNotNull { log ->
                val atTime = timeFmt.format(Instant.ofEpochMilli(log.createdAt))
                when (log.outcome) {
                    ExtractionLogEntity.OUTCOME_CONFIRMED -> DailyLedgerEntry(
                        id = "log_${log.id}",
                        timestampMillis = log.createdAt,
                        category = "Scheduled",
                        sentence = "$atTime · Scheduled \"${log.candidateAction}\" from ${log.sender}.",
                    )
                    ExtractionLogEntity.OUTCOME_PROVISIONAL -> DailyLedgerEntry(
                        id = "log_${log.id}",
                        timestampMillis = log.createdAt,
                        category = "Caught",
                        sentence = "$atTime · Caught \"${log.candidateAction}\" from ${log.sender} for your review.",
                    )
                    ExtractionLogEntity.OUTCOME_COMPLETED -> DailyLedgerEntry(
                        id = "log_${log.id}",
                        timestampMillis = log.createdAt,
                        category = "Scheduled",
                        sentence = "$atTime · Marked \"${log.candidateAction}\" done and cleared reminders.",
                    )
                    ExtractionLogEntity.OUTCOME_PRE_ALARM -> DailyLedgerEntry(
                        id = "log_${log.id}",
                        timestampMillis = log.createdAt,
                        category = "Reminded",
                        sentence = "$atTime · Alarm reminder for \"${log.candidateAction}\" (${log.alertUserAction ?: "fired"}).",
                    )
                    ExtractionLogEntity.OUTCOME_DRAFT_SENT -> DailyLedgerEntry(
                        id = "log_${log.id}",
                        timestampMillis = log.createdAt,
                        category = "Digested",
                        sentence = "$atTime · Sent approved ${log.draftChannel ?: "message"} to ${log.sender}.",
                    )
                    ExtractionLogEntity.OUTCOME_DRAFT_HANDED_OFF -> DailyLedgerEntry(
                        id = "log_${log.id}",
                        timestampMillis = log.createdAt,
                        category = "Digested",
                        sentence = "$atTime · Opened ${log.draftChannel ?: "chat"} with approved draft for ${log.sender}.",
                    )
                    ExtractionLogEntity.OUTCOME_SUPPRESSED,
                    ExtractionLogEntity.OUTCOME_VETOED,
                    -> DailyLedgerEntry(
                        id = "log_${log.id}",
                        timestampMillis = log.createdAt,
                        category = "Suppressed",
                        sentence = "$atTime · Suppressed \"${log.candidateAction.ifBlank { log.inputText.take(40) }}\" from ${log.sender}.",
                    )
                    ExtractionLogEntity.OUTCOME_TEACH_ALWAYS -> DailyLedgerEntry(
                        id = "log_${log.id}",
                        timestampMillis = log.createdAt,
                        category = "Caught",
                        sentence = "$atTime · Learned to prioritize messages from ${log.sender}.",
                    )
                    ExtractionLogEntity.OUTCOME_TEACH_NEVER -> DailyLedgerEntry(
                        id = "log_${log.id}",
                        timestampMillis = log.createdAt,
                        category = "Suppressed",
                        sentence = "$atTime · Learned to suppress messages from ${log.sender}.",
                    )
                    else -> null
                }
            }
    }
}
