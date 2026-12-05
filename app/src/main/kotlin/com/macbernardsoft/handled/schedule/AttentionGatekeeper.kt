package com.macbernardsoft.handled.schedule

import android.content.Context
import com.macbernardsoft.handled.data.CalendarEventEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale

/**
 * Prompt P2: Attention triage priority levels.
 * - NOW: may ring (alarm or instant heads-up)
 * - TODAY: joins 7 AM briefing and daily digest (no immediate ring)
 * - BACKGROUND: appears only in Records and Home's "Awaiting your reply" (ZERO notifications)
 */
enum class TriagePriority(val key: String, val label: String) {
    NOW("NOW", "Now"),
    TODAY("TODAY", "Today"),
    BACKGROUND("BACKGROUND", "Background");

    companion object {
        fun fromKey(key: String?): TriagePriority =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: TODAY
    }
}

@Serializable
enum class GateRuleKind(val label: String) {
    ALWAYS_INTERRUPT("Always interrupt"),
    NEVER_INTERRUPT("Never interrupt"),
}

@Serializable
enum class GateRuleMatchType(val label: String) {
    SENDER("Sender"),
    APP("App"),
    KEYWORD("Keyword"),
}

@Serializable
data class GatekeeperRule(
    val id: String,
    val kind: GateRuleKind,
    val matchType: GateRuleMatchType,
    val value: String,
)

data class TriageInput(
    val sourceApp: String,
    val sender: String,
    val text: String,
    val confidence: Float,
    val dueMillis: Long?,
    val isNewsletterOrNoReply: Boolean = false,
    val isActionNeeded: Boolean = false,
    val isOwedFollowUp: Boolean = false,
    val isRecurringRelationship: Boolean = false,
    val isOneTapAction: Boolean = false,
)

data class TriageDecision(
    val priority: TriagePriority,
    val reason: String,
    val overriddenByRule: GatekeeperRule? = null,
) {
    val mayNotifyNow: Boolean
        get() = priority == TriagePriority.NOW
}

/**
 * Prompt P2: Pure, deterministic, JVM-testable attention gatekeeper.
 * 1) Explicit user rules ("Always interrupt" / "Never interrupt") apply BEFORE the trust model.
 * 2) Otherwise combines urgency (deadline nearness), importance (P1 trust + relationship),
 *    and action cost to assign NOW, TODAY, or BACKGROUND.
 * 3) Provides calendar-based Mute-by-Context detection so non-alarm notifications batch silently
 *    while the user is currently in a meeting/event.
 */
object AttentionGatekeeper {
    private const val FOUR_HOURS_MS = 4L * 60L * 60L * 1000L
    private const val TWENTY_HOURS_MS = 20L * 60L * 60L * 1000L

    fun triage(
        input: TriageInput,
        rules: List<GatekeeperRule>,
        senderTrustWeight: Float = 0f,
        nowMillis: Long = System.currentTimeMillis(),
    ): TriageDecision {
        // 1. User explicit rules apply BEFORE trust model (Always interrupt checked first, then Never interrupt)
        val alwaysRule = rules.firstOrNull { it.kind == GateRuleKind.ALWAYS_INTERRUPT && matchesRule(it, input) }
        if (alwaysRule != null) {
            return TriageDecision(
                priority = TriagePriority.NOW,
                reason = "Always interrupt rule (${alwaysRule.matchType.label}: ${alwaysRule.value})",
                overriddenByRule = alwaysRule,
            )
        }
        val neverRule = rules.firstOrNull { it.kind == GateRuleKind.NEVER_INTERRUPT && matchesRule(it, input) }
        if (neverRule != null) {
            return TriageDecision(
                priority = TriagePriority.BACKGROUND,
                reason = "Never interrupt rule (${neverRule.matchType.label}: ${neverRule.value})",
                overriddenByRule = neverRule,
            )
        }

        // 2. Quiet suppression for newsletters, no-reply, strongly vetoed senders, or follow-up chases
        if (input.isNewsletterOrNoReply) {
            return TriageDecision(TriagePriority.BACKGROUND, "Newsletter or no-reply sender")
        }
        if (input.isOwedFollowUp) {
            return TriageDecision(TriagePriority.TODAY, "Quiet follow-up chase (Owed to you)")
        }
        if (senderTrustWeight <= -0.08f && input.confidence < 0.90f) {
            return TriageDecision(TriagePriority.BACKGROUND, "Low sender trust from past dismissals")
        }

        // 3. Urgency + Importance + Action cost scoring
        val timeUntilDue = input.dueMillis?.let { it - nowMillis }
        val isUrgentNow = timeUntilDue != null && timeUntilDue in (-30L * 60_000L)..FOUR_HOURS_MS
        val isImportant = senderTrustWeight >= 0.05f || input.isRecurringRelationship || input.confidence >= 0.80f

        return when {
            isUrgentNow && (input.confidence >= 0.40f || input.isActionNeeded) -> {
                TriageDecision(TriagePriority.NOW, "Urgent deadline or commitment within 4 hours")
            }
            input.confidence >= 0.80f && senderTrustWeight >= 0f -> {
                TriageDecision(TriagePriority.NOW, "High-confidence commitment from trusted source")
            }
            isImportant && input.isActionNeeded && input.isOneTapAction -> {
                TriageDecision(TriagePriority.NOW, "Important low-friction action requested")
            }
            input.confidence >= 0.40f || input.isActionNeeded -> {
                TriageDecision(TriagePriority.TODAY, "Queued for briefing & daily digest")
            }
            else -> {
                TriageDecision(TriagePriority.BACKGROUND, "Low urgency/confidence — held in background")
            }
        }
    }

    internal fun matchesRule(rule: GatekeeperRule, input: TriageInput): Boolean {
        val needle = rule.value.trim().lowercase(Locale.US)
        if (needle.isEmpty()) return false
        return when (rule.matchType) {
            GateRuleMatchType.SENDER -> input.sender.lowercase(Locale.US).contains(needle)
            GateRuleMatchType.APP -> input.sourceApp.lowercase(Locale.US).contains(needle)
            GateRuleMatchType.KEYWORD -> input.text.lowercase(Locale.US).contains(needle)
        }
    }

    /**
     * Prompt P2 #4: Mute by context — true when the user's calendar shows an active
     * non-all-day meeting/event right now. Non-alarm notifications batch silently until it ends;
     * only alarm-grade items break through.
     */
    fun isUserInActiveCalendarEvent(
        calendarEvents: List<CalendarEventEntity>,
        nowMillis: Long = System.currentTimeMillis(),
    ): Boolean {
        return calendarEvents.any { ev ->
            val duration = ev.endMillis - ev.startMillis
            duration in 1L until TWENTY_HOURS_MS &&
                nowMillis >= ev.startMillis &&
                nowMillis < ev.endMillis
        }
    }
}

class AttentionGatekeeperStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    private val _rules = MutableStateFlow(readRules())
    val rules: StateFlow<List<GatekeeperRule>> = _rules.asStateFlow()

    fun currentRules(): List<GatekeeperRule> = readRules().also { _rules.value = it }

    fun addRule(kind: GateRuleKind, matchType: GateRuleMatchType, value: String) {
        val clean = value.trim()
        if (clean.isEmpty()) return
        val existing = readRules()
        val duplicate = existing.any {
            it.kind == kind && it.matchType == matchType && it.value.equals(clean, ignoreCase = true)
        }
        if (duplicate) return
        val updated = existing + GatekeeperRule(
            id = "rule_${System.currentTimeMillis()}_${clean.hashCode()}",
            kind = kind,
            matchType = matchType,
            value = clean,
        )
        saveRules(updated)
    }

    fun removeRule(ruleId: String) {
        saveRules(readRules().filterNot { it.id == ruleId })
    }

    private fun readRules(): List<GatekeeperRule> {
        val raw = prefs.getString(KEY_RULES_JSON, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<GatekeeperRule>>(raw) }.getOrDefault(emptyList())
    }

    private fun saveRules(list: List<GatekeeperRule>) {
        prefs.edit().putString(KEY_RULES_JSON, json.encodeToString(list)).apply()
        _rules.value = list
    }

    companion object {
        private const val PREFS_NAME = "handled_gatekeeper_rules_prefs"
        private const val KEY_RULES_JSON = "rules_json"
    }
}
