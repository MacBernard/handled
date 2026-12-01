package com.macbernardsoft.handled.records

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
import com.macbernardsoft.handled.schedule.HandledNotificationChannels
import java.time.DayOfWeek
import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.TimeUnit

/**
 * Prompt G3: Sunday evening (18:00 local) Weekly Pending Digest worker.
 * Lists unanswered commitments, unsent drafts, and flagged bills/payment requests for user review.
 */
class WeeklyDigestWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val db = HandledDatabase.getInstance(applicationContext)
        val now = System.currentTimeMillis()
        val fourteenDaysAgo = now - (14L * 24L * 60L * 60L * 1000L)

        val entries = db.scheduledEntryDao().getAll()
        val logs = db.extractionLogDao().getAll()
        val signals = db.capturedSignalDao().getRecentSince(fourteenDaysAgo, limit = 250)

        val digest = WeeklyDigestAnalyzer.buildDigest(
            scheduledEntries = entries,
            extractionLogs = logs,
            recentSignals = signals,
            nowMillis = now,
        )

        postDigestNotification(applicationContext, digest)
        return Result.success()
    }

    private fun postDigestNotification(context: Context, digest: WeeklyPendingDigest) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        HandledNotificationChannels.ensureCreated(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_RECORDS_DIGEST, true)
        }
        val pi = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val summary = if (digest.totalPendingCount == 0) {
            "All clear this week — zero unanswered commitments, unsent drafts, or flagged bills."
        } else {
            "${digest.unansweredCommitments.size} unanswered · ${digest.unsentDrafts.size} unsent draft(s) · ${digest.billFlags.size} bill flag(s) to review."
        }

        val notification = NotificationCompat.Builder(context, HandledNotificationChannels.CHANNEL_WEEKLY_DIGEST)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("Sunday pending digest")
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val NOTIFICATION_ID = 41007
    }
}

object WeeklyDigestScheduler {
    private const val UNIQUE_WORK_NAME = "handled_sunday_weekly_digest_v1"

    fun scheduleSundayEvening(context: Context, zoneId: ZoneId = ZoneId.systemDefault()) {
        val delayMs = computeDelayUntilNextSundayEveningMs(ZonedDateTime.now(zoneId))
        val request = PeriodicWorkRequestBuilder<WeeklyDigestWorker>(7, TimeUnit.DAYS)
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    fun triggerNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<WeeklyDigestWorker>().build()
        WorkManager.getInstance(context).enqueue(request)
    }

    internal fun computeDelayUntilNextSundayEveningMs(now: ZonedDateTime): Long {
        val thisSunday6Pm = now.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
            .withHour(18)
            .withMinute(0)
            .withSecond(0)
            .withNano(0)
        val target = if (thisSunday6Pm.isAfter(now)) thisSunday6Pm else thisSunday6Pm.plusWeeks(1)
        return Duration.between(now, target).toMillis().coerceAtLeast(60_000L)
    }
}
