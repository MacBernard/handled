package com.macbernardsoft.handled.signals

/**
 * Single message extracted from Android MessagingStyle / ConversationStyle notification history.
 */
data class ConversationMessageInput(
    val sender: String?,
    val text: String,
    val timestamp: Long,
    val isSelf: Boolean = false,
    val senderKey: String? = null,
)

/**
 * Pure, framework-free snapshot of an incoming notification used by [NotificationFilter]
 * so full-body filtering, multi-message extraction, self-message detection, and attribution rules are JVM-testable.
 */
data class RawNotificationInput(
    val packageName: String,
    val postTime: Long,
    val isOngoing: Boolean,
    val isForegroundService: Boolean,
    val isNoClear: Boolean,
    val isGroupSummary: Boolean,
    val hasProgress: Boolean,
    val isMedia: Boolean,
    val isSilent: Boolean,
    val title: String?,
    val subText: String? = null,
    val selfDisplayName: String? = null,
    val conversationTitle: String?,
    val messagingPersonName: String?,
    val messagingPersonKey: String? = null,
    val latestMessageSender: String?,
    val latestMessageSenderKey: String? = null,
    val latestMessageText: String?,
    val messagingMessages: List<ConversationMessageInput> = emptyList(),
    val bigText: String?,
    val text: String?,
    val textLines: List<String>,
    val isGroupConversation: Boolean,
)

data class ParsedSignal(
    val packageName: String,
    val title: String,
    val sender: String,
    val text: String,
    val postedAt: Long,
    val isGroup: Boolean,
    val isSelf: Boolean = false,
    val senderKey: String? = null,
)

object NotificationFilter {
    private const val SELF_PACKAGE = "com.macbernardsoft.handled"

    /**
     * Prompt F5: extracts ALL full-body messages delivered in a notification — recovering every
     * per-sender message with timestamp from MessagingStyle/ConversationStyle, or falling back
     * to EXTRA_BIG_TEXT / EXTRA_TEXT / EXTRA_TEXT_LINES for single-body notifications.
     */
    fun filterAndParseAll(
        input: RawNotificationInput,
        allowedPackages: Set<String>,
    ): List<ParsedSignal> {
        if (input.packageName == SELF_PACKAGE) return emptyList()
        if (input.packageName !in allowedPackages) return emptyList()

        if (input.isOngoing || input.isForegroundService || input.isNoClear) return emptyList()
        if (input.isGroupSummary) return emptyList()
        if (input.hasProgress) return emptyList()
        if (input.isMedia) return emptyList()
        if (input.isSilent) return emptyList()

        val rawTitle = input.title?.trim().orEmpty()
        val conversationTitle = input.conversationTitle?.trim().orEmpty()
        val isGroup = input.isGroupConversation ||
            (conversationTitle.isNotEmpty() && conversationTitle != rawTitle) ||
            looksLikeGroupTitle(rawTitle)

        // 1. Multi-message MessagingStyle / ConversationStyle list (full bodies + per-sender timestamps)
        val nonEmptyStyleMessages = input.messagingMessages
            .map { it.copy(text = it.text.trim()) }
            .filter { it.text.isNotEmpty() }

        if (nonEmptyStyleMessages.isNotEmpty()) {
            return nonEmptyStyleMessages.map { msg ->
                val msgIsSelf = msg.isSelf || isSelfSenderName(msg.sender, input.selfDisplayName)
                val resolvedSender = if (msgIsSelf) {
                    SELF_SENDER
                } else {
                    resolveSender(
                        latestMessageSender = msg.sender,
                        messagingPersonName = input.messagingPersonName,
                        title = rawTitle,
                        conversationTitle = conversationTitle,
                        subText = input.subText,
                        isGroup = isGroup,
                    )
                }
                val resolvedTitle = when {
                    conversationTitle.isNotEmpty() -> conversationTitle
                    rawTitle.isNotEmpty() -> rawTitle
                    else -> resolvedSender
                }
                ParsedSignal(
                    packageName = input.packageName,
                    title = resolvedTitle,
                    sender = resolvedSender,
                    text = msg.text,
                    postedAt = if (msg.timestamp > 0L) msg.timestamp else input.postTime,
                    isGroup = isGroup,
                    isSelf = msgIsSelf,
                    senderKey = if (msgIsSelf) {
                        null
                    } else {
                        msg.senderKey?.trim()?.takeIf { it.isNotEmpty() }
                            ?: input.messagingPersonKey?.trim()?.takeIf { it.isNotEmpty() }
                    },
                )
            }
        }

        // 2. Single-body fallback preferring EXTRA_BIG_TEXT (full body) over truncated EXTRA_TEXT
        val resolvedText = listOfNotNull(
            input.latestMessageText,
            input.bigText,
            input.text,
            input.textLines.takeIf { it.isNotEmpty() }?.joinToString("\n"),
        )
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() }
            ?: return emptyList()

        val fallbackIsSelf = isSelfSenderName(input.latestMessageSender, input.selfDisplayName) ||
            hasSelfTitlePrefix(rawTitle, input.selfDisplayName)

        val resolvedSender = if (fallbackIsSelf) {
            SELF_SENDER
        } else {
            resolveSender(
                latestMessageSender = input.latestMessageSender,
                messagingPersonName = input.messagingPersonName,
                title = rawTitle,
                conversationTitle = conversationTitle,
                subText = input.subText,
                isGroup = isGroup,
            )
        }

        val resolvedTitle = when {
            conversationTitle.isNotEmpty() -> conversationTitle
            rawTitle.isNotEmpty() -> rawTitle
            else -> resolvedSender
        }

        return listOf(
            ParsedSignal(
                packageName = input.packageName,
                title = resolvedTitle,
                sender = resolvedSender,
                text = resolvedText,
                postedAt = input.postTime,
                isGroup = isGroup,
                isSelf = fallbackIsSelf,
                senderKey = if (fallbackIsSelf) {
                    null
                } else {
                    input.latestMessageSenderKey?.trim()?.takeIf { it.isNotEmpty() }
                        ?: input.messagingPersonKey?.trim()?.takeIf { it.isNotEmpty() }
                },
            ),
        )
    }

    /**
     * Convenience single-signal wrapper returning the latest message in the notification.
     */
    fun filterAndParse(
        input: RawNotificationInput,
        allowedPackages: Set<String>,
    ): ParsedSignal? = filterAndParseAll(input, allowedPackages).lastOrNull()

    private fun resolveSender(
        latestMessageSender: String?,
        messagingPersonName: String?,
        title: String,
        conversationTitle: String,
        subText: String?,
        isGroup: Boolean,
    ): String {
        val fromMessage = latestMessageSender?.trim().orEmpty()
        if (fromMessage.isNotEmpty()) return fromMessage

        val fromPerson = messagingPersonName?.trim().orEmpty()
        if (fromPerson.isNotEmpty()) return fromPerson

        if (isGroup && title.contains(": ")) {
            val afterColon = title.substringAfter(": ").trim()
            if (afterColon.isNotEmpty()) return afterColon
        }

        if (title.isNotEmpty()) return title
        if (conversationTitle.isNotEmpty()) return conversationTitle
        val fromSub = subText?.trim().orEmpty()
        if (fromSub.isNotEmpty()) return fromSub
        return "Unknown"
    }

    private fun looksLikeGroupTitle(title: String): Boolean {
        if (!title.contains(": ")) return false
        val prefix = title.substringBefore(": ").trim()
        val suffix = title.substringAfter(": ").trim()
        return prefix.isNotEmpty() && suffix.isNotEmpty()
    }

    internal fun isSelfSenderName(sender: String?, selfDisplayName: String?): Boolean {
        val clean = sender?.trim().orEmpty()
        if (clean.isEmpty()) return false
        if (clean.equals("you", ignoreCase = true) || clean.equals("me", ignoreCase = true) || clean.equals("self", ignoreCase = true)) {
            return true
        }
        val selfName = selfDisplayName?.trim().orEmpty()
        return selfName.isNotEmpty() && clean.equals(selfName, ignoreCase = true)
    }

    internal fun hasSelfTitlePrefix(title: String, selfDisplayName: String?): Boolean {
        val clean = title.trim()
        if (clean.startsWith("You:", ignoreCase = true) || clean.startsWith("Me:", ignoreCase = true)) {
            return true
        }
        if (clean.endsWith(": You", ignoreCase = true) || clean.endsWith(": Me", ignoreCase = true)) {
            return true
        }
        val selfName = selfDisplayName?.trim().orEmpty()
        if (selfName.isNotEmpty()) {
            if (clean.startsWith("$selfName:", ignoreCase = true) || clean.endsWith(": $selfName", ignoreCase = true)) {
                return true
            }
        }
        return false
    }

    const val SELF_SENDER = "Self"
}
