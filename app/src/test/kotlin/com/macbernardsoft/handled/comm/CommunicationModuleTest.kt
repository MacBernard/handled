package com.macbernardsoft.handled.comm

import com.macbernardsoft.handled.data.ExtractionLogEntity
import com.macbernardsoft.handled.data.ExtractionLogExporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CommunicationModuleTest {
    private val sampleSeed = OutboundDraftSeed(
        activityId = 77L,
        activityTitle = "Board meeting",
        person = "Ada",
        startMillis = 1_796_220_000_000L,
        location = "Conference Room B",
        originalSignalText = "Board meeting by 5pm tomorrow in Conference Room B",
        sourcePackage = "com.whatsapp",
    )

    @Test
    fun composesEmailAndReplyDraftsWithContext() {
        val email = DraftComposer.compose(sampleSeed, DraftChannel.EMAIL)
        assertEquals("Ada", email.recipient)
        assertTrue(email.subject.contains("Board meeting"))
        assertTrue(email.body.contains("Hi Ada"))
        assertTrue(email.body.contains("Conference Room B"))

        val reply = DraftComposer.compose(sampleSeed, DraftChannel.REPLY)
        assertTrue(reply.body.contains("got your message"))
        assertTrue(reply.body.contains("Board meeting"))
    }

    @Test
    fun classifiesSentEditedAndDiscardedOutcomesAccurately() {
        assertEquals(
            DraftOutcome.SENT,
            DraftComposer.determineOutcome("Subj", "Subj", "Body text", "Body text ", handedOffToSystemIntent = true),
        )
        assertEquals(
            DraftOutcome.EDITED,
            DraftComposer.determineOutcome("Subj", "Subj", "Body text", "Body text updated", handedOffToSystemIntent = true),
        )
        assertEquals(
            DraftOutcome.DISCARDED,
            DraftComposer.determineOutcome("Subj", "Subj", "Body text", "Body text", handedOffToSystemIntent = false),
        )
    }

    @Test
    fun hashesRecipientDeterministicallyWithoutExposingPlaintext() {
        val h1 = DraftComposer.hashRecipient("Ada@Example.com")
        val h2 = DraftComposer.hashRecipient("  ada@example.com  ")
        val h3 = DraftComposer.hashRecipient("Ben")
        assertEquals(h1, h2)
        assertNotEquals(h1, h3)
        assertEquals(16, h1.length)
        assertFalse(h1.contains("ada"))
    }

    @Test
    fun exportsDraftFieldsInJsonlLog() {
        val hash = DraftComposer.hashRecipient("Ada")
        val log = ExtractionLogEntity(
            id = 10L,
            signalId = null,
            packageName = "com.whatsapp",
            sender = "Ada",
            inputText = "Confirming 5pm tomorrow",
            engineName = "communication-draft-v1",
            candidatePerson = "Ada",
            candidateAction = "Board meeting",
            candidateDateTime = 1_796_220_000_000L,
            confidence = 1.0f,
            tier = "DRAFT",
            outcome = ExtractionLogEntity.OUTCOME_DRAFT_EDITED,
            reasoning = "User edited reply draft.",
            scheduledEntryId = 77L,
            draftChannel = "reply",
            recipientHash = hash,
            draftedAt = 1_796_200_000_000L,
            draftOutcome = "edited",
            createdAt = 1_796_200_000_000L,
        )

        val jsonl = ExtractionLogExporter.formatAsJsonl(listOf(log))
        assertTrue(jsonl.contains("\"record_type\":\"draft\""))
        assertTrue(jsonl.contains("\"activity_id\":77"))
        assertTrue(jsonl.contains("\"channel\":\"reply\""))
        assertTrue(jsonl.contains("\"recipient_hash\":\"$hash\""))
        assertTrue(jsonl.contains("\"draft_outcome\":\"edited\""))
    }
}
