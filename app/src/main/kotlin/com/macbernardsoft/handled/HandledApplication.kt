package com.macbernardsoft.handled

import android.app.Application
import com.macbernardsoft.handled.data.AllowlistDefaults
import com.macbernardsoft.handled.data.HandledDatabase
import com.macbernardsoft.handled.schedule.DailyBriefingScheduler
import com.macbernardsoft.handled.schedule.HandledNotificationChannels
import com.macbernardsoft.handled.schedule.LockScreenTodayNotifier
import com.macbernardsoft.handled.schedule.SurfaceRefreshScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class HandledApplication : Application() {
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: HandledDatabase by lazy {
        HandledDatabase.getInstance(this)
    }

    override fun onCreate() {
        super.onCreate()
        HandledNotificationChannels.ensureCreated(this)
        DailyBriefingScheduler.scheduleDailyBriefing(this)
        SurfaceRefreshScheduler.scheduleAll(this)
        applicationScope.launch {
            database.allowedPackageDao().insertIgnore(AllowlistDefaults.buildInitialList(this@HandledApplication))
            LockScreenTodayNotifier.refresh(this@HandledApplication)
        }
    }
}
