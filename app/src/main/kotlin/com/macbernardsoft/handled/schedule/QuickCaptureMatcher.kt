package com.macbernardsoft.handled.schedule

import com.macbernardsoft.handled.data.CapturedSignalEntity
import java.util.Locale

/**
 * Matches a manually quick-captured entry back to the most likely recent captured signal
 * so missed extractions can be measured in `extraction_log`.
 */
object QuickCaptureMatcher {
    private val STOP_WORDS = setOf(
        "the", "and", "for", "with", "that", "this", "from", "will", "have", "about", "into",
        "your", "tomorrow", "today", "tonight",
    )

    fun findBestMatchingSignal(
        person: String,
        title: String,
        recentSignals: List<CapturedSignalEntity>,
    ): CapturedSignalEntity? {
        if (recentSignals.isEmpty()) return null
        val personLower = person.trim().lowercase(Locale.US)
        val titleTokens = tokenize(title)

        var bestSignal: CapturedSignalEntity? = null
        var bestScore = 0

        recentSignals.forEach { signal ->
            var score = 0
            val senderLower = signal.sender.trim().lowercase(Locale.US)
            val signalTitleLower = signal.title.trim().lowercase(Locale.US)

            if (personLower.length >= 2 &&
                (senderLower.contains(personLower) ||
                    personLower.contains(senderLower) ||
                    signalTitleLower.contains(personLower))
            ) {
                score += 4
            }

            val signalTokens = tokenize(signal.text)
            val overlap = titleTokens.intersect(signalTokens).size
            score += overlap * 2

            if (score > bestScore && score >= 2) {
                bestScore = score
                bestSignal = signal
            }
        }

        return bestSignal
    }

    private fun tokenize(text: String): Set<String> =
        text.lowercase(Locale.US)
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 3 && it !in STOP_WORDS }
            .toSet()
}
