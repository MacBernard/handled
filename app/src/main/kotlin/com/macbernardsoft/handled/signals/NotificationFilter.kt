package com.macbernardsoft.handled.signals

/**
 * Pure, framework-free snapshot of an incoming notification used by [NotificationFilter]
 * so filtering and attribution rules are thoroughly unit-testable on the JVM.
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
    val conversationTitle: String?,
    val messagingPersonName: String?,
    val latestMessageSender: String?,
    val latestMessageText: String?,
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
)

object NotificationFilter {
    private const val SELF_PACKAGE = "com.macbernardsoft.handled"

    fun filterAndParse(
        input: RawNotificationInput,
        allowedPackages: Set<String>,
    ): ParsedSignal? {
        if (input.packageName == SELF_PACKAGE) return null
        if (input.packageName !in allowedPackages) return null

        if (input.isOngoing || input.isForegroundService || input.isNoClear) return null
        if (input.isGroupSummary) return null
        if (input.hasProgress) return null
        if (input.isMedia) return null
        if (input.isSilent) return null

        val resolvedText = listOfNotNull(
            input.latestMessageText,
            input.bigText,
            input.text,
            input.textLines.lastOrNull(),
        )
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() }
            ?: return null

        val rawTitle = input.title?.trim().orEmpty()
        val conversationTitle = input.conversationTitle?.trim().orEmpty()
        val isGroup = input.isGroupConversation ||
            (conversationTitle.isNotEmpty() && conversationTitle != rawTitle) ||
            looksLikeGroupTitle(rawTitle)

        val resolvedSender = resolveSender(
            latestMessageSender = input.latestMessageSender,
            messagingPersonName = input.messagingPersonName,
            title = rawTitle,
            conversationTitle = conversationTitle,
            isGroup = isGroup,
        )

        val resolvedTitle = when {
            conversationTitle.isNotEmpty() -> conversationTitle
            rawTitle.isNotEmpty() -> rawTitle
            else -> resolvedSender
        }

        return ParsedSignal(
            packageName = input.packageName,
            title = resolvedTitle,
            sender = resolvedSender,
            text = resolvedText,
            postedAt = input.postTime,
            isGroup = isGroup,
        )
    }

    private fun resolveSender(
        latestMessageSender: String?,
        messagingPersonName: String?,
        title: String,
        conversationTitle: String,
        isGroup: Boolean,
    ): String {
        val fromMessage = latestMessageSender?.trim().orEmpty()
        if (fromMessage.isNotEmpty()) return fromMessage

        val fromPerson = messagingPersonName?.trim().orEmpty()
        if (fromPerson.isNotEmpty()) return fromPerson

        // WhatsApp & Telegram group notifications often format title as "Group Name: Sender Name"
        if (isGroup && title.contains(": ")) {
            val afterColon = title.substringAfter(": ").trim()
            if (afterColon.isNotEmpty()) return afterColon
        }

        if (title.isNotEmpty()) return title
        if (conversationTitle.isNotEmpty()) return conversationTitle
        return "Unknown"
    }

    private fun looksLikeGroupTitle(title: String): Boolean {
        if (!title.contains(": ")) return false
        val prefix = title.substringBefore(": ").trim()
        val suffix = title.substringAfter(": ").trim()
        return prefix.isNotEmpty() && suffix.isNotEmpty()
    }
}
