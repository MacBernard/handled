package com.macbernardsoft.handled.records

import com.macbernardsoft.handled.data.CapturedSignalEntity
import com.macbernardsoft.handled.data.ExpenseEntity
import com.macbernardsoft.handled.data.ExtractionLogEntity
import com.macbernardsoft.handled.data.ScheduledEntryEntity
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime
import javax.crypto.spec.SecretKeySpec

class RecordsModuleTest {
    private val utc = ZoneId.of("UTC")

    @Test
    fun parsesReceiptMerchantTotalCurrencyDateAndCategory() {
        val raw = """
            RECEIPT
            Terra Kulture Cafe
            Date: 2026-12-01
            Jollof & Grilled Fish     ₦8,500.00
            Fresh Juice               ₦2,000.00
            Subtotal                  ₦10,500.00
            VAT                       ₦787.50
            GRAND TOTAL               ₦11,287.50
            Thank you for visiting!
        """.trimIndent()

        val parsed = ReceiptParser.parse(raw, zoneId = utc)
        assertEquals("Terra Kulture Cafe", parsed.merchant)
        assertEquals(1_128_750L, parsed.amountCents)
        assertEquals("NGN", parsed.currency)
        assertEquals("Meals", parsed.categoryGuess)
        val parsedDate = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(parsed.expenseDateMillis), utc)
        assertEquals(2026, parsedDate.year)
        assertEquals(12, parsedDate.monthValue)
        assertEquals(1, parsedDate.dayOfMonth)
    }

    @Test
    fun summarizesMonthlyExpensesAndFormatsCsvAndJson() {
        val dec1 = ZonedDateTime.of(2026, 12, 1, 12, 0, 0, 0, utc).toInstant().toEpochMilli()
        val dec2 = ZonedDateTime.of(2026, 12, 2, 12, 0, 0, 0, utc).toInstant().toEpochMilli()
        val expenses = listOf(
            ExpenseEntity(
                id = 1,
                merchant = "Cafe, Victoria Island",
                amountCents = 450_000L,
                currency = "NGN",
                expenseDateMillis = dec1,
                category = "Meals",
                notes = "Client lunch",
                createdAt = dec1,
            ),
            ExpenseEntity(
                id = 2,
                merchant = "Uber Ride",
                amountCents = 250_000L,
                currency = "NGN",
                expenseDateMillis = dec2,
                category = "Transport",
                createdAt = dec2,
            ),
        )

        val monthly = ReceiptParser.summarizeMonthly(expenses, utc)
        assertEquals(1, monthly.size)
        assertEquals(700_000L, monthly.single().currencyTotalsCents["NGN"])
        assertEquals(2, monthly.single().count)

        val csv = RecordsExporter.formatExpensesCsv(expenses, utc)
        assertTrue(csv.contains("\"Cafe, Victoria Island\""))
        assertTrue(csv.contains("4500.00"))

        val json = RecordsExporter.formatExpensesJson(expenses, utc)
        assertTrue(json.contains("\"export_type\": \"handled_expenses\""))
        assertTrue(json.contains("\"Uber Ride\""))
    }

    @Test
    fun encryptsAndDecryptsVaultPayloadsWithAesGcm() {
        val keyBytes = ByteArray(32) { (it + 7).toByte() }
        val keySpec = SecretKeySpec(keyBytes, "AES")
        val plain = "Confidential contract PDF bytes 12345".toByteArray(Charsets.UTF_8)

        val enc1 = VaultStorageManager.encryptBytes(plain, keySpec)
        val enc2 = VaultStorageManager.encryptBytes(plain, keySpec)

        assertFalse(enc1.contentEquals(plain))
        assertFalse(enc1.contentEquals(enc2)) // Unique random IV each time
        assertArrayEquals(plain, VaultStorageManager.decryptBytes(enc1, keySpec))
        assertArrayEquals(plain, VaultStorageManager.decryptBytes(enc2, keySpec))
    }

    @Test
    fun buildsWeeklyDigestWithUnansweredUnsentAndFlagOnlyBills() {
        val now = ZonedDateTime.of(2026, 12, 6, 18, 0, 0, 0, utc).toInstant().toEpochMilli()
        val entries = listOf(
            ScheduledEntryEntity(
                id = 1L,
                title = "Call landlord",
                person = "Mr. Obi",
                scheduledFor = now + 3_600_000L,
                sourceSignalId = 1L,
                status = ScheduledEntryEntity.STATUS_PROVISIONAL,
                createdAt = now - 7_200_000L,
            ),
            ScheduledEntryEntity(
                id = 2L,
                title = "Send contract",
                person = "Ada",
                scheduledFor = now - 86_400_000L,
                sourceSignalId = 2L,
                status = ScheduledEntryEntity.STATUS_CONFIRMED,
                createdAt = now - 172_800_000L,
            ),
        )
        val logs = listOf(
            ExtractionLogEntity(
                id = 10L,
                signalId = null,
                packageName = "com.whatsapp",
                sender = "Ada",
                inputText = "Draft never sent",
                engineName = "communication-draft-v1",
                candidatePerson = "Ada",
                candidateAction = "Send contract",
                candidateDateTime = now,
                confidence = 1f,
                tier = "DRAFT",
                outcome = ExtractionLogEntity.OUTCOME_DRAFT_DISCARDED,
                reasoning = "Discarded",
                scheduledEntryId = 2L,
                draftChannel = "email",
                draftOutcome = "discarded",
                createdAt = now - 3_600_000L,
            ),
        )
        val signals = listOf(
            CapturedSignalEntity(
                id = 50L,
                packageName = "com.whatsapp",
                title = "Estate Office",
                sender = "Estate Office",
                text = "Reminder: December service charge invoice of ₦45,000 is due Friday.",
                postedAt = now - 10_000L,
                isGroup = false,
            ),
            CapturedSignalEntity(
                id = 51L,
                packageName = "com.whatsapp",
                title = "Mom",
                sender = "Mom",
                text = "Good morning, hope you slept well!",
                postedAt = now - 5_000L,
                isGroup = false,
            ),
        )

        val digest = WeeklyDigestAnalyzer.buildDigest(entries, logs, signals, nowMillis = now)
        assertEquals(2, digest.unansweredCommitments.size)
        assertEquals(1, digest.unsentDrafts.size)
        assertEquals(1, digest.billFlags.size)
        assertTrue(digest.billFlags.single().isFlagOnly)
        assertEquals("₦45,000", digest.billFlags.single().detectedAmount)
    }

    @Test
    fun schedulesNextSundayEveningDigestCorrectly() {
        val fridayNoon = ZonedDateTime.of(2026, 12, 4, 12, 0, 0, 0, utc)
        val delayMs = WeeklyDigestScheduler.computeDelayUntilNextSundayEveningMs(fridayNoon)
        val expectedHours = 2 * 24 + 6 // Friday 12:00 -> Sunday 18:00 = 54 hours
        assertEquals(expectedHours * 3_600_000L, delayMs)
    }
}
