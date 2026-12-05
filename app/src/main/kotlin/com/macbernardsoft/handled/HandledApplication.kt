package com.macbernardsoft.handled

import android.app.Application
import com.macbernardsoft.handled.data.AllowlistDefaults
import com.macbernardsoft.handled.data.HandledDatabase
import com.macbernardsoft.handled.email.EmailSyncScheduler
import com.macbernardsoft.handled.records.ContactDirectorySync
import com.macbernardsoft.handled.records.VaultStorageManager
import com.macbernardsoft.handled.records.WeeklyDigestScheduler
import com.macbernardsoft.handled.schedule.CalendarChangeObserver
import com.macbernardsoft.handled.schedule.CalendarSyncRepository
import com.macbernardsoft.handled.schedule.DailyBriefingScheduler
import com.macbernardsoft.handled.schedule.HandledNotificationChannels
import com.macbernardsoft.handled.schedule.LockScreenTodayNotifier
import com.macbernardsoft.handled.schedule.SurfaceRefreshReceiver
import com.macbernardsoft.handled.schedule.SurfaceRefreshScheduler
import com.macbernardsoft.handled.signals.ListenerKeepAliveScheduler
import com.macbernardsoft.handled.signals.SmsInboxObserver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class HandledApplication : Application() {
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: HandledDatabase by lazy {
        HandledDatabase.getInstance(this)
    }

    val calendarObserver: CalendarChangeObserver by lazy {
        CalendarChangeObserver(this)
    }

    val smsInboxObserver: SmsInboxObserver by lazy {
        SmsInboxObserver(this)
    }

    override fun onCreate() {
        super.onCreate()
        HandledNotificationChannels.ensureCreated(this)
        DailyBriefingScheduler.scheduleDailyBriefing(this)
        SurfaceRefreshScheduler.scheduleAll(this)
        WeeklyDigestScheduler.scheduleSundayEvening(this)
        ListenerKeepAliveScheduler.scheduleEvery15Minutes(this)
        VaultStorageManager(this).clearOldPreviews()
        calendarObserver.registerIfPermitted()
        smsInboxObserver.syncRegistration()

        applicationScope.launch {
            val db = HandledDatabase.tryGetInstance(this@HandledApplication) ?: return@launch
            db.allowedPackageDao().insertIgnore(AllowlistDefaults.buildInitialList(this@HandledApplication))
            ContactDirectorySync.backfillFromSignals(db)
            CalendarSyncRepository.syncReadOnly(this@HandledApplication)
            EmailSyncScheduler.scheduleAllEnabled(this@HandledApplication)
            LockScreenTodayNotifier.refresh(this@HandledApplication)
            SurfaceRefreshReceiver.sendBroadcast(this@HandledApplication)
        }
    }
}
