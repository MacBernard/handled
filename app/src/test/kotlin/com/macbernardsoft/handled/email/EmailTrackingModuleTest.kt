package com.macbernardsoft.handled.email

import com.macbernardsoft.handled.comm.SourceDeepLinkResolver
import com.macbernardsoft.handled.comm.SourceKind
import com.macbernardsoft.handled.data.EmailDeadlineLeadMode
import com.macbernardsoft.handled.data.ScheduleSurfaceRepository
import com.macbernardsoft.handled.data.TodaySurfaceItem
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * JVM unit tests covering Prompts E1-E4:
 * - EmailClassifier three flags (UNANSWERED, ACTION_NEEDED, DEADLINE)
 * - Newsletter & no-reply exclusion from UNANSWERED
 * - Deadline parser (absolute dates, "by Friday", "within 48 hours", "end of month")
 * - Handled thread clears pending alarms
 * - Email deadline lead-time planner & E4 lock-screen/deep-link rules
 */
class EmailTrackingModuleTest {
    private val utc = ZoneId.of("UTC")
    // Wednesday, Dec 9, 2026 at 10:00 UTC
    private val refZdt = ZonedDateTime.of(2026, 12, 9, 10, 0, 0, 0, utc)
    private val refMillis = refZdt.toInstant().toEpochMilli()

    @Test
    fun classifierFlagsUnansweredActionNeededAndDeadlineAccurately() {
        val msg = RawEmailInput(
            messageId = "m1",
            threadId = "t1",
            fromAddress = "director@acme.com",
            fromName = "Ada Director",
            toAddress = "benedict@work.com",
            subject = "Action required: Sign Q4 contract by Friday",
            receivedAtMillis = refMillis,
            snippet = "Hi Benedict, please respond and confirm the signed PDF by Friday.",
            hasListUnsubscribe = false,
        )

        val res = EmailClassifier.classify(
            message = msg,
            userAddress = "benedict@work.com",
            sentThreadLatestReplyMillis = emptyMap(),
            nowMillis = refMillis,
            zoneId = utc,
        )
        assertFalse(res.isNewsletterOrNoReply)
        assertTrue(res.isUnanswered)
        assertTrue(res.isActionNeeded)
        assertTrue(res.hasDeadline)
        assertNotNull(res.deadlineMillis)

        // When Sent folder shows a user reply after receivedAt, UNANSWERED becomes false
        val afterReply = EmailClassifier.classify(
            message = msg,
            userAddress = "benedict@work.com",
            sentThreadLatestReplyMillis = mapOf("t1" to (refMillis + 600_000L)),
            nowMillis = refMillis + 900_000L,
            zoneId = utc,
        )
        assertFalse(afterReply.isUnanswered)
    }

    @Test
    fun classifierSkipsNewslettersAndNoReplyFromUnanswered() {
        val newsletter = RawEmailInput(
            messageId = "m2",
            threadId = "t2",
            fromAddress = "hello@substack.com",
            fromName = "Daily Digest",
            toAddress = "benedict@work.com",
            subject = "Weekly tech roundup — confirm your preferences",
            receivedAtMillis = refMillis,
            snippet = "Read this week's top stories.",
            hasListUnsubscribe = true,
        )
        val noReply = newsletter.copy(
            messageId = "m3",
            threadId = "t3",
            fromAddress = "no-reply@bank.example.com",
            hasListUnsubscribe = false,
        )

        val resNewsletter = EmailClassifier.classify(newsletter, "benedict@work.com", emptyMap(), refMillis, utc)
        assertTrue(resNewsletter.isNewsletterOrNoReply)
        assertFalse(resNewsletter.isUnanswered)

        val resNoReply = EmailClassifier.classify(noReply, "benedict@work.com", emptyMap(), refMillis, utc)
        assertTrue(resNoReply.isNewsletterOrNoReply)
        assertFalse(resNoReply.isUnanswered)
    }

    @Test
    fun deadlineParserHandlesAbsoluteByFridayWithin48HoursAndEndOfMonth() {
        // 1. Absolute ISO date (date-only -> end-of-day 23:59)
        val absIso = EmailClassifier.parseDeadline(
            subject = "Invoice due 2026-12-20",
            body = "Please settle before the due date.",
            referenceMillis = refMillis,
            zoneId = utc,
        )!!
        assertTrue(absIso.isDateOnly)
        val absIsoZdt = Instant.ofEpochMilli(absIso.deadlineMillis).atZone(utc)
        assertEquals(LocalDate.of(2026, 12, 20), absIsoZdt.toLocalDate())
        assertEquals(23, absIsoZdt.hour)
        assertEquals(59, absIsoZdt.minute)

        // 2. Absolute month-day with explicit clock time
        val absTime = EmailClassifier.parseDeadline(
            subject = "Board packet due Dec 18 at 5pm",
            body = "Upload slides on time.",
            referenceMillis = refMillis,
            zoneId = utc,
        )!!
        assertFalse(absTime.isDateOnly)
        val absTimeZdt = Instant.ofEpochMilli(absTime.deadlineMillis).atZone(utc)
        assertEquals(LocalDate.of(2026, 12, 18), absTimeZdt.toLocalDate())
        assertEquals(17, absTimeZdt.hour)

        // 3. "by Friday" (from Wed Dec 9 -> Fri Dec 11)
        val byFri = EmailClassifier.parseDeadline(
            subject = "Need your approval by Friday",
            body = "",
            referenceMillis = refMillis,
            zoneId = utc,
        )!!
        assertEquals(
            LocalDate.of(2026, 12, 11),
            Instant.ofEpochMilli(byFri.deadlineMillis).atZone(utc).toLocalDate(),
        )

        // 4. "within 48 hours" (exact +48h from refMillis)
        val within48 = EmailClassifier.parseDeadline(
            subject = "Confirm seat within 48 hours",
            body = "",
            referenceMillis = refMillis,
            zoneId = utc,
        )!!
        assertFalse(within48.isDateOnly)
        assertEquals(refMillis + (48L * 60L * 60L * 1000L), within48.deadlineMillis)

        // 5. "end of month" (Dec 2026 -> Dec 31, 2026 23:59)
        val eom = EmailClassifier.parseDeadline(
            subject = "Annual tax filing due end of month",
            body = "",
            referenceMillis = refMillis,
            zoneId = utc,
        )!!
        val eomZdt = Instant.ofEpochMilli(eom.deadlineMillis).atZone(utc)
        assertEquals(LocalDate.of(2026, 12, 31), eomZdt.toLocalDate())
        assertEquals(23, eomZdt.hour)
        assertEquals(59, eomZdt.minute)
    }

    @Test
    fun handledThreadMarksDbAndClearsPendingAlarm() = runTest {
        var dbMarkedHandled = false
        val cancelledIds = mutableListOf<Long>()
        val fakeCanceller = object : EmailAlarmCanceller {
            override fun cancelAllAlarmsForEntry(entryId: Long) {
                cancelledIds += entryId
            }
        }

        val cleared = EmailHandledStateCoordinator.markHandledAndClearAlarms(
            isAlreadyHandled = false,
            scheduledEntryId = 777L,
            onMarkDbHandled = { dbMarkedHandled = true },
            alarmCanceller = fakeCanceller,
        )

        assertTrue(cleared)
        assertTrue(dbMarkedHandled)
        assertEquals(listOf(777L), cancelledIds)
    }

    @Test
    fun deadlineAlarmPlannerAndE4LockScreenPrivacyWorkCorrectly() {
        val due = refMillis + (120L * 60_000L) // 2 hours ahead
        assertEquals(listOf(15), EmailDeadlineAlarmPlanner.computeTriggers(due, EmailDeadlineLeadMode.MIN_15, refMillis).map { it.offsetMinutes })
        assertEquals(listOf(30), EmailDeadlineAlarmPlanner.computeTriggers(due, EmailDeadlineLeadMode.MIN_30, refMillis).map { it.offsetMinutes })
        assertEquals(listOf(60), EmailDeadlineAlarmPlanner.computeTriggers(due, EmailDeadlineLeadMode.MIN_60, refMillis).map { it.offsetMinutes })
        assertEquals(listOf(30, 15), EmailDeadlineAlarmPlanner.computeTriggers(due, EmailDeadlineLeadMode.BOTH_30_15, refMillis).map { it.offsetMinutes })

        // E4 source classification & lock screen privacy (mail glyph + subject + time ONLY)
        assertEquals(SourceKind.EMAIL, SourceDeepLinkResolver.classifySource("email.gmail"))
        assertEquals(SourceKind.EMAIL, SourceDeepLinkResolver.classifySource("email.outlook"))
        assertEquals(SourceKind.EMAIL, SourceDeepLinkResolver.classifySource("email.imap"))

        val emailItem = TodaySurfaceItem(
            id = 5L,
            title = "Deadline: Submit Q4 report",
            scheduledFor = due,
            location = "Secret body snippet must never appear",
            confidence = 0.90f,
            isHighConfidence = true,
            isEmail = true,
        )
        val lockLine = ScheduleSurfaceRepository.formatLockScreenLine(emailItem, utc)
        assertTrue(lockLine.contains("✉ Deadline: Submit Q4 report"))
        assertFalse(lockLine.contains("Secret body snippet"))
    }
}
