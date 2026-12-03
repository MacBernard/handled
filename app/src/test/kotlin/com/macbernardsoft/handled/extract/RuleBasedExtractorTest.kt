package com.macbernardsoft.handled.extract

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

class RuleBasedExtractorTest {
    private val zone = ZoneOffset.UTC
    // Tuesday, Dec 1, 2026 at 10:00 UTC
    private val fixedNowMillis: Long =
        LocalDateTime.of(2026, 12, 1, 10, 0).toInstant(zone).toEpochMilli()

    private val extractor = RuleBasedExtractor(zoneId = zone)
    private val config = ExtractionConfig()

    private fun signal(
        id: Long,
        sender: String,
        text: String,
        isGroup: Boolean = false,
    ) = SignalInput(
        id = id,
        packageName = "com.whatsapp",
        title = sender,
        sender = sender,
        text = text,
        postedAt = fixedNowMillis,
        isGroup = isGroup,
    )

    @Test
    fun sample01_illComeBy4_isProvisionalAt1600() = runTest {
        val result = extractor.extract(signal(1, "Mom", "I'll come by 4"), fixedNowMillis)
        assertEquals("Mom", result.person)
        assertEquals(AutonomyTier.PROVISIONAL_ASK, config.classify(result.confidence))
        assertNotNull(result.dateTime)
        val dt = Instant.ofEpochMilli(result.dateTime!!).atZone(zone)
        assertEquals(16, dt.hour)
        assertEquals(1, dt.dayOfMonth)
    }

    @Test
    fun sample02_meetingAt5Tomorrow_isAutoConfirmTomorrow1700() = runTest {
        val result = extractor.extract(signal(2, "David", "meeting at 5 tomorrow"), fixedNowMillis)
        assertEquals("David", result.person)
        assertEquals(AutonomyTier.AUTO_CONFIRM, config.classify(result.confidence))
        val dt = Instant.ofEpochMilli(result.dateTime!!).atZone(zone)
        assertEquals(2, dt.dayOfMonth)
        assertEquals(17, dt.hour)
    }

    @Test
    fun sample03_sendMeTheReportOnMonday_isActionableForMonday() = runTest {
        val result = extractor.extract(signal(3, "Boss", "send me the report on Monday"), fixedNowMillis)
        assertEquals("Boss", result.person)
        assertTrue(result.confidence >= 0.40f)
        val dt = Instant.ofEpochMilli(result.dateTime!!).atZone(zone)
        assertEquals(DayOfWeek.MONDAY, dt.dayOfWeek)
    }

    @Test
    fun sample04_happyBirthday_isIgnored() = runTest {
        val result = extractor.extract(signal(4, "Sarah", "happy birthday"), fixedNowMillis)
        assertEquals(AutonomyTier.IGNORE, config.classify(result.confidence))
        assertNull(result.dateTime)
    }

    @Test
    fun sample05_zoomCallTomorrowAt10am_isAutoConfirm() = runTest {
        val result = extractor.extract(signal(5, "Alex", "Zoom call tomorrow at 10am"), fixedNowMillis)
        assertEquals(AutonomyTier.AUTO_CONFIRM, config.classify(result.confidence))
        val dt = Instant.ofEpochMilli(result.dateTime!!).atZone(zone)
        assertEquals(2, dt.dayOfMonth)
        assertEquals(10, dt.hour)
    }

    @Test
    fun sample06_callMeTonight_isProvisionalTonight() = runTest {
        val result = extractor.extract(signal(6, "Dad", "call me tonight"), fixedNowMillis)
        assertEquals(AutonomyTier.PROVISIONAL_ASK, config.classify(result.confidence))
        val dt = Instant.ofEpochMilli(result.dateTime!!).atZone(zone)
        assertEquals(1, dt.dayOfMonth)
        assertEquals(19, dt.hour)
    }

    @Test
    fun sample07_dinnerTonightAt730pm_isAutoConfirm() = runTest {
        val result = extractor.extract(signal(7, "Tolu", "Dinner tonight at 7:30pm"), fixedNowMillis)
        assertEquals(AutonomyTier.AUTO_CONFIRM, config.classify(result.confidence))
        val dt = Instant.ofEpochMilli(result.dateTime!!).atZone(zone)
        assertEquals(19, dt.hour)
        assertEquals(30, dt.minute)
    }

    @Test
    fun sample08_nextSaturdayLunchAt1pm_isAutoConfirm() = runTest {
        val result = extractor.extract(signal(8, "Chidi", "Let's meet for lunch next Saturday at 1pm"), fixedNowMillis)
        assertEquals(AutonomyTier.AUTO_CONFIRM, config.classify(result.confidence))
        val dt = Instant.ofEpochMilli(result.dateTime!!).atZone(zone)
        assertEquals(DayOfWeek.SATURDAY, dt.dayOfWeek)
        assertEquals(13, dt.hour)
    }

    @Test
    fun sample09_weShouldSyncOnFriday_isProvisional() = runTest {
        val result = extractor.extract(signal(9, "Ngozi", "we should sync on Friday"), fixedNowMillis)
        assertEquals(AutonomyTier.PROVISIONAL_ASK, config.classify(result.confidence))
        val dt = Instant.ofEpochMilli(result.dateTime!!).atZone(zone)
        assertEquals(DayOfWeek.FRIDAY, dt.dayOfWeek)
    }

    @Test
    fun sample10_remindMeToPayElectricity_isProvisional() = runTest {
        val result = extractor.extract(signal(10, "Self", "remind me to pay electricity bill"), fixedNowMillis)
        assertEquals(AutonomyTier.PROVISIONAL_ASK, config.classify(result.confidence))
    }

    @Test
    fun sample11_dentistAppointmentTomorrowAt9am_isAutoConfirm() = runTest {
        val result = extractor.extract(signal(11, "Clinic", "Your dentist appointment is tomorrow at 9am"), fixedNowMillis)
        assertEquals(AutonomyTier.AUTO_CONFIRM, config.classify(result.confidence))
        val dt = Instant.ofEpochMilli(result.dateTime!!).atZone(zone)
        assertEquals(9, dt.hour)
    }

    @Test
    fun sample12_iWillSendInvoiceIn2Hours_isAutoConfirm() = runTest {
        val result = extractor.extract(signal(12, "Client", "I will send the invoice in 2 hours"), fixedNowMillis)
        assertEquals(AutonomyTier.AUTO_CONFIRM, config.classify(result.confidence))
        val dt = Instant.ofEpochMilli(result.dateTime!!).atZone(zone)
        assertEquals(12, dt.hour)
    }

    @Test
    fun sample13_comingOverAt6pm_isProvisional() = runTest {
        val result = extractor.extract(signal(13, "Sam", "coming over at 6pm"), fixedNowMillis)
        assertEquals(AutonomyTier.PROVISIONAL_ASK, config.classify(result.confidence))
        val dt = Instant.ofEpochMilli(result.dateTime!!).atZone(zone)
        assertEquals(18, dt.hour)
    }

    @Test
    fun sample14_submitProposalBy1400Tomorrow_isAutoConfirm() = runTest {
        val result = extractor.extract(signal(14, "Lead", "Please submit the proposal tomorrow by 14:00"), fixedNowMillis)
        assertEquals(AutonomyTier.AUTO_CONFIRM, config.classify(result.confidence))
        val dt = Instant.ofEpochMilli(result.dateTime!!).atZone(zone)
        assertEquals(14, dt.hour)
    }

    @Test
    fun sample15_pickUpKidsAt3pmToday_isAutoConfirm() = runTest {
        val result = extractor.extract(signal(15, "Partner", "Don't forget to pick up kids today at 3pm"), fixedNowMillis)
        assertEquals(AutonomyTier.AUTO_CONFIRM, config.classify(result.confidence))
        val dt = Instant.ofEpochMilli(result.dateTime!!).atZone(zone)
        assertEquals(15, dt.hour)
    }

    @Test
    fun sample16_standupAtNoonTomorrow_isAutoConfirm() = runTest {
        val result = extractor.extract(signal(16, "Team", "Standup tomorrow at noon", isGroup = true), fixedNowMillis)
        assertEquals(AutonomyTier.AUTO_CONFIRM, config.classify(result.confidence))
        val dt = Instant.ofEpochMilli(result.dateTime!!).atZone(zone)
        assertEquals(12, dt.hour)
    }

    @Test
    fun sample17_goodMorning_isIgnored() = runTest {
        val result = extractor.extract(signal(17, "Mom", "Good morning!"), fixedNowMillis)
        assertEquals(AutonomyTier.IGNORE, config.classify(result.confidence))
    }

    @Test
    fun sample18_thanksALot_isIgnored() = runTest {
        val result = extractor.extract(signal(18, "Ada", "Thanks a lot!"), fixedNowMillis)
        assertEquals(AutonomyTier.IGNORE, config.classify(result.confidence))
    }

    @Test
    fun sample19_otpVerificationCode_isIgnored() = runTest {
        val result = extractor.extract(signal(19, "Bank", "Your verification code is 492817. Do not share."), fixedNowMillis)
        assertEquals(AutonomyTier.IGNORE, config.classify(result.confidence))
    }

    @Test
    fun sample20_shortReplyOk_isIgnored() = runTest {
        val result = extractor.extract(signal(20, "Mike", "ok"), fixedNowMillis)
        assertEquals(AutonomyTier.IGNORE, config.classify(result.confidence))
    }

    @Test
    fun sample21_congratulations_isIgnored() = runTest {
        val result = extractor.extract(signal(21, "Grace", "Congratulations on the launch!"), fixedNowMillis)
        assertEquals(AutonomyTier.IGNORE, config.classify(result.confidence))
    }

    @Test
    fun sample22_casualQuestion_isIgnored() = runTest {
        val result = extractor.extract(signal(22, "Ben", "How was your weekend?"), fixedNowMillis)
        assertEquals(AutonomyTier.IGNORE, config.classify(result.confidence))
    }

    @Test
    fun sample23_randomObservation_isIgnored() = runTest {
        val result = extractor.extract(signal(23, "John", "Traffic is crazy out here"), fixedNowMillis)
        assertEquals(AutonomyTier.IGNORE, config.classify(result.confidence))
    }

    @Test
    fun sample24_onDeviceModelStub_respectsFeatureFlagAndFallback() = runTest {
        var flagEnabled = false
        val modelExtractor = OnDeviceModelExtractor(
            isFeatureEnabled = { flagEnabled },
            modelFilePathProvider = { null },
            fallback = extractor,
        )
        val disabledResult = modelExtractor.extract(signal(24, "David", "meeting at 5 tomorrow"), fixedNowMillis)
        assertEquals(AutonomyTier.AUTO_CONFIRM, config.classify(disabledResult.confidence))
        assertEquals("rule_based_v1", disabledResult.engineName)

        flagEnabled = true
        val fallbackWithFlag = modelExtractor.extract(signal(24, "David", "meeting at 5 tomorrow"), fixedNowMillis)
        assertEquals("rule_based_v1", fallbackWithFlag.engineName)
        assertEquals(AutonomyTier.AUTO_CONFIRM, config.classify(fallbackWithFlag.confidence))
    }

    @Test
    fun tierClassification_respectsThresholds() {
        assertEquals(AutonomyTier.IGNORE, config.classify(0.39f))
        assertEquals(AutonomyTier.PROVISIONAL_ASK, config.classify(0.40f))
        assertEquals(AutonomyTier.PROVISIONAL_ASK, config.classify(0.79f))
        assertEquals(AutonomyTier.AUTO_CONFIRM, config.classify(0.80f))
        assertEquals(AutonomyTier.AUTO_CONFIRM, config.classify(1.0f))
    }
}
