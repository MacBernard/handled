package com.macbernardsoft.handled.extract

import android.content.Context
import com.macbernardsoft.handled.data.CapturedSignalEntity
import com.macbernardsoft.handled.data.ExtractionLogEntity
import com.macbernardsoft.handled.data.HandledDatabase
import com.macbernardsoft.handled.data.HandledSettings
import com.macbernardsoft.handled.data.ScheduledEntryEntity
import com.macbernardsoft.handled.schedule.AnticipatorEngine
import com.macbernardsoft.handled.schedule.AttentionGatekeeper
import com.macbernardsoft.handled.schedule.AttentionGatekeeperStore
import com.macbernardsoft.handled.schedule.GatekeeperRule
import com.macbernardsoft.handled.schedule.TriageInput
import com.macbernardsoft.handled.schedule.TriagePriority
import java.util.Locale

data class ExtractionOutcome(
    val candidate: CommitmentCandidate,
    val tier: AutonomyTier,
    val scheduledEntry: ScheduledEntryEntity?,
    val logId: Long,
)

/**
 * Runs commitment extraction for each captured signal, creates confirmed or provisional
 * schedule entries per confidence tier, logs every extraction to `extraction_log`,
 * and marks the captured signal as processed.
 */
class SignalExtractionPipeline(
    private val database: HandledDatabase,
    private val settingsProvider: () -> HandledSettings,
    private val engine: ExtractionEngine = ExtractionEngineRouter(
        ruleBasedExtractor = RuleBasedExtractor(),
        onDeviceModelExtractor = OnDeviceModelExtractor(
            isFeatureEnabled = { settingsProvider().useOnDeviceModel },
            fallback = RuleBasedExtractor(),
        ),
        configProvider = { settingsProvider().toExtractionConfig() },
    ),
    private val onEntryCreated: (ScheduledEntryEntity) -> Unit = {},
    private val gatekeeperRulesProvider: () -> List<GatekeeperRule> = { emptyList() },
) {
    companion object {
        private const val DEFAULT_UNSPECIFIED_DELAY_MS = 2 * 60 * 60 * 1000L // +2 hours fallback

        private fun buildSignalSourceUri(signal: CapturedSignalEntity): String? {
            return when (signal.packageName) {
                "sms.inbox.observer", "sms.sent.observer", "com.google.android.apps.messaging" -> {
                    val digits = signal.sender.filter { it.isDigit() || it == '+' }
                    if (digits.length >= 6) "sms:$digits" else "sms:"
                }
                else -> null
            }
        }

        fun createWithOnDeviceBrain(
            context: Context,
            database: HandledDatabase,
            settingsProvider: () -> HandledSettings,
            onEntryCreated: (ScheduledEntryEntity) -> Unit = {},
        ): SignalExtractionPipeline {
            val rules = RuleBasedExtractor()
            val gateStore = AttentionGatekeeperStore(context.applicationContext)
            val modelExtractor = OnDeviceModelExtractor.createDefault(
                context = context,
                isFeatureEnabled = { settingsProvider().useOnDeviceModel },
                fallback = rules,
                fewShotProvider = { sourceApp ->
                    val recent = database.extractionLogDao().getAll()
                    PrecisionAnalytics.selectFewShotExamples(recent, sourceApp)
                },
            )
            val router = ExtractionEngineRouter(
                ruleBasedExtractor = rules,
                onDeviceModelExtractor = modelExtractor,
                configProvider = { settingsProvider().toExtractionConfig() },
            )
            return SignalExtractionPipeline(
                database = database,
                settingsProvider = settingsProvider,
                engine = router,
                onEntryCreated = onEntryCreated,
                gatekeeperRulesProvider = { gateStore.currentRules() },
            )
        }
    }
    suspend fun processSignal(signal: CapturedSignalEntity): ExtractionOutcome {
        val settings = settingsProvider()
        val config = settings.toExtractionConfig()
        val input = SignalInput(
            id = signal.id,
            packageName = signal.packageName,
            title = signal.title,
            sender = if (signal.isSelf) "Self" else signal.sender,
            text = signal.text,
            postedAt = signal.postedAt,
            isGroup = signal.isGroup,
            isSelf = signal.isSelf,
        )

        val rawCandidate = engine.extract(input, nowMillis = signal.postedAt)
        val now = System.currentTimeMillis()

        // Prompt P1 #1-#2: Apply deterministic trust weight from 30-day extraction_log BEFORE the 0.80/0.40 gates.
        val recentLogs = runCatching { database.extractionLogDao().getAll() }.getOrDefault(emptyList())
        val trustModel = PrecisionAnalytics.buildTrustModel(recentLogs, nowMillis = now)
        val trustAdjusted = PrecisionAnalytics.applyTrustWeight(
            baseConfidence = rawCandidate.clampedConfidence,
            signal = input,
            trustModel = trustModel,
        )
        val trustNote = if (kotlin.math.abs(trustAdjusted.appliedWeight) >= 0.005f) {
            String.format(Locale.US, " · trust %+.2f", trustAdjusted.appliedWeight)
        } else {
            ""
        }
        val candidate = rawCandidate.copy(
            confidence = trustAdjusted.adjustedConfidence,
            reasoning = "${rawCandidate.reasoning}$trustNote",
        )
        val tier = config.classify(candidate.clampedConfidence)

        // Prompt P2 #1: General attention triage (NOW / TODAY / BACKGROUND) with user rules before trust model.
        val triageDecision = AttentionGatekeeper.triage(
            input = TriageInput(
                sourceApp = signal.packageName,
                sender = signal.sender.ifBlank { signal.title },
                text = signal.text,
                confidence = candidate.clampedConfidence,
                dueMillis = candidate.dateTime,
            ),
            rules = gatekeeperRulesProvider(),
            senderTrustWeight = trustAdjusted.appliedWeight,
            nowMillis = now,
        )

        // Prompt P3 #2: Catch commitments the OTHER party made to the user ("Owed to you").
        val owedCandidate = AnticipatorEngine.detectOwedCommitment(
            sender = signal.sender.ifBlank { signal.title },
            text = signal.text,
            postedAtMillis = signal.postedAt,
            isSelf = signal.isSelf,
        )

        // When silent mode is enabled ("ask before scheduling" == false), provisional items
        // are auto-confirmed silently rather than raising one-tap questions.
        val resolvedStatus = when {
            tier == AutonomyTier.AUTO_CONFIRM -> ScheduledEntryEntity.STATUS_CONFIRMED
            tier == AutonomyTier.PROVISIONAL_ASK ->
                if (settings.askBeforeScheduling) {
                    ScheduledEntryEntity.STATUS_PROVISIONAL
                } else {
                    ScheduledEntryEntity.STATUS_CONFIRMED
                }
            owedCandidate != null -> ScheduledEntryEntity.STATUS_CONFIRMED
            else -> null
        }

        val isQuietOwedOnly = resolvedStatus != null && tier == AutonomyTier.IGNORE && owedCandidate != null
        val effectivePriority = if (isQuietOwedOnly) TriagePriority.TODAY else triageDecision.priority

        val createdEntry = if (resolvedStatus != null) {
            val defaultWhen = if (isQuietOwedOnly) {
                owedCandidate!!.chaseDateMillis
            } else {
                candidate.dateTime ?: (signal.postedAt + DEFAULT_UNSPECIFIED_DELAY_MS)
            }
            val resolvedTitle = if (isQuietOwedOnly) {
                "Follow up: ${owedCandidate!!.promiseSummary.take(64)}"
            } else {
                candidate.action.ifBlank { "Commitment from ${candidate.person}" }
            }
            val existing = database.scheduledEntryDao().findActiveDuplicate(
                person = candidate.person,
                title = resolvedTitle,
                scheduledFor = defaultWhen,
            )
            if (existing != null) {
                existing
            } else {
                val entry = ScheduledEntryEntity(
                    title = resolvedTitle,
                    person = candidate.person,
                    scheduledFor = defaultWhen,
                    sourceSignalId = signal.id,
                    status = resolvedStatus,
                    reminderState = ScheduledEntryEntity.REMINDER_PENDING,
                    confidence = candidate.clampedConfidence,
                    createdAt = now,
                    updatedAt = now,
                    sourcePackage = signal.packageName,
                    senderIdentifier = signal.sender.ifBlank { signal.title },
                    sourceUri = buildSignalSourceUri(signal),
                    senderKey = signal.senderKey,
                    triagePriority = effectivePriority.key,
                    isOwedToYou = owedCandidate != null,
                    owedNudgeDraft = owedCandidate?.politeNudgeDraft,
                )
                val insertedId = database.scheduledEntryDao().insert(entry)
                entry.copy(id = insertedId)
            }
        } else {
            null
        }

        val logOutcome = when (resolvedStatus) {
            ScheduledEntryEntity.STATUS_CONFIRMED -> ExtractionLogEntity.OUTCOME_CONFIRMED
            ScheduledEntryEntity.STATUS_PROVISIONAL -> ExtractionLogEntity.OUTCOME_PROVISIONAL
            else -> ExtractionLogEntity.OUTCOME_IGNORED
        }

        val logId = database.extractionLogDao().insert(
            ExtractionLogEntity(
                signalId = signal.id,
                packageName = signal.packageName,
                sender = signal.sender,
                inputText = signal.text,
                engineName = candidate.engineName,
                candidatePerson = candidate.person,
                candidateAction = candidate.action,
                candidateDateTime = candidate.dateTime,
                confidence = candidate.clampedConfidence,
                tier = tier.name,
                outcome = logOutcome,
                reasoning = candidate.reasoning,
                scheduledEntryId = createdEntry?.id,
                createdAt = now,
            ),
        )

        database.capturedSignalDao().markProcessed(signal.id)

        if (createdEntry != null) {
            onEntryCreated(createdEntry)
        }

        return ExtractionOutcome(
            candidate = candidate,
            tier = tier,
            scheduledEntry = createdEntry,
            logId = logId,
        )
    }
}
