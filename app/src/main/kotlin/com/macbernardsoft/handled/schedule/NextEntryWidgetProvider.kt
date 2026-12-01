package com.macbernardsoft.handled.schedule

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.macbernardsoft.handled.MainActivity
import com.macbernardsoft.handled.R
import com.macbernardsoft.handled.data.HandledDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Home-screen widget showing the next upcoming confirmed entry, with a backup quick-capture tap action.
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

    companion object {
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
            val next = runCatching {
                HandledDatabase.getInstance(context)
                    .scheduledEntryDao()
                    .getNextUpcomingConfirmed(System.currentTimeMillis())
            }.getOrNull()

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
                val views = RemoteViews(context.packageName, R.layout.widget_next_entry).apply {
                    if (next != null) {
                        setTextViewText(R.id.widget_entry_title, next.title)
                        setTextViewText(
                            R.id.widget_entry_meta,
                            "${next.person} · ${HandledNotifier.formatHumanTime(next.scheduledFor)}",
                        )
                    } else {
                        setTextViewText(R.id.widget_entry_title, "No upcoming commitments")
                        setTextViewText(
                            R.id.widget_entry_meta,
                            "Handled is watching locally in the background",
                        )
                    }
                    setOnClickPendingIntent(R.id.widget_root, openAppIntent)
                    setOnClickPendingIntent(R.id.widget_quick_add_btn, quickCaptureIntent)
                }
                appWidgetManager.updateAppWidget(widgetId, views)
            }
        }
    }
}
