package com.macbernardsoft.handled.extract

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
data class GemmaExtractionPayload(
    val none: Boolean = false,
    val person: String? = null,
    val action: String? = null,
    @SerialName("date_iso") val dateIso: String? = null,
    @SerialName("time_iso") val timeIso: String? = null,
    val confidence: Float? = null,
    val reasoning: String? = null,
)

/**
 * Prompt R1: Strict JSON system instruction, 6 Nigerian phrasing few-shot examples,
 * and kotlinx.serialization parser for on-device Gemma 2 2B IT output.
 */
object GemmaPromptAndParser {
    const val ENGINE_NAME = "gemma_2_2b_it_int4"

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    fun buildPrompt(
        signal: SignalInput,
        zoneId: ZoneId = ZoneId.systemDefault(),
        userExamples: List<UserFewShotExample> = emptyList(),
    ): String {
        val postedZdt = Instant.ofEpochMilli(signal.postedAt).atZone(zoneId)
        val dateStr = DateTimeFormatter.ofPattern("yyyy-MM-dd (EEEE)", Locale.US).format(postedZdt)
        val timeStr = DateTimeFormatter.ofPattern("HH:mm", Locale.US).format(postedZdt)
        val tzName = zoneId.id
        val senderLabel = if (signal.isSelf) "Self (user's own outgoing message)" else signal.sender.ifBlank { signal.title }

        // Prompt P1 #3: Prepend up to 8 real past user examples from the same source app (capped at 8).
        val cappedUserExamples = userExamples.take(PrecisionAnalytics.MAX_USER_FEW_SHOT_EXAMPLES)
        val userMemoryBlock = if (cappedUserExamples.isEmpty()) {
            ""
        } else {
            val dateFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US).withZone(zoneId)
            val timeFmt = DateTimeFormatter.ofPattern("HH:mm", Locale.US).withZone(zoneId)
            buildString {
                appendLine("User's past decisions in this app (learn their phrasing & habits):")
                cappedUserExamples.forEachIndexed { idx, ex ->
                    val sanitizedText = ex.text.replace("\"", "'")
                    if (ex.label == "VETOED") {
                        appendLine("U${idx + 1}) Sender: ${ex.sender} | Message: \"$sanitizedText\" -> VETOED: {\"none\":true}")
                    } else {
                        val dIso = ex.editedTimeMillis?.let { dateFmt.format(Instant.ofEpochMilli(it)) } ?: "unknown"
                        val tIso = ex.editedTimeMillis?.let { timeFmt.format(Instant.ofEpochMilli(it)) } ?: "09:00"
                        appendLine("U${idx + 1}) Sender: ${ex.sender} | Message: \"$sanitizedText\" -> ACCEPTED: {\"person\":\"${ex.sender}\",\"action\":\"${ex.action.replace("\"", "'")}\",\"date_iso\":\"$dIso\",\"time_iso\":\"$tIso\",\"confidence\":0.90}")
                    }
                }
                appendLine()
            }
        }

        return """
<start_of_turn>user
You are Handled's on-device scheduling extractor. Return ONLY valid JSON — no prose, no markdown, no code fences.
Schema when a commitment, meeting, call, reminder, or deadline exists:
{"person":"string","action":"short title","date_iso":"YYYY-MM-DD","time_iso":"HH:mm","confidence":0.0,"reasoning":"one short clause"}
Schema when there is NO commitment (greeting, reaction, spam, OTP):
{"none":true}

Resolve relative dates against Reference Now. Confidence is 0.0 to 1.0.

${userMemoryBlock}Examples (Reference Now: 2026-12-02 (Wednesday) 10:00 Africa/Lagos):
1) Sender: Tunde | Message: "make we see tomorrow 4pm"
{"person":"Tunde","action":"Meet Tunde","date_iso":"2026-12-03","time_iso":"16:00","confidence":0.92,"reasoning":"Clear plan to meet tomorrow at 4pm"}

2) Sender: Chidi | Message: "I go call you by 12"
{"person":"Chidi","action":"Call with Chidi","date_iso":"2026-12-02","time_iso":"12:00","confidence":0.88,"reasoning":"Direct promise to call at 12:00"}

3) Sender: Ada | Message: "check on me next week"
{"person":"Ada","action":"Check on Ada","date_iso":"2026-12-09","time_iso":"10:00","confidence":0.62,"reasoning":"Soft follow-up next week without exact time"}

4) Sender: Emeka | Message: "meeting don shift to Friday"
{"person":"Emeka","action":"Rescheduled meeting with Emeka","date_iso":"2026-12-04","time_iso":"09:00","confidence":0.86,"reasoning":"Meeting moved explicitly to Friday"}

5) Sender: Bola | Message: "abeg remind me about the payment on Monday"
{"person":"Bola","action":"Payment reminder for Bola","date_iso":"2026-12-07","time_iso":"09:00","confidence":0.91,"reasoning":"Explicit reminder request for Monday"}

6) Sender: Kunle | Message: "Good morning bro, how far?"
{"none":true}

Now extract from this message:
Reference Now: $dateStr $timeStr $tzName
Sender: $senderLabel
Message: "${signal.text.trim().replace("\"", "'")}"
JSON:
<end_of_turn>
<start_of_turn>model
""".trimIndent()
    }

    /**
     * Parses raw Gemma text output into a [CommitmentCandidate].
     * Returns `null` on malformed/unparseable JSON so the router safely falls back to RuleBasedExtractor.
     */
    fun parseResponse(
        rawOutput: String,
        signal: SignalInput,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): CommitmentCandidate? {
        val jsonBlock = extractJsonObject(rawOutput) ?: return null
        val payload = runCatching {
            json.decodeFromString<GemmaExtractionPayload>(jsonBlock)
        }.getOrNull() ?: return null

        val fallbackPerson = if (signal.isSelf) {
            "Self"
        } else {
            signal.sender.trim().ifEmpty { signal.title.trim().ifEmpty { "Unknown" } }
        }

        if (payload.none) {
            return CommitmentCandidate(
                person = fallbackPerson,
                action = signal.text.trim().take(72),
                dateTime = null,
                sourceSignalId = signal.id,
                confidence = 0.05f,
                reasoning = payload.reasoning?.takeIf { it.isNotBlank() }
                    ?: "Gemma 2 2B IT classified message as non-commitment.",
                engineName = ENGINE_NAME,
            )
        }

        val action = payload.action?.trim().orEmpty()
        val rawConf = payload.confidence
        if (action.isEmpty() || rawConf == null || rawConf.isNaN()) {
            return null
        }

        val resolvedMillis = resolveDateTimeMillis(
            dateIso = payload.dateIso,
            timeIso = payload.timeIso,
            postedAtMillis = signal.postedAt,
            zoneId = zoneId,
        )

        val adjustedConfidence = if (signal.isSelf && rawConf >= 0.30f) {
            (rawConf + RuleBasedExtractor.SELF_AUTHORED_CONFIDENCE_BONUS).coerceIn(0f, 1f)
        } else {
            rawConf.coerceIn(0f, 1f)
        }

        val person = if (signal.isSelf) {
            "Self"
        } else {
            payload.person?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackPerson
        }

        val baseReason = payload.reasoning?.trim()?.takeIf { it.isNotEmpty() }
            ?: "Extracted on-device by Gemma 2 2B IT."
        val fullReason = if (signal.isSelf && !baseReason.contains("+0.10")) {
            "$baseReason; self-authored plan (+0.10)"
        } else {
            baseReason
        }

        return CommitmentCandidate(
            person = person,
            action = action.take(72),
            dateTime = resolvedMillis,
            sourceSignalId = signal.id,
            confidence = adjustedConfidence,
            reasoning = fullReason,
            engineName = ENGINE_NAME,
        )
    }

    internal fun extractJsonObject(raw: String): String? {
        val trimmed = raw.trim()
        val start = trimmed.indexOf('{')
        if (start < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until trimmed.length) {
            val ch = trimmed[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (ch == '\\' && inString) {
                escaped = true
                continue
            }
            if (ch == '"') {
                inString = !inString
                continue
            }
            if (!inString) {
                if (ch == '{') depth++
                else if (ch == '}') {
                    depth--
                    if (depth == 0) {
                        return trimmed.substring(start, i + 1)
                    }
                }
            }
        }
        return null
    }

    private fun resolveDateTimeMillis(
        dateIso: String?,
        timeIso: String?,
        postedAtMillis: Long,
        zoneId: ZoneId,
    ): Long? {
        val postedZdt = Instant.ofEpochMilli(postedAtMillis).atZone(zoneId)
        val parsedDate = dateIso?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
            runCatching { LocalDate.parse(raw) }.getOrNull()
        }
        val parsedTime = timeIso?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
            runCatching { LocalTime.parse(raw) }.getOrNull()
                ?: runCatching { LocalTime.parse(raw, DateTimeFormatter.ofPattern("H:mm")) }.getOrNull()
        }
        if (parsedDate == null && parsedTime == null) return null

        var targetDate = parsedDate ?: postedZdt.toLocalDate()
        val targetTime = parsedTime ?: LocalTime.of(9, 0)
        var targetZdt = ZonedDateTime.of(targetDate, targetTime, zoneId)
        if (parsedDate == null && targetZdt.isBefore(postedZdt)) {
            targetDate = targetDate.plusDays(1)
            targetZdt = ZonedDateTime.of(targetDate, targetTime, zoneId)
        }
        return targetZdt.toInstant().toEpochMilli()
    }
}
