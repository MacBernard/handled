package com.macbernardsoft.handled.email

import android.content.Context
import android.util.Base64
import com.macbernardsoft.handled.data.EmailAccountEntity
import jakarta.mail.Address
import jakarta.mail.FetchProfile
import jakarta.mail.Folder
import jakarta.mail.Message
import jakarta.mail.Multipart
import jakarta.mail.Part
import jakarta.mail.Session
import jakarta.mail.UIDFolder
import jakarta.mail.internet.InternetAddress
import jakarta.mail.search.ComparisonTerm
import jakarta.mail.search.ReceivedDateTerm
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.util.Date
import java.util.Locale
import java.util.Properties

data class EmailFetchBatch(
    val messages: List<RawEmailInput>,
    val sentThreadLatestReplyMillis: Map<String, Long>,
    val newHistoryId: String?,
    val newLastImapUid: Long,
    val errorMessage: String? = null,
)

/**
 * Prompt E2: Direct on-device mail fetchers for Gmail API (incremental historyId),
 * Microsoft Graph API (Outlook Mail.Read), and IMAP (`com.sun.mail:jakarta.mail`, UID-based incremental fetch).
 *
 * Privacy invariants:
 * - Connects directly from the phone to the user's mail provider (zero Handled servers).
 * - Never downloads or stores attachments; snippets capped at 2000 characters.
 * - Never logs email addresses, subjects, or message content.
 */
object EmailFetchClient {
    const val MAX_SNIPPET_CHARS = 2000
    private const val SEVEN_DAYS_MS = 7L * 24L * 60L * 60L * 1000L
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 20_000

    suspend fun fetchForAccount(
        context: Context,
        account: EmailAccountEntity,
        credentialStore: EmailCredentialStore,
    ): EmailFetchBatch {
        return when (account.provider.uppercase(Locale.US)) {
            EmailAccountEntity.PROVIDER_GMAIL -> fetchGmail(context, account, credentialStore)
            EmailAccountEntity.PROVIDER_OUTLOOK -> fetchOutlook(account, credentialStore)
            else -> fetchImap(account, credentialStore)
        }
    }

    /**
     * Quick connection verification for IMAP account setup.
     */
    fun verifyImapConnection(creds: ImapCredentialPayload): Result<Unit> = runCatching {
        val props = buildImapProperties(creds)
        val session = Session.getInstance(props)
        val protocol = if (creds.security == ImapSecurityMode.STARTTLS.key) "imap" else "imaps"
        val store = session.getStore(protocol)
        try {
            store.connect(creds.host.trim(), creds.port, creds.username.trim(), creds.appPassword)
            val inbox = store.getFolder("INBOX")
            inbox.open(Folder.READ_ONLY)
            inbox.close(false)
        } finally {
            runCatching { store.close() }
        }
    }

    private suspend fun fetchGmail(
        context: Context,
        account: EmailAccountEntity,
        credentialStore: EmailCredentialStore,
    ): EmailFetchBatch {
        val token = EmailOAuthManager.refreshGmailTokenIfNeeded(context, account.credentialRefKey, credentialStore)
            ?: return EmailFetchBatch(
                messages = emptyList(),
                sentThreadLatestReplyMillis = emptyMap(),
                newHistoryId = account.lastHistoryId,
                newLastImapUid = account.lastImapUid,
                errorMessage = "Gmail token missing or expired. Reconnect account in Settings.",
            )

        return runCatching {
            val base = "https://gmail.googleapis.com/gmail/v1/users/me"
            val profileJson = httpGetJson("$base/profile", token)
            val latestHistoryId = profileJson.optString("historyId").takeIf { it.isNotBlank() } ?: account.lastHistoryId

            // 1. Collect Sent thread timestamps (last 14 days) to detect answered threads
            val sentMap = mutableMapOf<String, Long>()
            val sentList = httpGetJson("$base/messages?q=${URLEncoder.encode("in:sent newer_than:14d", "UTF-8")}&maxResults=100", token)
            val sentArr = sentList.optJSONArray("messages")
            if (sentArr != null) {
                for (i in 0 until sentArr.length()) {
                    val item = sentArr.optJSONObject(i) ?: continue
                    val id = item.optString("id")
                    val tid = item.optString("threadId")
                    if (id.isNotBlank() && tid.isNotBlank()) {
                        val meta = runCatching { httpGetJson("$base/messages/$id?format=minimal", token) }.getOrNull()
                        val ts = meta?.optString("internalDate")?.toLongOrNull() ?: 0L
                        if (ts > (sentMap[tid] ?: 0L)) sentMap[tid] = ts
                    }
                }
            }

            // 2. Fetch candidate message IDs incrementally via historyId, or 7-day full pull on first connect
            val messageIds = linkedSetOf<String>()
            var usedHistory = false
            if (!account.lastHistoryId.isNullOrBlank()) {
                val histRes = runCatching {
                    httpGetJson("$base/history?startHistoryId=${account.lastHistoryId}&historyTypes=messageAdded&maxResults=100", token)
                }.getOrNull()
                if (histRes != null) {
                    usedHistory = true
                    val histArr = histRes.optJSONArray("history")
                    if (histArr != null) {
                        for (i in 0 until histArr.length()) {
                            val h = histArr.optJSONObject(i) ?: continue
                            val added = h.optJSONArray("messagesAdded") ?: continue
                            for (j in 0 until added.length()) {
                                val msgObj = added.optJSONObject(j)?.optJSONObject("message") ?: continue
                                val id = msgObj.optString("id")
                                if (id.isNotBlank()) messageIds += id
                            }
                        }
                    }
                }
            }

            if (!usedHistory) {
                val inboxList = httpGetJson(
                    "$base/messages?q=${URLEncoder.encode("in:inbox newer_than:7d", "UTF-8")}&maxResults=60",
                    token,
                )
                val arr = inboxList.optJSONArray("messages")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val id = arr.optJSONObject(i)?.optString("id").orEmpty()
                        if (id.isNotBlank()) messageIds += id
                    }
                }
            }

            val parsed = messageIds.take(60).mapNotNull { id ->
                runCatching {
                    val full = httpGetJson("$base/messages/$id?format=full", token)
                    parseGmailMessage(full)
                }.getOrNull()
            }

            EmailFetchBatch(
                messages = parsed,
                sentThreadLatestReplyMillis = sentMap,
                newHistoryId = latestHistoryId,
                newLastImapUid = account.lastImapUid,
            )
        }.getOrElse { err ->
            EmailFetchBatch(
                messages = emptyList(),
                sentThreadLatestReplyMillis = emptyMap(),
                newHistoryId = account.lastHistoryId,
                newLastImapUid = account.lastImapUid,
                errorMessage = err.message ?: "Gmail sync failed",
            )
        }
    }

    private fun parseGmailMessage(obj: JSONObject): RawEmailInput? {
        val id = obj.optString("id").takeIf { it.isNotBlank() } ?: return null
        val threadId = obj.optString("threadId").ifBlank { id }
        val internalDate = obj.optString("internalDate").toLongOrNull() ?: System.currentTimeMillis()
        val payload = obj.optJSONObject("payload")
        val headers = mutableMapOf<String, String>()
        val hArr = payload?.optJSONArray("headers")
        if (hArr != null) {
            for (i in 0 until hArr.length()) {
                val h = hArr.optJSONObject(i) ?: continue
                headers[h.optString("name").lowercase(Locale.US)] = h.optString("value")
            }
        }
        val (fromName, fromAddr) = splitDisplayAndEmail(headers["from"].orEmpty())
        val toAddr = headers["to"].orEmpty()
        val subject = headers["subject"].orEmpty().ifBlank { "(No subject)" }
        val hasUnsub = headers.containsKey("list-unsubscribe")
        val bodyText = extractGmailPlainText(payload).ifBlank { obj.optString("snippet") }.take(MAX_SNIPPET_CHARS)

        return RawEmailInput(
            messageId = id,
            threadId = threadId,
            fromAddress = fromAddr,
            fromName = fromName.ifBlank { fromAddr },
            toAddress = toAddr,
            subject = subject,
            receivedAtMillis = internalDate,
            snippet = bodyText,
            hasListUnsubscribe = hasUnsub,
            providerMessageUri = "https://mail.google.com/mail/u/0/#inbox/$threadId",
        )
    }

    private fun extractGmailPlainText(payload: JSONObject?): String {
        if (payload == null) return ""
        val mime = payload.optString("mimeType")
        if (mime.equals("text/plain", ignoreCase = true)) {
            val data = payload.optJSONObject("body")?.optString("data").orEmpty()
            if (data.isNotBlank()) {
                return runCatching {
                    String(Base64.decode(data, Base64.URL_SAFE or Base64.NO_WRAP), Charsets.UTF_8)
                }.getOrDefault("")
            }
        }
        val parts = payload.optJSONArray("parts") ?: return ""
        for (i in 0 until parts.length()) {
            val p = parts.optJSONObject(i) ?: continue
            // Skip attachments completely
            if (p.optString("filename").isNotBlank()) continue
            val text = extractGmailPlainText(p)
            if (text.isNotBlank()) return text
        }
        return ""
    }

    private fun fetchOutlook(
        account: EmailAccountEntity,
        credentialStore: EmailCredentialStore,
    ): EmailFetchBatch {
        val token = credentialStore.readOAuthTokens(account.credentialRefKey)?.accessToken
            ?.takeIf { it.isNotBlank() }
            ?: return EmailFetchBatch(
                messages = emptyList(),
                sentThreadLatestReplyMillis = emptyMap(),
                newHistoryId = account.lastHistoryId,
                newLastImapUid = account.lastImapUid,
                errorMessage = "Outlook token missing or expired. Reconnect account in Settings.",
            )

        return runCatching {
            val sinceIso = Instant.ofEpochMilli(System.currentTimeMillis() - SEVEN_DAYS_MS).toString()
            val sentMap = mutableMapOf<String, Long>()
            val sentJson = httpGetJson(
                "https://graph.microsoft.com/v1.0/me/mailFolders/sentitems/messages?\$top=50&\$select=conversationId,sentDateTime",
                token,
            )
            val sentArr = sentJson.optJSONArray("value")
            if (sentArr != null) {
                for (i in 0 until sentArr.length()) {
                    val m = sentArr.optJSONObject(i) ?: continue
                    val cid = m.optString("conversationId")
                    val ts = runCatching { Instant.parse(m.optString("sentDateTime")).toEpochMilli() }.getOrDefault(0L)
                    if (cid.isNotBlank() && ts > (sentMap[cid] ?: 0L)) sentMap[cid] = ts
                }
            }

            val filter = URLEncoder.encode("receivedDateTime ge $sinceIso", "UTF-8")
            val inboxJson = httpGetJson(
                "https://graph.microsoft.com/v1.0/me/mailFolders/inbox/messages?\$top=50&\$filter=$filter&\$select=id,conversationId,from,toRecipients,subject,receivedDateTime,bodyPreview,webLink,internetMessageHeaders",
                token,
            )
            val valArr = inboxJson.optJSONArray("value")
            val parsed = mutableListOf<RawEmailInput>()
            if (valArr != null) {
                for (i in 0 until valArr.length()) {
                    val m = valArr.optJSONObject(i) ?: continue
                    val id = m.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val threadId = m.optString("conversationId").ifBlank { id }
                    val fromEmailObj = m.optJSONObject("from")?.optJSONObject("emailAddress")
                    val fromAddr = fromEmailObj?.optString("address").orEmpty()
                    val fromName = fromEmailObj?.optString("name").orEmpty().ifBlank { fromAddr }
                    val toArr = m.optJSONArray("toRecipients")
                    val toList = buildList {
                        if (toArr != null) {
                            for (t in 0 until toArr.length()) {
                                val a = toArr.optJSONObject(t)?.optJSONObject("emailAddress")?.optString("address")
                                if (!a.isNullOrBlank()) add(a)
                            }
                        }
                    }.joinToString(", ")
                    val receivedAt = runCatching {
                        Instant.parse(m.optString("receivedDateTime")).toEpochMilli()
                    }.getOrDefault(System.currentTimeMillis())
                    val headersArr = m.optJSONArray("internetMessageHeaders")
                    var hasUnsub = false
                    if (headersArr != null) {
                        for (h in 0 until headersArr.length()) {
                            if (headersArr.optJSONObject(h)?.optString("name")
                                    .equals("List-Unsubscribe", ignoreCase = true)
                            ) {
                                hasUnsub = true
                            }
                        }
                    }
                    parsed += RawEmailInput(
                        messageId = id,
                        threadId = threadId,
                        fromAddress = fromAddr,
                        fromName = fromName,
                        toAddress = toList,
                        subject = m.optString("subject").ifBlank { "(No subject)" },
                        receivedAtMillis = receivedAt,
                        snippet = m.optString("bodyPreview").take(MAX_SNIPPET_CHARS),
                        hasListUnsubscribe = hasUnsub,
                        providerMessageUri = m.optString("webLink").takeIf { it.isNotBlank() },
                    )
                }
            }

            EmailFetchBatch(
                messages = parsed,
                sentThreadLatestReplyMillis = sentMap,
                newHistoryId = account.lastHistoryId,
                newLastImapUid = account.lastImapUid,
            )
        }.getOrElse { err ->
            EmailFetchBatch(
                messages = emptyList(),
                sentThreadLatestReplyMillis = emptyMap(),
                newHistoryId = account.lastHistoryId,
                newLastImapUid = account.lastImapUid,
                errorMessage = err.message ?: "Outlook sync failed",
            )
        }
    }

    private fun fetchImap(
        account: EmailAccountEntity,
        credentialStore: EmailCredentialStore,
    ): EmailFetchBatch {
        val creds = credentialStore.readImapCredentials(account.credentialRefKey)
            ?: return EmailFetchBatch(
                messages = emptyList(),
                sentThreadLatestReplyMillis = emptyMap(),
                newHistoryId = account.lastHistoryId,
                newLastImapUid = account.lastImapUid,
                errorMessage = "IMAP credentials missing. Re-add account in Settings.",
            )

        return runCatching {
            val props = buildImapProperties(creds)
            val session = Session.getInstance(props)
            val protocol = if (creds.security == ImapSecurityMode.STARTTLS.key) "imap" else "imaps"
            val store = session.getStore(protocol)
            try {
                store.connect(creds.host.trim(), creds.port, creds.username.trim(), creds.appPassword)

                // 1. Inspect Sent folder for answered threads (by normalized subject thread key & In-Reply-To)
                val sentMap = mutableMapOf<String, Long>()
                val sentFolderNames = listOf("[Gmail]/Sent Mail", "Sent", "Sent Items", "Sent Messages", "INBOX.Sent")
                val sentFolder = sentFolderNames.firstNotNullOfOrNull { name ->
                    runCatching { store.getFolder(name)?.takeIf { it.exists() } }.getOrNull()
                }
                if (sentFolder != null) {
                    runCatching {
                        sentFolder.open(Folder.READ_ONLY)
                        val count = sentFolder.messageCount
                        if (count > 0) {
                            val start = (count - 79).coerceAtLeast(1)
                            val recentSent = sentFolder.getMessages(start, count)
                            val fp = FetchProfile().apply {
                                add(FetchProfile.Item.ENVELOPE)
                                add("In-Reply-To")
                            }
                            sentFolder.fetch(recentSent, fp)
                            recentSent.forEach { msg ->
                                val ts = (msg.sentDate ?: msg.receivedDate)?.time ?: 0L
                                val normKey = normalizeImapThreadKey(msg.subject.orEmpty())
                                if (normKey.isNotEmpty() && ts > (sentMap[normKey] ?: 0L)) {
                                    sentMap[normKey] = ts
                                }
                                msg.getHeader("In-Reply-To")?.firstOrNull()?.trim()?.let { replyTo ->
                                    if (replyTo.isNotEmpty() && ts > (sentMap[replyTo] ?: 0L)) {
                                        sentMap[replyTo] = ts
                                    }
                                }
                            }
                        }
                        sentFolder.close(false)
                    }
                }

                // 2. Fetch INBOX incrementally by UID (or last 7 days on first connect)
                val inbox = store.getFolder("INBOX")
                inbox.open(Folder.READ_ONLY)
                var highestUid = account.lastImapUid
                val uidFolder = inbox as? UIDFolder
                val rawMessages: Array<Message> = when {
                    uidFolder != null && account.lastImapUid > 0L -> {
                        uidFolder.getMessagesByUID(account.lastImapUid + 1L, UIDFolder.LASTUID)
                    }
                    else -> {
                        val sevenDaysAgo = Date(System.currentTimeMillis() - SEVEN_DAYS_MS)
                        runCatching {
                            inbox.search(ReceivedDateTerm(ComparisonTerm.GE, sevenDaysAgo))
                        }.getOrElse {
                            val total = inbox.messageCount
                            if (total > 0) inbox.getMessages((total - 49).coerceAtLeast(1), total) else emptyArray()
                        }
                    }
                }

                val parsed = mutableListOf<RawEmailInput>()
                val capped = rawMessages.takeLast(60)
                capped.forEach { msg ->
                    val uid = if (uidFolder != null) runCatching { uidFolder.getUID(msg) }.getOrDefault(0L) else 0L
                    if (uid > highestUid) highestUid = uid
                    val msgIdHeader = runCatching { msg.getHeader("Message-ID")?.firstOrNull()?.trim() }.getOrNull()
                    val msgId = msgIdHeader?.takeIf { it.isNotBlank() } ?: "imap_uid_$uid"
                    val subject = runCatching { msg.subject.orEmpty() }.getOrDefault("").ifBlank { "(No subject)" }
                    val threadKey = normalizeImapThreadKey(subject).ifBlank { msgId }
                    val fromInternet = runCatching { msg.from?.firstOrNull() as? InternetAddress }.getOrNull()
                    val fromAddr = fromInternet?.address?.trim().orEmpty()
                    val fromName = fromInternet?.personal?.trim()?.takeIf { it.isNotEmpty() } ?: fromAddr
                    val toAddr = runCatching {
                        msg.getRecipients(Message.RecipientType.TO)
                            ?.mapNotNull { (it as? InternetAddress)?.address ?: it.toString() }
                            ?.joinToString(", ")
                            .orEmpty()
                    }.getOrDefault("")
                    val receivedAt = runCatching { (msg.receivedDate ?: msg.sentDate)?.time }.getOrNull()
                        ?: System.currentTimeMillis()
                    val hasUnsub = runCatching { !msg.getHeader("List-Unsubscribe").isNullOrEmpty() }.getOrDefault(false)
                    val snippet = runCatching { extractImapPlainText(msg).take(MAX_SNIPPET_CHARS) }.getOrDefault("")

                    // If user replied directly to this Message-ID, also propagate sent timestamp under threadKey
                    val replyToTs = sentMap[msgId] ?: 0L
                    if (replyToTs > (sentMap[threadKey] ?: 0L)) {
                        sentMap[threadKey] = replyToTs
                    }

                    parsed += RawEmailInput(
                        messageId = msgId,
                        threadId = threadKey,
                        fromAddress = fromAddr,
                        fromName = fromName,
                        toAddress = toAddr,
                        subject = subject,
                        receivedAtMillis = receivedAt,
                        snippet = snippet,
                        hasListUnsubscribe = hasUnsub,
                        providerMessageUri = null,
                    )
                }
                inbox.close(false)

                EmailFetchBatch(
                    messages = parsed,
                    sentThreadLatestReplyMillis = sentMap,
                    newHistoryId = account.lastHistoryId,
                    newLastImapUid = highestUid,
                )
            } finally {
                runCatching { store.close() }
            }
        }.getOrElse { err ->
            EmailFetchBatch(
                messages = emptyList(),
                sentThreadLatestReplyMillis = emptyMap(),
                newHistoryId = account.lastHistoryId,
                newLastImapUid = account.lastImapUid,
                errorMessage = err.message ?: "IMAP sync failed",
            )
        }
    }

    private fun extractImapPlainText(part: Part): String {
        // Strictly skip attachments
        if (Part.ATTACHMENT.equals(part.disposition, ignoreCase = true)) return ""
        return when {
            part.isMimeType("text/plain") -> part.content?.toString().orEmpty()
            part.isMimeType("multipart/*") -> {
                val mp = part.content as? Multipart ?: return ""
                for (i in 0 until mp.count) {
                    val bp = mp.getBodyPart(i)
                    if (Part.ATTACHMENT.equals(bp.disposition, ignoreCase = true)) continue
                    val txt = extractImapPlainText(bp)
                    if (txt.isNotBlank()) return txt
                }
                ""
            }
            part.isMimeType("text/html") -> {
                part.content?.toString().orEmpty()
                    .replace(Regex("<[^>]+>"), " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
            }
            else -> ""
        }
    }

    private fun buildImapProperties(creds: ImapCredentialPayload): Properties = Properties().apply {
        val isStartTls = creds.security == ImapSecurityMode.STARTTLS.key
        val prefix = if (isStartTls) "mail.imap" else "mail.imaps"
        put("mail.store.protocol", if (isStartTls) "imap" else "imaps")
        put("$prefix.host", creds.host.trim())
        put("$prefix.port", creds.port.toString())
        put("$prefix.connectiontimeout", CONNECT_TIMEOUT_MS.toString())
        put("$prefix.timeout", READ_TIMEOUT_MS.toString())
        put("$prefix.writetimeout", CONNECT_TIMEOUT_MS.toString())
        if (isStartTls) {
            put("mail.imap.starttls.enable", "true")
            put("mail.imap.starttls.required", "true")
        } else {
            put("mail.imaps.ssl.enable", "true")
        }
    }

    private fun httpGetJson(urlString: String, bearerToken: String): JSONObject {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("Authorization", "Bearer $bearerToken")
            setRequestProperty("Accept", "application/json")
        }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code from mail provider")
            }
            JSONObject(body)
        } finally {
            conn.disconnect()
        }
    }

    internal fun normalizeImapThreadKey(subject: String): String =
        subject.lowercase(Locale.US)
            .replace(Regex("""^(?:(?:re|fwd|fw)\s*:\s*)+"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()

    internal fun splitDisplayAndEmail(headerValue: String): Pair<String, String> {
        val raw = headerValue.trim()
        val angleStart = raw.indexOf('<')
        val angleEnd = raw.indexOf('>')
        if (angleStart >= 0 && angleEnd > angleStart) {
            val name = raw.substring(0, angleStart).trim().trim('"')
            val email = raw.substring(angleStart + 1, angleEnd).trim()
            return name to email
        }
        return raw to raw
    }
}
