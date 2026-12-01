package com.macbernardsoft.handled.travel

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.macbernardsoft.handled.MainActivity
import com.macbernardsoft.handled.R
import com.macbernardsoft.handled.data.HandledDatabase
import com.macbernardsoft.handled.data.TravelLegEntity
import com.macbernardsoft.handled.schedule.HandledNotificationChannels
import com.macbernardsoft.handled.schedule.HandledNotifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Prompt G2: Schedules one AlarmManager travel hold per leg (including return home)
 * computed from traffic-aware drive time + arrival buffer.
 */
class TravelHoldScheduler(private val context: Context) {
    private val appContext = context.applicationContext
    private val alarmManager: AlarmManager? = appContext.getSystemService(AlarmManager::class.java)

    fun scheduleHoldsForLegs(
        legs: List<TravelLegEntity>,
        nowMillis: Long = System.currentTimeMillis(),
    ) {
        legs.forEach { leg ->
            cancelHoldForLeg(leg.id)
            if (leg.holdTriggerMillis > nowMillis) {
                scheduleAlarm(leg.holdTriggerMillis, buildPendingIntent(leg.id))
            }
        }
    }

    fun cancelHoldsForLegs(legs: List<TravelLegEntity>) {
        legs.forEach { cancelHoldForLeg(it.id) }
    }

    fun cancelHoldForLeg(legId: Long) {
        val manager = alarmManager ?: return
        val pi = buildPendingIntent(legId)
        manager.cancel(pi)
        pi.cancel()
    }

    private fun scheduleAlarm(triggerAtMillis: Long, pendingIntent: PendingIntent) {
        val manager = alarmManager ?: return
        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || manager.canScheduleExactAlarms()
        try {
            if (canExact) {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
            } else {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
            }
        } catch (_: SecurityException) {
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
        }
    }

    private fun buildPendingIntent(legId: Long): PendingIntent {
        val intent = Intent(appContext, TravelHoldAlarmReceiver::class.java).apply {
            action = TravelHoldAlarmReceiver.ACTION_TRAVEL_HOLD_TRIGGER
            putExtra(EXTRA_LEG_ID, legId)
        }
        val requestCode = 0x50000 + (legId.toInt() and 0xFFFF)
        return PendingIntent.getBroadcast(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val EXTRA_LEG_ID = "extra_travel_leg_id"
    }
}

class TravelHoldAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_TRAVEL_HOLD_TRIGGER) return
        val legId = intent.getLongExtra(TravelHoldScheduler.EXTRA_LEG_ID, -1L)
        if (legId <= 0L) return

        val pendingResult = goAsync()
        val appContext = context.applicationContext

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val db = HandledDatabase.getInstance(appContext)
                val leg = db.travelDao().getLegById(legId) ?: return@launch
                postTravelHoldNotification(appContext, leg)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun postTravelHoldNotification(context: Context, leg: TravelLegEntity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        HandledNotificationChannels.ensureCreated(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            (leg.id.toInt() and 0xFFFF) + 60_000,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val departText = HandledNotifier.formatHumanTime(leg.departMillis)
        val body = "Leave now for ${leg.destination} (dep. $departText · est. ${leg.estimatedDriveMinutes}m drive + ${leg.arrivalBufferMinutes}m buffer)."

        val notification = NotificationCompat.Builder(context, HandledNotificationChannels.CHANNEL_FULL_ALARM)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("Travel hold · ${leg.label}")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(
                (leg.id.toInt() and 0xFFFF) + 60_000,
                notification,
            )
        }
    }

    companion object {
        const val ACTION_TRAVEL_HOLD_TRIGGER = "com.macbernardsoft.handled.action.TRAVEL_HOLD_TRIGGER"
    }
}

object TravelBookingLauncher {
    fun openExternalBookingSite(
        context: Context,
        origin: String,
        destination: String,
        departMillis: Long,
        isFlight: Boolean,
    ): Boolean {
        val url = TravelExtractor.buildBookingUrl(
            origin = origin,
            destination = destination,
            departMillis = departMillis,
            isFlight = isFlight,
        )
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
