package com.macbernardsoft.handled.ui.tabs

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.macbernardsoft.handled.comm.DraftChannel
import com.macbernardsoft.handled.comm.OutboundDraftSeed
import com.macbernardsoft.handled.comm.SourceDeepLinkLauncher
import com.macbernardsoft.handled.comm.SourceDeepLinkResolver
import com.macbernardsoft.handled.comm.SourceDeepLinkSpec
import com.macbernardsoft.handled.comm.SourceKind
import com.macbernardsoft.handled.data.CalendarEventEntity
import com.macbernardsoft.handled.data.CapturedSignalEntity
import com.macbernardsoft.handled.data.EmailAccountEntity
import com.macbernardsoft.handled.data.EmailMessageEntity
import com.macbernardsoft.handled.data.ExtractionLogEntity
import com.macbernardsoft.handled.data.ScheduledEntryEntity
import com.macbernardsoft.handled.data.TravelItineraryEntity
import com.macbernardsoft.handled.schedule.AnticipatorEngine
import com.macbernardsoft.handled.schedule.HandledNotifier
import com.macbernardsoft.handled.schedule.MeetingPrepBrief
import com.macbernardsoft.handled.schedule.TriagePriority
import com.macbernardsoft.handled.schedule.UnifiedActivity
import com.macbernardsoft.handled.schedule.UnifiedActivityMerger
import com.macbernardsoft.handled.ui.components.HandledCard
import com.macbernardsoft.handled.ui.components.HandledChip
import com.macbernardsoft.handled.ui.components.HandledPrimaryButton
import com.macbernardsoft.handled.ui.components.HandledSecondaryButton
import com.macbernardsoft.handled.ui.components.ReasoningDisclosureChip
import com.macbernardsoft.handled.ui.components.TabularStatItem
import com.macbernardsoft.handled.ui.components.TravelSheetTab
import com.macbernardsoft.handled.ui.theme.ConfidenceHighDot
import com.macbernardsoft.handled.ui.theme.ConfidenceLowDot
import com.macbernardsoft.handled.ui.theme.FlagshipError
import kotlin.math.roundToInt

@Composable
fun HomeTab(
    confirmedEntries: List<ScheduledEntryEntity>,
    calendarEvents: List<CalendarEventEntity>,
    travelItineraries: List<TravelItineraryEntity> = emptyList(),
    recentSignals: List<CapturedSignalEntity> = emptyList(),
    awaitingReplyEmails: List<EmailMessageEntity> = emptyList(),
    emailAccountsById: Map<Long, EmailAccountEntity> = emptyMap(),
    autoThreshold: Float,
    provisionalCount: Int,
    weeklyCaughtCount: Int,
    logByEntryId: Map<Long, ExtractionLogEntity>,
    isDegraded: Boolean,
    missingPermissionsCount: Int,
    hasCalendarPermission: Boolean = true,
    totalCachedCalendarCount: Int = calendarEvents.size,
    onRequestCalendarPermission: () -> Unit = {},
    onOpenDiagnostics: () -> Unit,
    onOpenReviewTab: () -> Unit,
    onMarkDone: (ScheduledEntryEntity) -> Unit,
    onChangeTime: (ScheduledEntryEntity) -> Unit,
    onCantMakeIt: (ScheduledEntryEntity) -> Unit,
    onDismiss: (ScheduledEntryEntity) -> Unit,
    onDraftMessage: (OutboundDraftSeed) -> Unit = {},
    onMarkEmailHandled: (EmailMessageEntity) -> Unit = {},
    onOpenTravelAction: (item: UnifiedActivity, rawSignalText: String?, initialTab: TravelSheetTab) -> Unit = { _, _, _ -> },
    onBookTravel: (item: UnifiedActivity, rawSignalText: String?) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val owedEntries = remember(confirmedEntries) {
        confirmedEntries.filter { it.isOwedToYou }
    }
    val regularConfirmedEntries = remember(confirmedEntries) {
        confirmedEntries.filterNot { it.isOwedToYou }
    }

    val unifiedItems = remember(regularConfirmedEntries, calendarEvents, travelItineraries, autoThreshold, logByEntryId) {
        UnifiedActivityMerger.merge(
            scheduledEntries = regularConfirmedEntries,
            calendarEvents = calendarEvents,
            autoThreshold = autoThreshold,
            packageLabelResolver = { entry ->
                val pkg = entry.sourcePackage ?: logByEntryId[entry.id]?.packageName
                val appLabel = when (pkg) {
                    "com.whatsapp" -> "WhatsApp"
                    "com.whatsapp.w4b" -> "WhatsApp Business"
                    "org.telegram.messenger" -> "Telegram"
                    "com.facebook.orca" -> "Messenger"
                    "org.thoughtcrime.securesms" -> "Signal"
                    "sms.inbox.observer" -> "SMS"
                    "sms.sent.observer" -> "Outgoing SMS"
                    "email.gmail" -> "Gmail"
                    "email.outlook" -> "Outlook"
                    "email.imap" -> "Email"
                    else -> pkg?.substringAfterLast('.')?.takeIf { it.isNotBlank() } ?: "Caught"
                }
                if (entry.person.equals("Self", ignoreCase = true) && !entry.isManualCapture) {
                    "Self · $appLabel"
                } else {
                    "${entry.person}, $appLabel"
                }
            },
            travelItineraries = travelItineraries,
        )
    }

    val context = LocalContext.current
    var contactsPromptedThisSession by rememberSaveable { mutableStateOf(false) }
    var pendingDeepLinkSpec by remember { mutableStateOf<SourceDeepLinkSpec?>(null) }
    var showContactsRationale by remember { mutableStateOf(false) }

    val contactsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        val spec = pendingDeepLinkSpec
        pendingDeepLinkSpec = null
        if (spec != null) {
            SourceDeepLinkLauncher.openSource(context, spec, approvedDraftText = null)
        }
    }

    fun openSourceWithContactsCheck(spec: SourceDeepLinkSpec) {
        val needsContactsFallback = spec.sourceKind == SourceKind.WHATSAPP || spec.sourceKind == SourceKind.SMS
        if (needsContactsFallback &&
            !SourceDeepLinkLauncher.hasContactsPermission(context) &&
            !contactsPromptedThisSession
        ) {
            contactsPromptedThisSession = true
            pendingDeepLinkSpec = spec
            showContactsRationale = true
        } else {
            SourceDeepLinkLauncher.openSource(context, spec, approvedDraftText = null)
        }
    }

    if (showContactsRationale) {
        AlertDialog(
            onDismissRequest = {
                showContactsRationale = false
                val spec = pendingDeepLinkSpec
                pendingDeepLinkSpec = null
                if (spec != null) {
                    SourceDeepLinkLauncher.openSource(context, spec, approvedDraftText = null)
                }
            },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text("Match senders to contacts") },
            text = {
                Text(
                    text = SourceDeepLinkResolver.CONTACTS_PERMISSION_RATIONALE,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showContactsRationale = false
                        contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
                    },
                ) {
                    Text("Allow")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showContactsRationale = false
                        val spec = pendingDeepLinkSpec
                        pendingDeepLinkSpec = null
                        if (spec != null) {
                            SourceDeepLinkLauncher.openSource(context, spec, approvedDraftText = null)
                        }
                    },
                ) {
                    Text("Not now")
                }
            },
        )
    }

    val sections = remember(unifiedItems) {
        UnifiedActivityMerger.groupUnifiedActivities(
            activities = unifiedItems,
            nowMillis = System.currentTimeMillis(),
        )
    }
    val nightBeforeTravel = remember(unifiedItems, travelItineraries) {
        AnticipatorEngine.buildNightBeforeTravelBrief(
            tomorrowActivities = unifiedItems,
            travelItineraries = travelItineraries,
        )
    }
    var activePrepBrief by remember { mutableStateOf<MeetingPrepBrief?>(null) }

    val prepBrief = activePrepBrief
    if (prepBrief != null) {
        AlertDialog(
            onDismissRequest = { activePrepBrief = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text("Prep brief · ${prepBrief.personName}") },
            text = {
                androidx.compose.foundation.layout.Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "${prepBrief.activityTitle} · ${HandledNotifier.formatHumanTime(prepBrief.startMillis)}",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Channel: ${prepBrief.personChannelOrAddress}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (prepBrief.lastTwoExchanges.isNotEmpty()) {
                        Text(
                            text = "Recent exchanges:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        prepBrief.lastTwoExchanges.forEach { ex ->
                            Text(
                                text = "• $ex",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (prepBrief.relatedCommitments.isNotEmpty()) {
                        Text(
                            text = "Related commitments:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        prepBrief.relatedCommitments.forEach { rel ->
                            Text(
                                text = "• $rel",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Text(
                        text = "What to confirm: ${prepBrief.confirmationPrompt}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { activePrepBrief = null }) {
                    Text("Got it")
                }
            },
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "stats_strip") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TabularStatItem(
                    label = "caught",
                    value = weeklyCaughtCount.toString().padStart(2, '0'),
                    accentValue = false,
                )
                TabularStatItem(
                    label = "scheduled",
                    value = unifiedItems.size.toString().padStart(2, '0'),
                    accentValue = true,
                )
                TabularStatItem(
                    label = "to review",
                    value = provisionalCount.toString().padStart(2, '0'),
                    accentValue = provisionalCount > 0,
                )
            }
        }

        if (isDegraded) {
            item(key = "degraded_notice") {
                HandledCard(borderColor = FlagshipError.copy(alpha = 0.5f)) {
                    Text(
                        text = "Running in degraded mode ($missingPermissionsCount missing)",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Some signals, calendar merging, or exact alarms are paused until permissions are granted.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    TextButton(onClick = onOpenDiagnostics) {
                        Text("Open Diagnostics", color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }

        if (provisionalCount > 0) {
            item(key = "review_callout") {
                HandledCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "$provisionalCount item(s) waiting in Review",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        TextButton(onClick = onOpenReviewTab) {
                            Text("Review", color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }

        if (nightBeforeTravel != null) {
            item(key = "p3_night_before_travel") {
                HandledCard(borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)) {
                    HandledChip(text = "✈ Tomorrow's travel hold", dotColor = ConfidenceHighDot)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = nightBeforeTravel.summaryLine,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        if (sections.isEmpty()) {
            item(key = "empty_home") {
                HandledCard {
                    Text(
                        text = "Your schedule is clear",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    if (!hasCalendarPermission) {
                        // Prompt H4 #3: never claim calendar reading is active if READ_CALENDAR isn't granted
                        Text(
                            text = "Handled watches allowed message notifications on-device. Grant calendar access to merge your own calendar events here too.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        HandledPrimaryButton(
                            text = "Allow calendar access",
                            onClick = onRequestCalendarPermission,
                        )
                    } else {
                        Text(
                            text = "Handled watches allowed message notifications and reads your calendar on-device — zero typing required.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        // Prompt H4 #4: when calendar events exist (or permission granted) but merged list is empty, show Diagnostics hint
                        if (totalCachedCalendarCount > 0 || calendarEvents.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "$totalCachedCalendarCount cached calendar event(s) exist on-device, but none fall in today's/upcoming sections. Inspect Calendar Sync in Diagnostics to see why.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            HandledSecondaryButton(
                                text = "Open Calendar Sync Diagnostics",
                                onClick = onOpenDiagnostics,
                            )
                        }
                    }
                }
            }
        } else {
            sections.forEach { section ->
                item(key = "header_${section.title}") {
                    Text(
                        text = section.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                items(section.items, key = { it.uniqueKey }) { item ->
                    val linkedEntry = item.scheduledEntry
                    val linkedLog = linkedEntry?.let { logByEntryId[it.id] }
                    val prepBriefForCard = remember(item, recentSignals, confirmedEntries) {
                        AnticipatorEngine.buildMeetingPrepBrief(
                            activity = item,
                            recentSignals = recentSignals,
                            allEntries = confirmedEntries,
                        )
                    }
                    UnifiedActivityCard(
                        item = item,
                        log = linkedLog,
                        prepBrief = prepBriefForCard,
                        onOpenPrepBrief = prepBriefForCard?.let { brief -> { activePrepBrief = brief } },
                        onOpenSource = { spec -> openSourceWithContactsCheck(spec) },
                        onMarkDone = linkedEntry?.let { e -> { onMarkDone(e) } },
                        onChangeTime = linkedEntry?.let { e -> { onChangeTime(e) } },
                        onCantMakeIt = linkedEntry?.let { e -> { onCantMakeIt(e) } },
                        onDismiss = linkedEntry?.let { e -> { onDismiss(e) } },
                        onDraftMessage = {
                            val resolvedPkg = linkedEntry?.sourcePackage ?: linkedLog?.packageName
                            val defaultCh = when {
                                resolvedPkg == "com.whatsapp" || resolvedPkg == "com.whatsapp.w4b" -> DraftChannel.WHATSAPP
                                resolvedPkg == "sms.inbox.observer" ||
                                    resolvedPkg == "sms.sent.observer" ||
                                    resolvedPkg == "com.google.android.apps.messaging" -> DraftChannel.SMS
                                resolvedPkg?.startsWith("email.") == true -> DraftChannel.EMAIL
                                linkedLog != null || resolvedPkg != null -> DraftChannel.REPLY
                                else -> DraftChannel.EMAIL
                            }
                            onDraftMessage(
                                OutboundDraftSeed(
                                    activityId = linkedEntry?.id,
                                    activityTitle = item.title,
                                    person = linkedEntry?.senderIdentifier?.takeIf { it.isNotBlank() } ?: item.person.orEmpty(),
                                    startMillis = item.startMillis,
                                    location = item.location,
                                    originalSignalText = linkedLog?.inputText,
                                    sourcePackage = resolvedPkg,
                                    senderKey = linkedEntry?.senderKey,
                                    defaultChannel = defaultCh,
                                ),
                            )
                        },
                        onTravelItinerary = {
                            onOpenTravelAction(item, linkedLog?.inputText, TravelSheetTab.ITINERARY)
                        },
                        onTravelHold = {
                            onOpenTravelAction(item, linkedLog?.inputText, TravelSheetTab.HOLDS)
                        },
                        onTravelChecklist = {
                            onOpenTravelAction(item, linkedLog?.inputText, TravelSheetTab.CHECKLIST)
                        },
                        onTravelBook = {
                            onBookTravel(item, linkedLog?.inputText)
                        },
                    )
                }
            }
        }

        // Prompt P3 #2: "Owed to you" follow-up chasing section (one-tap polite nudge via S3)
        if (owedEntries.isNotEmpty()) {
            item(key = "header_owed_to_you") {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Owed to you",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            items(owedEntries, key = { "owed_${it.id}" }) { owed ->
                HandledCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        HandledChip(text = "Owed · ${owed.person}", dotColor = ConfidenceLowDot)
                        HandledChip(text = HandledNotifier.formatHumanTime(owed.scheduledFor))
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = owed.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        HandledPrimaryButton(
                            text = "Polite nudge",
                            onClick = {
                                val pkg = owed.sourcePackage
                                val defaultCh = when {
                                    pkg == "com.whatsapp" || pkg == "com.whatsapp.w4b" -> DraftChannel.WHATSAPP
                                    pkg == "sms.inbox.observer" || pkg == "com.google.android.apps.messaging" -> DraftChannel.SMS
                                    pkg?.startsWith("email.") == true -> DraftChannel.EMAIL
                                    else -> DraftChannel.REPLY
                                }
                                onDraftMessage(
                                    OutboundDraftSeed(
                                        activityId = owed.id,
                                        activityTitle = owed.title,
                                        person = owed.senderIdentifier?.takeIf { it.isNotBlank() } ?: owed.person,
                                        startMillis = owed.scheduledFor,
                                        sourcePackage = pkg,
                                        senderKey = owed.senderKey,
                                        defaultChannel = defaultCh,
                                        prefilledBodyOverride = owed.owedNudgeDraft,
                                    ),
                                )
                            },
                        )
                        HandledSecondaryButton(
                            text = "Received / Done",
                            onClick = { onMarkDone(owed) },
                        )
                    }
                }
            }
        }

        // Prompt E4 #1: "Awaiting your reply" section under the day groups
        if (awaitingReplyEmails.isNotEmpty()) {
            item(key = "header_awaiting_reply") {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Awaiting your reply",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            items(awaitingReplyEmails, key = { "email_await_${it.id}" }) { mail ->
                val account = emailAccountsById[mail.accountId]
                val providerLabel = EmailAccountEntity.providerLabel(account?.provider ?: "IMAP")
                val ageText = remember(mail.receivedAt) { formatRelativeEmailAge(mail.receivedAt) }
                val deadlineText = remember(mail.deadlineMillis) {
                    mail.deadlineMillis?.let { HandledNotifier.formatHumanTime(it) }
                }
                val openEmailAction: () -> Unit = {
                    SourceDeepLinkLauncher.openEmailMessage(
                        context = context,
                        provider = account?.provider,
                        fromAddress = mail.fromAddress,
                        subject = mail.subject,
                        providerMessageUri = mail.providerMessageUri,
                    )
                }

                HandledCard(
                    modifier = Modifier.clickable(onClick = openEmailAction),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        HandledChip(
                            text = "✉ ${mail.fromName.ifBlank { mail.fromAddress }} · $providerLabel",
                            dotColor = if (mail.isActionNeeded || mail.hasDeadline) ConfidenceHighDot else ConfidenceLowDot,
                            onClick = openEmailAction,
                        )
                        HandledChip(text = ageText)
                        if (deadlineText != null) {
                            HandledChip(
                                text = "Due $deadlineText",
                                dotColor = FlagshipError,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        text = mail.subject,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )

                    if (mail.isActionNeeded) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Action needed · tap card to open thread",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        HandledPrimaryButton(
                            text = "Mark handled",
                            onClick = { onMarkEmailHandled(mail) },
                        )
                        HandledSecondaryButton(
                            text = "Reply / Draft",
                            onClick = {
                                onDraftMessage(
                                    OutboundDraftSeed(
                                        activityId = mail.scheduledEntryId,
                                        activityTitle = mail.subject,
                                        person = mail.fromAddress,
                                        startMillis = mail.deadlineMillis ?: mail.receivedAt,
                                        originalSignalText = mail.snippet.take(400),
                                        sourcePackage = EmailAccountEntity.packageTagForProvider(account?.provider ?: "IMAP"),
                                        defaultChannel = DraftChannel.EMAIL,
                                    ),
                                )
                            },
                        )
                        HandledSecondaryButton(
                            text = "Open ↗",
                            onClick = openEmailAction,
                        )
                    }
                }
            }
        }
    }
}

private fun formatRelativeEmailAge(receivedAtMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
    val diffMs = (nowMillis - receivedAtMillis).coerceAtLeast(0L)
    val mins = diffMs / 60_000L
    val hours = mins / 60L
    val days = hours / 24L
    return when {
        days >= 1L -> "${days}d ago"
        hours >= 1L -> "${hours}h ago"
        mins >= 1L -> "${mins}m ago"
        else -> "Just now"
    }
}

@Composable
private fun UnifiedActivityCard(
    item: UnifiedActivity,
    log: ExtractionLogEntity?,
    prepBrief: MeetingPrepBrief? = null,
    onOpenPrepBrief: (() -> Unit)? = null,
    onOpenSource: (SourceDeepLinkSpec) -> Unit,
    onMarkDone: (() -> Unit)?,
    onChangeTime: (() -> Unit)?,
    onCantMakeIt: (() -> Unit)?,
    onDismiss: (() -> Unit)?,
    onDraftMessage: () -> Unit,
    onTravelItinerary: () -> Unit,
    onTravelHold: () -> Unit,
    onTravelChecklist: () -> Unit,
    onTravelBook: () -> Unit,
) {
    val timeLabel = remember(item.startMillis) {
        HandledNotifier.formatHumanTime(item.startMillis)
    }
    val pct = (item.confidence * 100f).roundToInt()
    val isSnoozedGreyed = item.scheduledEntry?.reminderState == ScheduledEntryEntity.REMINDER_SNOOZED_IGNORED
    val dotColor = if (item.isHighConfidence) ConfidenceHighDot else ConfidenceLowDot
    val sourceSpec = remember(item.scheduledEntry, item.calendarEvent, log) {
        SourceDeepLinkResolver.buildSpec(
            entry = item.scheduledEntry,
            calendarEvent = item.calendarEvent,
            fallbackPackage = log?.packageName,
            senderKey = item.scheduledEntry?.senderKey,
        )
    }
    val hasDeepLink = sourceSpec.sourceKind != SourceKind.MANUAL
    val openSourceAction: () -> Unit = {
        if (hasDeepLink) {
            onOpenSource(sourceSpec)
        }
    }

    HandledCard(
        modifier = Modifier
            .alpha(if (isSnoozedGreyed) 0.55f else 1f)
            .then(if (hasDeepLink) Modifier.clickable(onClick = openSourceAction) else Modifier),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HandledChip(
                text = "${sourceSpec.appIconGlyph} ${item.sourceBadgeText}",
                dotColor = dotColor,
                onClick = if (hasDeepLink) openSourceAction else null,
            )
            HandledChip(text = timeLabel)
            // Prompt P2 #2: Show gatekeeper priority chip so the user can see the gate working
            item.scheduledEntry?.let { entry ->
                val pri = TriagePriority.fromKey(entry.triagePriority)
                HandledChip(
                    text = pri.label,
                    dotColor = when (pri) {
                        TriagePriority.NOW -> ConfidenceHighDot
                        TriagePriority.TODAY -> ConfidenceLowDot
                        TriagePriority.BACKGROUND -> null
                    },
                )
            }
            if (prepBrief != null && onOpenPrepBrief != null) {
                HandledChip(
                    text = if (prepBrief.isWithin30MinWindow) "Prep brief · soon" else "Prep brief",
                    dotColor = if (prepBrief.isWithin30MinWindow) ConfidenceHighDot else null,
                    onClick = onOpenPrepBrief,
                )
            }
            if (hasDeepLink) {
                HandledChip(
                    text = "Open ${sourceSpec.appBadgeLabel} ↗",
                    onClick = openSourceAction,
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = item.title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )

        if (!item.location.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = item.location,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (isSnoozedGreyed) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Snoozed · drops silently at start time if untouched",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (log != null && log.reasoning.isNotBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            ReasoningDisclosureChip(
                reasoning = log.reasoning,
                sourceLabel = "${item.sourceBadgeText} · ${log.engineName}",
                confidencePct = pct,
            )
        }

        if (item.isTravel) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                HandledChip(
                    text = if (item.travelItinerary != null) "Itinerary" else "Build itinerary",
                    dotColor = ConfidenceHighDot,
                    onClick = onTravelItinerary,
                )
                HandledChip(
                    text = if (item.travelItinerary?.holdsScheduled == true) "Travel hold · On" else "Travel hold",
                    dotColor = if (item.travelItinerary?.holdsScheduled == true) ConfidenceHighDot else null,
                    onClick = onTravelHold,
                )
                HandledChip(
                    text = "Prep checklist",
                    onClick = onTravelChecklist,
                )
                HandledChip(
                    text = "Book",
                    onClick = onTravelBook,
                )
            }
        }

        if (onMarkDone != null && onChangeTime != null && onCantMakeIt != null && onDismiss != null) {
            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HandledPrimaryButton(text = "Done", onClick = onMarkDone)
                HandledSecondaryButton(text = "Reply / Draft", onClick = onDraftMessage)
                HandledSecondaryButton(text = "Change", onClick = onChangeTime)
                TextButton(onClick = onCantMakeIt) {
                    Text(
                        "Can't make it",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                TextButton(onClick = onDismiss) {
                    Text(
                        "Dismiss",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        } else {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Read-only calendar event",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HandledSecondaryButton(text = "Draft message", onClick = onDraftMessage)
            }
        }
    }
}
