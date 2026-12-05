package com.macbernardsoft.handled.schedule

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.macbernardsoft.handled.MainActivity
import com.macbernardsoft.handled.R
import com.macbernardsoft.handled.data.HandledDatabase
import com.macbernardsoft.handled.data.HandledSettingsStore
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

class DailyBriefingWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (!canPostNotifications()) return Result.success()
        HandledNotificationChannels.ensureCreated(applicationContext)

        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val startOfDay = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val endOfDay = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val endOfTomorrow = today.plusDays(2).atStartOfDay(zone).toInstant().toEpochMilli()
        val nowMillis = System.currentTimeMillis()
        val cutoff24h = nowMillis - (24L * 60L * 60L * 1000L)

        val db = HandledDatabase.getInstance(applicationContext)
        CalendarSyncRepository.syncReadOnly(applicationContext)
        val todayEntries = db.scheduledEntryDao().getConfirmedInRange(startOfDay, endOfDay)
        val tomorrowEntries = db.scheduledEntryDao().getConfirmedInRange(endOfDay, endOfTomorrow)
        val todayCalEvents = db.calendarEventDao().getInRange(startOfDay, endOfDay)
        val tomorrowCalEvents = db.calendarEventDao().getInRange(endOfDay, endOfTomorrow)
        val allTravelItins = db.travelDao().getAllItineraries()
        val emailDeadlines = db.emailDao().getDeadlinesInRange(startOfDay, endOfTomorrow)
        val unansweredOlder24h = db.emailDao().getUnansweredOlderThan(cutoff24h)
        val settings = HandledSettingsStore(applicationContext).current()

        val owedToday = todayEntries.filter { it.isOwedToYou }
        val activeTodayEntries = todayEntries.filterNot { it.isOwedToYou }

        val unifiedToday = UnifiedActivityMerger.merge(
            scheduledEntries = activeTodayEntries,
            calendarEvents = todayCalEvents,
            autoThreshold = settings.autoConfirmThreshold,
            zoneId = zone,
            travelItineraries = allTravelItins,
        )
        val unifiedTomorrow = UnifiedActivityMerger.merge(
            scheduledEntries = tomorrowEntries.filterNot { it.isOwedToYou },
            calendarEvents = tomorrowCalEvents,
            autoThreshold = settings.autoConfirmThreshold,
            zoneId = zone,
            travelItineraries = allTravelItins,
        )
        val nightBeforeTravel = AnticipatorEngine.buildNightBeforeTravelBrief(
            tomorrowActivities = unifiedTomorrow,
            travelItineraries = allTravelItins,
            nowMillis = nowMillis,
            zoneId = zone,
        )

        val timeFmt = DateTimeFormatter.ofPattern("h:mm a").withZone(zone)
        val deadlineEntryIds = emailDeadlines.mapNotNull { it.scheduledEntryId }.toSet()

        // Prompt E4 #2 + P3: 7 AM briefing lists today's & tomorrow's email deadlines FIRST,
        // then unanswered threads >24h, then "Owed to you" chases, then today's commitments + proactive travel.
        val summaryLines = buildList {
            emailDeadlines.forEach { mail ->
                val due = mail.deadlineMillis ?: return@forEach
                val dueDay = Instant.ofEpochMilli(due).atZone(zone).toLocalDate()
                val dayTag = if (dueDay == today) "Today" else "Tomorrow"
                val t = timeFmt.format(Instant.ofEpochMilli(due))
                add("✉ Deadline ($dayTag $t) · ${mail.subject}")
            }
            unansweredOlder24h
                .filter { m -> emailDeadlines.none { it.id == m.id } }
                .take(4)
                .forEach { mail ->
                    val hours = ((nowMillis - mail.receivedAt) / 3_600_000L).coerceAtLeast(24L)
                    add("✉ Awaiting reply (${hours}h) · ${mail.fromName.ifBlank { mail.fromAddress }}: ${mail.subject}")
                }
            owedToday.take(3).forEach { owed ->
                add("Owed to you · ${owed.person}: ${owed.title.removePrefix("Follow up: ")}")
            }
            unifiedToday
                .filter { item -> item.scheduledEntry?.id !in deadlineEntryIds }
                .forEach { item ->
                    val t = timeFmt.format(Instant.ofEpochMilli(item.startMillis))
                    val tag = when {
                        item.isFromCalendar && item.scheduledEntry != null -> " [calendar + caught]"
                        item.isFromCalendar -> " [From your calendar]"
                        item.isManual -> " [Manual]"
                        item.confidence >= settings.autoConfirmThreshold -> " [auto]"
                        else -> ""
                    }
                    add("$t · ${item.title}$tag")
                }
            if (nightBeforeTravel != null) {
                add("✈ ${nightBeforeTravel.summaryLine}")
            }
        }.ifEmpty {
            listOf("No commitments, email deadlines, or calendar events scheduled for today yet.")
        }

        val totalItems = emailDeadlines.size + unansweredOlder24h.size + owedToday.size + unifiedToday.count { it.scheduledEntry?.id !in deadlineEntryIds }
        val title = if (totalItems == 0) {
            "Morning briefing · Clear day ahead"
        } else {
            "Morning briefing · $totalItems item(s) needing attention"
        }

        val inboxStyle = NotificationCompat.InboxStyle().setBigContentTitle(title)
        summaryLines.take(6).forEach { inboxStyle.addLine(it) }
        if (summaryLines.size > 6) {
            inboxStyle.setSummaryText("+${summaryLines.size - 6} more entries")
        }

        val openAppIntent = PendingIntent.getActivity(
            applicationContext,
            BRIEFING_NOTIFICATION_ID,
            Intent(applicationContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(
            applicationContext,
            HandledNotificationChannels.CHANNEL_BRIEFING,
        )
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(summaryLines.first())
            .setStyle(inboxStyle)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent)
            .build()

        NotificationManagerCompat.from(applicationContext).notify(BRIEFING_NOTIFICATION_ID, notification)
        return Result.success()
    }

    private fun canPostNotifications(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(applicationContext).areNotificationsEnabled()
        }
    }

    companion object {
        const val BRIEFING_NOTIFICATION_ID = 70_001
    }
}

object DailyBriefingScheduler {
    const val UNIQUE_WORK_NAME = "handled_daily_morning_briefing"
    private val BRIEFING_TIME = LocalTime.of(7, 0)

    fun computeInitialDelayMillis(now: ZonedDateTime): Long {
        var nextRun = now.with(BRIEFING_TIME).withSecond(0).withNano(0)
        if (!nextRun.isAfter(now)) {
            nextRun = nextRun.plusDays(1)
        }
        return Duration.between(now, nextRun).toMillis().coerceAtLeast(1_000L)
    }

    fun scheduleDailyBriefing(context: Context) {
        val delayMs = computeInitialDelayMillis(ZonedDateTime.now(ZoneId.systemDefault()))
        val request = PeriodicWorkRequestBuilder<DailyBriefingWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .build()

        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    fun triggerNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<DailyBriefingWorker>().build()
        WorkManager.getInstance(context.applicationContext).enqueue(request)
    }
}
