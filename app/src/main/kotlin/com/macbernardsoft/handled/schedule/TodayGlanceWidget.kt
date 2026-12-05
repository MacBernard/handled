package com.macbernardsoft.handled.schedule

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.macbernardsoft.handled.MainActivity
import com.macbernardsoft.handled.data.ScheduleSurfaceRepository
import com.macbernardsoft.handled.data.TodaySurfaceItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/**
 * Prompt F2 & F3 — Jetpack Glance Home-Screen & Lock-Screen Widget ("Today at a glance").
 * - 2x2 small size: shows next 3 activities of today
 * - 4x2 large size: shows next 5 activities of today
 * - Follows system dynamic light/dark theme via GlanceTheme
 * - Tapping header opens Home/Briefing; tapping a row opens that activity's detail
 */
class TodayGlanceWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(SIZE_SMALL_2X2, SIZE_LARGE_4X2),
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val items = runCatching {
            ScheduleSurfaceRepository.from(context).getRemainingTodayItems(maxItems = 5)
        }.getOrDefault(emptyList())

        provideContent {
            val size = androidx.glance.LocalSize.current
            val isLarge = size.width >= 220.dp
            val visibleItems = items.take(if (isLarge) 5 else 3)

            GlanceTheme {
                TodayWidgetContent(
                    items = visibleItems,
                    isLarge = isLarge,
                )
            }
        }
    }

    companion object {
        private val SIZE_SMALL_2X2 = DpSize(120.dp, 110.dp)
        private val SIZE_LARGE_4X2 = DpSize(240.dp, 110.dp)
        val PARAM_DETAIL_ENTRY_ID = ActionParameters.Key<Long>(MainActivity.EXTRA_DETAIL_ENTRY_ID)
    }
}

@Composable
private fun TodayWidgetContent(
    items: List<TodaySurfaceItem>,
    isLarge: Boolean,
) {
    val zone = ZoneId.systemDefault()
    val timeFmt = DateTimeFormatter.ofPattern("h:mm a").withZone(zone)
    val openHomeAction = actionStartActivity<MainActivity>()

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(GlanceTheme.colors.surface)
            .cornerRadius(24.dp)
            .padding(14.dp)
            .clickable(openHomeAction),
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "handled · today",
                style = TextStyle(
                    color = GlanceTheme.colors.onSurface,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                ),
                modifier = GlanceModifier.defaultWeight(),
            )
            if (isLarge) {
                Text(
                    text = "${items.size} left",
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurfaceVariant,
                        fontSize = 12.sp,
                    ),
                )
            }
        }

        Spacer(modifier = GlanceModifier.height(8.dp))

        if (items.isEmpty()) {
            Box(
                modifier = GlanceModifier.fillMaxSize(),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = "No remaining commitments today.",
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurfaceVariant,
                        fontSize = 13.sp,
                    ),
                )
            }
        } else {
            items.forEachIndexed { idx, item ->
                val rowAction = actionStartActivity<MainActivity>(
                    actionParametersOf(TodayGlanceWidget.PARAM_DETAIL_ENTRY_ID to item.id),
                )
                val dotColor = if (item.isHighConfidence) {
                    ColorProvider(Color(0xFF93B49B))
                } else {
                    ColorProvider(Color(0xFFD4A754))
                }
                val timeStr = timeFmt.format(Instant.ofEpochMilli(item.scheduledFor))

                Row(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clickable(rowAction),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = GlanceModifier
                            .size(7.dp)
                            .cornerRadius(99.dp)
                            .background(dotColor),
                    ) {}
                    Spacer(modifier = GlanceModifier.width(8.dp))
                    Text(
                        text = timeStr,
                        style = TextStyle(
                            color = GlanceTheme.colors.onSurfaceVariant,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                    )
                    Spacer(modifier = GlanceModifier.width(8.dp))
                    Text(
                        text = if (item.isEmail) "✉ ${item.title}" else item.title,
                        maxLines = 1,
                        style = TextStyle(
                            color = GlanceTheme.colors.onSurface,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        modifier = GlanceModifier.defaultWeight(),
                    )
                }
                if (idx < items.lastIndex) {
                    Spacer(modifier = GlanceModifier.height(2.dp))
                }
            }
        }
    }
}

class TodayGlanceWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TodayGlanceWidget()
}

/**
 * BroadcastReceiver triggered by ScheduleCoordinator on every schedule mutation to
 * refresh both Glance widgets and the persistent lock-screen Today's plan notification.
 */
class SurfaceRefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_REFRESH_SURFACES) return
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                TodayGlanceWidget().updateAll(appContext)
                NextEntryWidgetProvider.requestRefresh(appContext)
                LockScreenTodayNotifier.refresh(appContext)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_REFRESH_SURFACES = "com.macbernardsoft.handled.action.REFRESH_SURFACES"

        fun sendBroadcast(context: Context) {
            val appCtx = context.applicationContext
            appCtx.sendBroadcast(
                Intent(appCtx, SurfaceRefreshReceiver::class.java).apply {
                    action = ACTION_REFRESH_SURFACES
                },
            )
        }
    }
}

/**
 * Periodic 30-minute WorkManager worker keeping Glance widgets and lock-screen Today's plan fresh.
 */
class SurfacePeriodicRefreshWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        runCatching { CalendarSyncRepository.syncReadOnly(applicationContext) }
        runCatching { TodayGlanceWidget().updateAll(applicationContext) }
        runCatching { NextEntryWidgetProvider.requestRefresh(applicationContext) }
        runCatching { LockScreenTodayNotifier.refresh(applicationContext) }
        return Result.success()
    }
}

/**
 * Midnight one-shot worker that refreshes surfaces right after 00:00 local time and schedules the next midnight.
 */
class MidnightSurfaceRefreshWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        runCatching { CalendarSyncRepository.syncReadOnly(applicationContext) }
        runCatching { TodayGlanceWidget().updateAll(applicationContext) }
        runCatching { NextEntryWidgetProvider.requestRefresh(applicationContext) }
        runCatching { LockScreenTodayNotifier.refresh(applicationContext) }
        SurfaceRefreshScheduler.scheduleNextMidnight(applicationContext)
        return Result.success()
    }
}

object SurfaceRefreshScheduler {
    private const val WORK_PERIODIC_30M = "handled_surface_refresh_30m"
    private const val WORK_MIDNIGHT = "handled_surface_refresh_midnight"

    fun computeMillisUntilNextMidnight(now: ZonedDateTime): Long {
        val nextMidnight = now.toLocalDate().plusDays(1).atStartOfDay(now.zone).plusSeconds(15)
        return Duration.between(now, nextMidnight).toMillis().coerceAtLeast(1_000L)
    }

    fun scheduleAll(context: Context) {
        val wm = WorkManager.getInstance(context.applicationContext)
        val periodic = PeriodicWorkRequestBuilder<SurfacePeriodicRefreshWorker>(30, TimeUnit.MINUTES).build()
        wm.enqueueUniquePeriodicWork(
            WORK_PERIODIC_30M,
            ExistingPeriodicWorkPolicy.UPDATE,
            periodic,
        )
        scheduleNextMidnight(context)
    }

    fun scheduleNextMidnight(context: Context) {
        val delayMs = computeMillisUntilNextMidnight(ZonedDateTime.now(ZoneId.systemDefault()))
        val request = OneTimeWorkRequestBuilder<MidnightSurfaceRefreshWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            WORK_MIDNIGHT,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }
}
