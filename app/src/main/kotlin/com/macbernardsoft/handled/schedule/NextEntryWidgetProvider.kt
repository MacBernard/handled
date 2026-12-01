package com.macbernardsoft.handled.schedule

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import com.macbernardsoft.handled.MainActivity
import com.macbernardsoft.handled.R
import com.macbernardsoft.handled.data.ScheduleSurfaceRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Home-screen & lock-screen widget displaying today's unified activity list
 * (next 3 items in compact 2x2 size, next 5 items in expanded 4x2 size)
 * with confidence dots, time, title, tap-to-detail, and "+ Quick add".
 */
class NextEntryWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                updateWidgetsNow(appContext, appWidgetManager, appWidgetIds)
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                updateWidgetsNow(appContext, appWidgetManager, intArrayOf(appWidgetId))
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private val ROW_IDS = listOf(
            Triple(R.id.widget_row_1, R.id.widget_dot_1, R.id.widget_time_1 to R.id.widget_title_1),
            Triple(R.id.widget_row_2, R.id.widget_dot_2, R.id.widget_time_2 to R.id.widget_title_2),
            Triple(R.id.widget_row_3, R.id.widget_dot_3, R.id.widget_time_3 to R.id.widget_title_3),
            Triple(R.id.widget_row_4, R.id.widget_dot_4, R.id.widget_time_4 to R.id.widget_title_4),
            Triple(R.id.widget_row_5, R.id.widget_dot_5, R.id.widget_time_5 to R.id.widget_title_5),
        )

        private val COLOR_HIGH_CONFIDENCE = Color.parseColor("#93B49B")
        private val COLOR_LOW_CONFIDENCE = Color.parseColor("#D4A754")

        fun requestRefresh(context: Context) {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext)
            val ids = manager.getAppWidgetIds(
                ComponentName(appContext, NextEntryWidgetProvider::class.java),
            )
            if (ids.isEmpty()) return
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                updateWidgetsNow(appContext, manager, ids)
            }
        }

        private suspend fun updateWidgetsNow(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetIds: IntArray,
        ) {
            val items = runCatching {
                ScheduleSurfaceRepository.from(context).getRemainingTodayItems(maxItems = 5)
            }.getOrDefault(emptyList())

            val timeFmt = DateTimeFormatter.ofPattern("h:mm a").withZone(ZoneId.systemDefault())

            val openAppIntent = PendingIntent.getActivity(
                context,
                80_001,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val quickCaptureIntent = PendingIntent.getActivity(
                context,
                80_002,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra(MainActivity.EXTRA_OPEN_QUICK_CAPTURE, true)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            appWidgetIds.forEach { widgetId ->
                val options = appWidgetManager.getAppWidgetOptions(widgetId)
                val minWidthDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 220)
                val minHeightDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110)
                val maxVisible = if (minWidthDp >= 220 || minHeightDp >= 150) 5 else 3
                val visible = items.take(maxVisible)

                val views = RemoteViews(context.packageName, R.layout.widget_next_entry).apply {
                    setTextViewText(R.id.widget_header, "handled · today")
                    setTextViewText(
                        R.id.widget_count,
                        if (items.isEmpty()) "" else "${items.size} left",
                    )

                    if (visible.isEmpty()) {
                        setViewVisibility(R.id.widget_empty_text, View.VISIBLE)
                        ROW_IDS.forEach { (rowId, _, _) ->
                            setViewVisibility(rowId, View.GONE)
                        }
                    } else {
                        setViewVisibility(R.id.widget_empty_text, View.GONE)
                        ROW_IDS.forEachIndexed { index, (rowId, dotId, textPair) ->
                            val (timeId, titleId) = textPair
                            if (index < visible.size) {
                                val item = visible[index]
                                setViewVisibility(rowId, View.VISIBLE)
                                setTextColor(
                                    dotId,
                                    if (item.isHighConfidence) COLOR_HIGH_CONFIDENCE else COLOR_LOW_CONFIDENCE,
                                )
                                setTextViewText(timeId, timeFmt.format(Instant.ofEpochMilli(item.scheduledFor)))
                                setTextViewText(titleId, item.title)

                                val rowIntent = if (item.id > 0L) {
                                    PendingIntent.getActivity(
                                        context,
                                        80_100 + index,
                                        Intent(context, MainActivity::class.java).apply {
                                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                                            putExtra(MainActivity.EXTRA_DETAIL_ENTRY_ID, item.id)
                                        },
                                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                                    )
                                } else {
                                    openAppIntent
                                }
                                setOnClickPendingIntent(rowId, rowIntent)
                            } else {
                                setViewVisibility(rowId, View.GONE)
                            }
                        }
                    }

                    setOnClickPendingIntent(R.id.widget_root, openAppIntent)
                    setOnClickPendingIntent(R.id.widget_quick_add_btn, quickCaptureIntent)
                }
                appWidgetManager.updateAppWidget(widgetId, views)
            }
        }
    }
}
