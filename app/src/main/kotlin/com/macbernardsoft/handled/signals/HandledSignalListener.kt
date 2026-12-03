package com.macbernardsoft.handled.signals

import android.app.Notification
import android.app.NotificationManager
import android.app.Person
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import com.macbernardsoft.handled.data.AllowlistDefaults
import com.macbernardsoft.handled.data.CapturedSignalEntity
import com.macbernardsoft.handled.data.HandledDatabase
import com.macbernardsoft.handled.data.HandledSettingsStore
import com.macbernardsoft.handled.extract.SignalExtractionPipeline
import com.macbernardsoft.handled.records.ContactDirectorySync
import com.macbernardsoft.handled.schedule.ScheduleCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Prompt F5 deep message capture via NotificationListenerService.
 *
 * Captures complete message bodies from MessagingStyle/ConversationStyle message lists
 * (per-sender messages with timestamps), EXTRA_BIG_TEXT, EXTRA_TITLE, and EXTRA_SUB_TEXT
 * under the Room allowlist (WhatsApp, WhatsApp Business, Google Messages, Telegram,
 * Messenger, Signal, and default SMS app).
 *
 * Policy note: Handled deliberately does NOT use AccessibilityService to scrape app screens,
 * respecting Google Play's AccessibilityService policy. Notifications + optional sideload SMS
 * is the complete sanctioned surface; everything stays strictly on-device.
 */
class HandledSignalListener : NotificationListenerService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onListenerConnected() {
        super.onListenerConnected()
        serviceScope.launch {
            val db = HandledDatabase.getInstance(applicationContext)
            db.allowedPackageDao().insertIgnore(AllowlistDefaults.buildInitialList(applicationContext))
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val notification = sbn.notification ?: return
        val ranking = Ranking().takeIf { currentRanking?.getRanking(sbn.key, it) == true }
        val rawInput = extractRawInput(sbn, notification, ranking)

        serviceScope.launch {
            val db = HandledDatabase.getInstance(applicationContext)
            val allowlistDao = db.allowedPackageDao()
            var allowed = allowlistDao.getEnabledPackageNames().toSet()
            if (allowed.isEmpty()) {
                allowlistDao.insertIgnore(AllowlistDefaults.buildInitialList(applicationContext))
                allowed = allowlistDao.getEnabledPackageNames().toSet()
            }

            val parsedMessages = NotificationFilter.filterAndParseAll(rawInput, allowed)
            if (parsedMessages.isEmpty()) return@launch

            val signalDao = db.capturedSignalDao()
            val settingsStore = HandledSettingsStore(applicationContext)
            val coordinator = ScheduleCoordinator(applicationContext, database = db)
            val pipeline = SignalExtractionPipeline.createWithOnDeviceBrain(
                context = applicationContext,
                database = db,
                settingsProvider = { settingsStore.current() },
                onEntryCreated = { entry -> coordinator.onEntryCreated(entry) },
            )

            parsedMessages.forEach { parsed ->
                val duplicate = signalDao.findRecentDuplicate(
                    packageName = parsed.packageName,
                    sender = parsed.sender,
                    text = parsed.text,
                    sinceMillis = parsed.postedAt - DUPLICATE_WINDOW_MS,
                )
                if (duplicate != null) return@forEach

                val signalEntity = CapturedSignalEntity(
                    packageName = parsed.packageName,
                    title = parsed.title,
                    sender = parsed.sender,
                    text = parsed.text,
                    postedAt = parsed.postedAt,
                    isGroup = parsed.isGroup,
                    processed = false,
                    isSelf = parsed.isSelf,
                    senderKey = parsed.senderKey,
                )
                val signalId = signalDao.insert(signalEntity)
                if (!parsed.isSelf) {
                    ContactDirectorySync.recordSignalSender(
                        database = db,
                        sender = parsed.sender,
                        packageName = parsed.packageName,
                        timestampMillis = parsed.postedAt,
                    )
                }
                pipeline.processSignal(signalEntity.copy(id = signalId))
            }
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun extractRawInput(
        sbn: StatusBarNotification,
        notification: Notification,
        ranking: Ranking?,
    ): RawNotificationInput {
        val extras = notification.extras ?: Bundle.EMPTY
        val flags = notification.flags

        val progressMax = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
        val progressIndeterminate = extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false)
        val hasProgress = progressMax > 0 || progressIndeterminate

        val template = extras.getString(Notification.EXTRA_TEMPLATE).orEmpty()
        val isMedia = notification.category == Notification.CATEGORY_TRANSPORT ||
            extras.containsKey(Notification.EXTRA_MEDIA_SESSION) ||
            template.contains("MediaStyle", ignoreCase = true)

        val channelImportance = ranking?.importance ?: NotificationManager.IMPORTANCE_DEFAULT
        val isSilentChannel = channelImportance <= NotificationManager.IMPORTANCE_MIN
        val isSilentCategory = notification.category == Notification.CATEGORY_SERVICE ||
            notification.category == Notification.CATEGORY_STATUS
        val isSilentFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ranking?.isAmbient == true
        } else {
            false
        }

        val messagingStyle = runCatching {
            NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
        }.getOrNull()

        // Prompt H1: detect self participant from MessagingStyle.user or EXTRA_SELF_DISPLAY_NAME.
        val styleUser = messagingStyle?.user
        val selfDisplayName = styleUser?.name?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            ?: extras.getCharSequence(Notification.EXTRA_SELF_DISPLAY_NAME)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            ?: extras.getCharSequence("android.selfDisplayName")?.toString()?.trim()?.takeIf { it.isNotEmpty() }

        val allStyleMessages = messagingStyle?.messages
            ?.mapNotNull { msg ->
                val body = msg.text?.toString()?.trim().orEmpty()
                if (body.isEmpty()) {
                    null
                } else {
                    val msgPerson = msg.person
                    val msgPersonName = msgPerson?.name?.toString()
                    val msgPersonKey = msgPerson?.key?.trim()?.takeIf { it.isNotEmpty() }
                    val isSelfMessage = msgPerson == null ||
                        (styleUser != null && msgPerson.key != null && msgPerson.key == styleUser.key) ||
                        NotificationFilter.isSelfSenderName(msgPersonName, selfDisplayName)
                    ConversationMessageInput(
                        sender = if (isSelfMessage) NotificationFilter.SELF_SENDER else msgPersonName,
                        text = body,
                        timestamp = if (msg.timestamp > 0L) msg.timestamp else sbn.postTime,
                        isSelf = isSelfMessage,
                        senderKey = if (isSelfMessage) null else msgPersonKey,
                    )
                }
            }
            .orEmpty()

        val lastMessage = allStyleMessages.lastOrNull()
        val messagingPersonName = extractPersonName(extras)
        val messagingPersonKey = extractPersonKey(extras)
        val conversationTitle = messagingStyle?.conversationTitle?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
        val isGroupConversation = messagingStyle?.isGroupConversation == true ||
            extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)

        val textLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.mapNotNull { it?.toString() }
            .orEmpty()

        return RawNotificationInput(
            packageName = sbn.packageName.orEmpty(),
            postTime = sbn.postTime,
            isOngoing = (flags and Notification.FLAG_ONGOING_EVENT) != 0,
            isForegroundService = (flags and Notification.FLAG_FOREGROUND_SERVICE) != 0,
            isNoClear = (flags and Notification.FLAG_NO_CLEAR) != 0,
            isGroupSummary = (flags and Notification.FLAG_GROUP_SUMMARY) != 0,
            hasProgress = hasProgress,
            isMedia = isMedia,
            isSilent = isSilentChannel || isSilentCategory || isSilentFlag,
            title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString(),
            selfDisplayName = selfDisplayName,
            conversationTitle = conversationTitle,
            messagingPersonName = messagingPersonName,
            messagingPersonKey = messagingPersonKey,
            latestMessageSender = lastMessage?.sender,
            latestMessageSenderKey = lastMessage?.senderKey,
            latestMessageText = lastMessage?.text,
            messagingMessages = allStyleMessages,
            bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            textLines = textLines,
            isGroupConversation = isGroupConversation,
        )
    }

    @Suppress("DEPRECATION")
    private fun extractPersonName(extras: Bundle): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val person = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                extras.getParcelable(Notification.EXTRA_MESSAGING_PERSON, Person::class.java)
            } else {
                extras.getParcelable(Notification.EXTRA_MESSAGING_PERSON) as? Person
            }
            val name = person?.name?.toString()?.trim()
            if (!name.isNullOrEmpty()) return name
        }
        return extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.takeIf { it.isNotBlank() }
    }

    @Suppress("DEPRECATION")
    private fun extractPersonKey(extras: Bundle): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val person = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                extras.getParcelable(Notification.EXTRA_MESSAGING_PERSON, Person::class.java)
            } else {
                extras.getParcelable(Notification.EXTRA_MESSAGING_PERSON) as? Person
            }
            val key = person?.key?.trim()
            if (!key.isNullOrEmpty()) return key
        }
        return null
    }

    companion object {
        // 5-minute dedupe window prevents duplicate captures when messaging apps re-post existing bubbles.
        private const val DUPLICATE_WINDOW_MS = 5 * 60 * 1000L
    }
}
