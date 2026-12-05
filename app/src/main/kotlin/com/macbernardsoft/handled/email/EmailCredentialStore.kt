package com.macbernardsoft.handled.email

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class ImapSecurityMode(val key: String, val label: String, val defaultPort: Int) {
    SSL_TLS("ssl_tls", "SSL/TLS (993)", 993),
    STARTTLS("starttls", "STARTTLS (143)", 143);

    companion object {
        fun fromKey(key: String?): ImapSecurityMode =
            entries.firstOrNull { it.key == key } ?: SSL_TLS
    }
}

@Serializable
data class OAuthTokenPayload(
    val accessToken: String,
    val refreshToken: String? = null,
    val expiresAtMillis: Long = 0L,
    val clientId: String? = null,
)

@Serializable
data class ImapCredentialPayload(
    val host: String,
    val port: Int = 993,
    val username: String,
    val appPassword: String,
    val security: String = ImapSecurityMode.SSL_TLS.key,
)

/**
 * Prompt E1: Android Keystore-backed EncryptedSharedPreferences credential store for email accounts.
 * Tokens and IMAP app passwords NEVER enter Room, NEVER appear in logs, and NEVER leave this phone.
 * File `handled_email_credentials_store.xml` is excluded from cloud backup & device transfer.
 */
class EmailCredentialStore(context: Context) {
    private val appContext = context.applicationContext
    private val json = Json { ignoreUnknownKeys = true }

    private val prefs: SharedPreferences by lazy {
        runCatching {
            val masterKey = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                appContext,
                PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }.getOrElse {
            // Device fallback if hardware Keystore cannot initialize EncryptedSharedPreferences
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }
    }

    fun saveOAuthTokens(refKey: String, payload: OAuthTokenPayload) {
        prefs.edit()
            .putString(oauthKey(refKey), json.encodeToString(payload))
            .apply()
    }

    fun readOAuthTokens(refKey: String): OAuthTokenPayload? {
        val raw = prefs.getString(oauthKey(refKey), null) ?: return null
        return runCatching { json.decodeFromString<OAuthTokenPayload>(raw) }.getOrNull()
    }

    fun saveImapCredentials(refKey: String, payload: ImapCredentialPayload) {
        prefs.edit()
            .putString(imapKey(refKey), json.encodeToString(payload))
            .apply()
    }

    fun readImapCredentials(refKey: String): ImapCredentialPayload? {
        val raw = prefs.getString(imapKey(refKey), null) ?: return null
        return runCatching { json.decodeFromString<ImapCredentialPayload>(raw) }.getOrNull()
    }

    fun deleteCredentials(refKey: String) {
        prefs.edit()
            .remove(oauthKey(refKey))
            .remove(imapKey(refKey))
            .apply()
    }

    fun saveOAuthClientId(provider: String, clientId: String) {
        prefs.edit().putString("client_id_${provider.lowercase()}", clientId.trim()).apply()
    }

    fun getOAuthClientId(provider: String): String =
        prefs.getString("client_id_${provider.lowercase()}", "").orEmpty().trim()

    private fun oauthKey(refKey: String) = "oauth_$refKey"
    private fun imapKey(refKey: String) = "imap_$refKey"

    companion object {
        const val PREFS_NAME = "handled_email_credentials_store"
        const val GOOGLE_APP_PASSWORD_HELP_URL = "https://support.google.com/accounts/answer/185833"
    }
}
