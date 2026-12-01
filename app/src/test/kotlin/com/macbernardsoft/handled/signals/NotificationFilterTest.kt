package com.macbernardsoft.handled.signals

import com.macbernardsoft.handled.data.AllowlistDefaults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationFilterTest {
    private val defaultAllowed = setOf(
        "com.whatsapp",
        "com.whatsapp.w4b",
        "com.google.android.apps.messaging",
        "org.telegram.messenger",
        "com.facebook.orca",
        "org.thoughtcrime.securesms",
    )

    private fun baseInput(
        packageName: String = "com.whatsapp",
        title: String? = "Mom",
        subText: String? = null,
        text: String? = "I'll come by 4",
        isOngoing: Boolean = false,
        isForegroundService: Boolean = false,
        isNoClear: Boolean = false,
        isGroupSummary: Boolean = false,
        hasProgress: Boolean = false,
        isMedia: Boolean = false,
        isSilent: Boolean = false,
        conversationTitle: String? = null,
        messagingPersonName: String? = null,
        latestMessageSender: String? = null,
        latestMessageText: String? = null,
        messagingMessages: List<ConversationMessageInput> = emptyList(),
        bigText: String? = null,
        textLines: List<String> = emptyList(),
        isGroupConversation: Boolean = false,
    ) = RawNotificationInput(
        packageName = packageName,
        postTime = 1_700_000_000_000L,
        isOngoing = isOngoing,
        isForegroundService = isForegroundService,
        isNoClear = isNoClear,
        isGroupSummary = isGroupSummary,
        hasProgress = hasProgress,
        isMedia = isMedia,
        isSilent = isSilent,
        title = title,
        subText = subText,
        conversationTitle = conversationTitle,
        messagingPersonName = messagingPersonName,
        latestMessageSender = latestMessageSender,
        latestMessageText = latestMessageText,
        messagingMessages = messagingMessages,
        bigText = bigText,
        text = text,
        textLines = textLines,
        isGroupConversation = isGroupConversation,
    )

    @Test
    fun allowsDirectWhatsAppMessage() {
        val parsed = NotificationFilter.filterAndParse(baseInput(), defaultAllowed)
        assertNotNull(parsed)
        assertEquals("com.whatsapp", parsed!!.packageName)
        assertEquals("Mom", parsed.sender)
        assertEquals("Mom", parsed.title)
        assertEquals("I'll come by 4", parsed.text)
        assertFalse(parsed.isGroup)
    }

    @Test
    fun rejectsNonAllowlistedPackageAndSelf() {
        assertNull(NotificationFilter.filterAndParse(baseInput(packageName = "com.instagram.android"), defaultAllowed))
        assertNull(NotificationFilter.filterAndParse(baseInput(packageName = "com.macbernardsoft.handled"), defaultAllowed + "com.macbernardsoft.handled"))
    }

    @Test
    fun rejectsOngoingProgressMediaSilentAndGroupSummary() {
        assertNull(NotificationFilter.filterAndParse(baseInput(isOngoing = true), defaultAllowed))
        assertNull(NotificationFilter.filterAndParse(baseInput(isForegroundService = true), defaultAllowed))
        assertNull(NotificationFilter.filterAndParse(baseInput(isNoClear = true), defaultAllowed))
        assertNull(NotificationFilter.filterAndParse(baseInput(hasProgress = true), defaultAllowed))
        assertNull(NotificationFilter.filterAndParse(baseInput(isMedia = true), defaultAllowed))
        assertNull(NotificationFilter.filterAndParse(baseInput(isSilent = true), defaultAllowed))
        assertNull(NotificationFilter.filterAndParse(baseInput(isGroupSummary = true), defaultAllowed))
    }

    @Test
    fun rejectsEmptyText() {
        assertNull(NotificationFilter.filterAndParse(baseInput(text = "   ", bigText = null), defaultAllowed))
    }

    @Test
    fun prefersMessagingPersonAndDetectsGroupConversation() {
        val parsed = NotificationFilter.filterAndParse(
            baseInput(
                title = "Family Chat: Mom",
                conversationTitle = "Family Chat",
                latestMessageSender = "Mom",
                latestMessageText = "Dinner at 7 tomorrow",
                isGroupConversation = true,
            ),
            defaultAllowed,
        )
        assertNotNull(parsed)
        assertTrue(parsed!!.isGroup)
        assertEquals("Family Chat", parsed.title)
        assertEquals("Mom", parsed.sender)
        assertEquals("Dinner at 7 tomorrow", parsed.text)
    }

    @Test
    fun parsesColonGroupTitleFallback() {
        val parsed = NotificationFilter.filterAndParse(
            baseInput(
                title = "Project Team: Ada",
                text = "Send me the report on Monday",
            ),
            defaultAllowed,
        )
        assertNotNull(parsed)
        assertTrue(parsed!!.isGroup)
        assertEquals("Ada", parsed.sender)
    }

    @Test
    fun extractsAllPerSenderMessagesWithTimestampsFromMessagingStyle() {
        val t1 = 1_700_000_010_000L
        val t2 = 1_700_000_045_000L
        val messages = NotificationFilter.filterAndParseAll(
            baseInput(
                title = "Family Chat",
                conversationTitle = "Family Chat",
                isGroupConversation = true,
                messagingMessages = listOf(
                    ConversationMessageInput(sender = "Mom", text = "I'll drop by at 4pm today with the keys.", timestamp = t1),
                    ConversationMessageInput(sender = "Dad", text = "Also remember dinner at 7:30pm tomorrow at Mama Put.", timestamp = t2),
                ),
            ),
            defaultAllowed,
        )

        assertEquals(2, messages.size)
        assertEquals("Mom", messages[0].sender)
        assertEquals("I'll drop by at 4pm today with the keys.", messages[0].text)
        assertEquals(t1, messages[0].postedAt)
        assertTrue(messages[0].isGroup)

        assertEquals("Dad", messages[1].sender)
        assertEquals("Also remember dinner at 7:30pm tomorrow at Mama Put.", messages[1].text)
        assertEquals(t2, messages[1].postedAt)
        assertTrue(messages[1].isGroup)
    }

    @Test
    fun prefersFullBigTextOverTruncatedTextPreview() {
        val fullBody = "Hey, just confirming our board review tomorrow at 5:00pm in the main conference room. Please bring the Q4 deck."
        val parsed = NotificationFilter.filterAndParse(
            baseInput(
                title = "Ada",
                text = "Hey, just confirming our board review...",
                bigText = fullBody,
            ),
            defaultAllowed,
        )

        assertNotNull(parsed)
        assertEquals(fullBody, parsed!!.text)
    }

    @Test
    fun includesSignalInStaticAllowlistDefaults() {
        val signalPkg = "org.thoughtcrime.securesms"
        assertTrue(AllowlistDefaults.staticPackages.any { it.packageName == signalPkg && it.enabled })

        val parsed = NotificationFilter.filterAndParse(
            baseInput(
                packageName = signalPkg,
                title = "Ben",
                text = "Coffee tomorrow at 9am",
            ),
            AllowlistDefaults.staticPackages.map { it.packageName }.toSet(),
        )
        assertNotNull(parsed)
        assertEquals(signalPkg, parsed!!.packageName)
        assertEquals("Ben", parsed.sender)
    }
}
