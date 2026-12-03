package com.macbernardsoft.handled.signals

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Telephony
import androidx.core.content.ContextCompat
import com.macbernardsoft.handled.BuildConfig
import com.macbernardsoft.handled.data.CapturedSignalEntity
import com.macbernardsoft.handled.data.HandledDatabase
import com.macbernardsoft.handled.data.HandledSettingsStore
import com.macbernardsoft.handled.extract.SignalExtractionPipeline
import com.macbernardsoft.handled.records.ContactDirectorySync
import com.macbernardsoft.handled.schedule.ScheduleCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Prompt F5 + H1: Optional full SMS body ingestion (both incoming `content://sms/inbox`
 * AND outgoing self-sent `content://sms/sent`) via ContentObserver.
 *
 * Google Play policy restricts READ_SMS to the device's default SMS handler, so this
 * capability is gated to sideloaded builds via [BuildConfig.ENABLE_SIDELOAD_SMS_INGESTION]
 * and an explicit opt-in Settings toggle with plain-language rationale.
 */
class SmsInboxObserver(
    private val context: Context,
) : ContentObserver(Handler(Looper.getMainLooper())) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var registered = false

    @Volatile
    private var lastSeenInboxTimestamp: Long = System.currentTimeMillis()

    @Volatile
    private var lastSeenSentTimestamp: Long = System.currentTimeMillis()

    fun syncRegistration() {
        val allowedByBuild = BuildConfig.ENABLE_SIDELOAD_SMS_INGESTION
        val enabledByUser = HandledSettingsStore(appContext).current().smsIngestionEnabled
        val hasPermission = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.READ_SMS,
        ) == PackageManager.PERMISSION_GRANTED

        if (allowedByBuild && enabledByUser && hasPermission) {
            if (!registered) {
                val now = System.currentTimeMillis()
                lastSeenInboxTimestamp = now
                lastSeenSentTimestamp = now
                runCatching {
                    appContext.contentResolver.registerContentObserver(
                        Telephony.Sms.Inbox.CONTENT_URI,
                        true,
                        this,
                    )
                    appContext.contentResolver.registerContentObserver(
                        Telephony.Sms.Sent.CONTENT_URI,
                        true,
                        this,
                    )
                    registered = true
                }
            }
        } else if (registered) {
            runCatching { appContext.contentResolver.unregisterContentObserver(this) }
            registered = false
        }
    }

    override fun onChange(selfChange: Boolean) {
        onChange(selfChange, null)
    }

    override fun onChange(selfChange: Boolean, uri: Uri?) {
        super.onChange(selfChange, uri)
        if (!BuildConfig.ENABLE_SIDELOAD_SMS_INGESTION) return
        if (!HandledSettingsStore(appContext).current().smsIngestionEnabled) return
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
            return
        }

        scope.launch {
            ingestNewMessages(
                contentUri = Telephony.Sms.Inbox.CONTENT_URI,
                isSentBySelf = false,
            )
            ingestNewMessages(
                contentUri = Telephony.Sms.Sent.CONTENT_URI,
                isSentBySelf = true,
            )
        }
    }

    private suspend fun ingestNewMessages(
        contentUri: Uri,
        isSentBySelf: Boolean,
    ) {
        val since = if (isSentBySelf) lastSeenSentTimestamp else lastSeenInboxTimestamp
        val projection = arrayOf(
            Telephony.Sms._ID,
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE,
        )
        val selection = "${Telephony.Sms.DATE} > ?"
        val selectionArgs = arrayOf(since.toString())

        val incoming = mutableListOf<Triple<String, String, Long>>()
        runCatching {
            appContext.contentResolver.query(
                contentUri,
                projection,
                selection,
                selectionArgs,
                "${Telephony.Sms.DATE} ASC",
            )?.use { cursor ->
                val addrIdx = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                val bodyIdx = cursor.getColumnIndex(Telephony.Sms.BODY)
                val dateIdx = cursor.getColumnIndex(Telephony.Sms.DATE)
                while (cursor.moveToNext()) {
                    val address = if (addrIdx >= 0) cursor.getString(addrIdx).orEmpty().ifBlank { "SMS" } else "SMS"
                    val body = if (bodyIdx >= 0) cursor.getString(bodyIdx).orEmpty().trim() else ""
                    val date = if (dateIdx >= 0) cursor.getLong(dateIdx) else System.currentTimeMillis()
                    if (body.isNotEmpty()) {
                        incoming += Triple(address, body, date)
                        if (isSentBySelf && date > lastSeenSentTimestamp) {
                            lastSeenSentTimestamp = date
                        } else if (!isSentBySelf && date > lastSeenInboxTimestamp) {
                            lastSeenInboxTimestamp = date
                        }
                    }
                }
            }
        }

        if (incoming.isEmpty()) return

        val db = HandledDatabase.tryGetInstance(appContext) ?: return
        val signalDao = db.capturedSignalDao()
        val settingsStore = HandledSettingsStore(appContext)
        val coordinator = ScheduleCoordinator(appContext, database = db)
        val pipeline = SignalExtractionPipeline.createWithOnDeviceBrain(
            context = appContext,
            database = db,
            settingsProvider = { settingsStore.current() },
            onEntryCreated = { entry -> coordinator.onEntryCreated(entry) },
        )

        val pkgKey = if (isSentBySelf) SMS_SENT_PACKAGE_KEY else SMS_INBOX_PACKAGE_KEY
        incoming.forEach { (address, body, date) ->
            val senderLabel = if (isSentBySelf) NotificationFilter.SELF_SENDER else address
            val duplicate = signalDao.findRecentDuplicate(
                packageName = pkgKey,
                sender = senderLabel,
                text = body,
                sinceMillis = date - (5 * 60 * 1000L),
            )
            if (duplicate != null) return@forEach

            val entity = CapturedSignalEntity(
                packageName = pkgKey,
                title = if (isSentBySelf) "You → $address" else address,
                sender = senderLabel,
                text = body,
                postedAt = date,
                isGroup = false,
                processed = false,
                isSelf = isSentBySelf,
            )
            val id = signalDao.insert(entity)
            if (!isSentBySelf) {
                ContactDirectorySync.recordSignalSender(
                    database = db,
                    sender = address,
                    packageName = SMS_INBOX_PACKAGE_KEY,
                    timestampMillis = date,
                )
            }
            pipeline.processSignal(entity.copy(id = id))
        }
    }

    companion object {
        const val SMS_INBOX_PACKAGE_KEY = "sms.inbox.observer"
        const val SMS_SENT_PACKAGE_KEY = "sms.sent.observer"
    }
}
