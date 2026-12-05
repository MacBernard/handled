package com.macbernardsoft.handled.extract

import com.macbernardsoft.handled.data.HandledDatabaseMigrations
import com.macbernardsoft.handled.signals.ConversationMessageInput
import com.macbernardsoft.handled.signals.NotificationFilter
import com.macbernardsoft.handled.signals.RawNotificationInput
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * JVM unit tests covering Dec 2 field-test fixes (Prompts H1, H2, H3).
 */
class FieldTestFixesTest {
    private val utc = ZoneId.of("UTC")
    private val allowed = setOf("com.whatsapp", "org.telegram.messenger", "com.facebook.orca")

    @Test
    fun h3MigrationsCoverCompleteContinuousChainFromV1ToV13() {
        val migrations = HandledDatabaseMigrations.ALL_MIGRATIONS
        assertEquals(12, migrations.size)
        for (i in migrations.indices) {
            assertEquals(i + 1, migrations[i].startVersion)
            assertEquals(i + 2, migrations[i].endVersion)
        }
    }

    @Test
    fun h1DetectsSelfMessagesFromMessagingStyleAndYouTitlePrefix() {
        val styleInput = RawNotificationInput(
            packageName = "com.whatsapp",
            postTime = 1_796_200_000_000L,
            isOngoing = false,
            isForegroundService = false,
            isNoClear = false,
            isGroupSummary = false,
            hasProgress = false,
            isMedia = false,
            isSilent = false,
            title = "Exec Team",
            selfDisplayName = "Benedict",
            conversationTitle = "Exec Team",
            messagingPersonName = null,
            latestMessageSender = "Benedict",
            latestMessageText = "Meeting with Emeka at 4pm",
            messagingMessages = listOf(
                ConversationMessageInput(sender = "Ada", text = "When are we syncing?", timestamp = 1_796_200_000_000L, isSelf = false),
                ConversationMessageInput(sender = "Benedict", text = "Meeting with Emeka at 4pm", timestamp = 1_796_200_005_000L, isSelf = false),
            ),
            bigText = null,
            text = null,
            textLines = emptyList(),
            isGroupConversation = true,
        )

        val parsed = NotificationFilter.filterAndParseAll(styleInput, allowed)
        assertEquals(2, parsed.size)
        assertFalse(parsed[0].isSelf)
        assertEquals("Ada", parsed[0].sender)
        assertTrue(parsed[1].isSelf)
        assertEquals("Self", parsed[1].sender)

        val prefixInput = styleInput.copy(
            title = "You: Call Emeka at 4pm",
            selfDisplayName = null,
            conversationTitle = null,
            latestMessageSender = null,
            latestMessageText = null,
            messagingMessages = emptyList(),
            text = "Call Emeka at 4pm",
            isGroupConversation = false,
        )
        val parsedPrefix = NotificationFilter.filterAndParse(prefixInput, allowed)
        assertNotNull(parsedPrefix)
        assertTrue(parsedPrefix!!.isSelf)
        assertEquals("Self", parsedPrefix.sender)
    }

    @Test
    fun h1AppliesPlusTenPercentConfidenceBoostForSelfAuthoredCommitments() = runTest {
        val extractor = RuleBasedExtractor(zoneId = utc)
        val now = ZonedDateTime.of(2026, 12, 2, 10, 0, 0, 0, utc).toInstant().toEpochMilli()

        val incomingSignal = SignalInput(
            id = 1L,
            packageName = "com.whatsapp",
            title = "Emeka",
            sender = "Emeka",
            text = "Meeting with Emeka at 4pm",
            postedAt = now,
            isGroup = false,
            isSelf = false,
        )
        val selfSignal = incomingSignal.copy(
            id = 2L,
            sender = "Self",
            isSelf = true,
        )

        val incomingResult = extractor.extract(incomingSignal, nowMillis = now)
        val selfResult = extractor.extract(selfSignal, nowMillis = now)

        assertEquals(
            (incomingResult.confidence + RuleBasedExtractor.SELF_AUTHORED_CONFIDENCE_BONUS).coerceAtMost(1f),
            selfResult.confidence,
            0.001f,
        )
        assertTrue(selfResult.reasoning.contains("+0.10"))
    }
}
