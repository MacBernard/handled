package com.macbernardsoft.handled.ui.components

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.macbernardsoft.handled.data.EmailAccountEntity
import com.macbernardsoft.handled.email.EmailCredentialStore
import com.macbernardsoft.handled.email.EmailFetchClient
import com.macbernardsoft.handled.email.EmailOAuthManager
import com.macbernardsoft.handled.email.ImapCredentialPayload
import com.macbernardsoft.handled.email.ImapSecurityMode
import com.macbernardsoft.handled.email.OAuthTokenPayload
import com.macbernardsoft.handled.ui.theme.ConfidenceHighDot
import com.macbernardsoft.handled.ui.theme.FlagshipError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.openid.appauth.AuthorizationService

/**
 * Prompt E1: Connect up to 5 personal/work email accounts on-device:
 * - Gmail (Google OAuth via AppAuth, scope https://mail.google.com/)
 * - Outlook / Microsoft (Microsoft OAuth via MSAL, scope Mail.Read)
 * - Other (IMAP via Jakarta Mail: host, port, username, App password, SSL/TLS or STARTTLS)
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddEmailAccountSheet(
    onDismiss: () -> Unit,
    onSaveOAuthAccount: (
        address: String,
        displayName: String,
        provider: String,
        tokenPayload: OAuthTokenPayload,
    ) -> Unit,
    onSaveImapAccount: (
        address: String,
        displayName: String,
        credentials: ImapCredentialPayload,
    ) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialStore = remember(context) { EmailCredentialStore(context) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var selectedProvider by remember { mutableStateOf(EmailAccountEntity.PROVIDER_GMAIL) }
    var emailAddress by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }

    // OAuth Client ID fields (stored locally in Keystore-backed prefs)
    var googleClientId by remember { mutableStateOf(credentialStore.getOAuthClientId("gmail")) }
    var microsoftClientId by remember { mutableStateOf(credentialStore.getOAuthClientId("outlook")) }
    var activeAuthService by remember { mutableStateOf<AuthorizationService?>(null) }

    // IMAP fields
    var imapHost by remember { mutableStateOf("imap.gmail.com") }
    var imapPort by remember { mutableStateOf("993") }
    var imapUsername by remember { mutableStateOf("") }
    var imapAppPassword by remember { mutableStateOf("") }
    var imapSecurity by remember { mutableStateOf(ImapSecurityMode.SSL_TLS) }

    var isWorking by remember { mutableStateOf(false) }
    var statusError by remember { mutableStateOf<String?>(null) }

    val gmailAuthLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        activeAuthService?.dispose()
        activeAuthService = null
        isWorking = true
        statusError = null
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                EmailOAuthManager.handleGmailAuthResult(
                    context = context,
                    resultIntent = result.data,
                    googleClientId = googleClientId,
                )
            }
            isWorking = false
            if (outcome.success && outcome.tokenPayload != null) {
                val cleanAddr = (outcome.emailAddress ?: emailAddress).trim()
                if (cleanAddr.isEmpty()) {
                    statusError = "Enter your Gmail address above before completing sign-in."
                } else {
                    onSaveOAuthAccount(
                        cleanAddr,
                        displayName.trim().ifEmpty { "Personal Gmail" },
                        EmailAccountEntity.PROVIDER_GMAIL,
                        outcome.tokenPayload,
                    )
                }
            } else {
                statusError = outcome.errorMessage ?: "Google sign-in did not complete."
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = {
            activeAuthService?.dispose()
            activeAuthService = null
            onDismiss()
        },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Add email account",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "Handled reads your mail on-device to catch what needs you. Credentials never leave this phone.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // Provider picker pills
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    EmailAccountEntity.PROVIDER_GMAIL to "Gmail (Google)",
                    EmailAccountEntity.PROVIDER_OUTLOOK to "Outlook / Microsoft",
                    EmailAccountEntity.PROVIDER_IMAP to "Other (IMAP)",
                ).forEach { (code, label) ->
                    HandledChip(
                        text = label,
                        dotColor = if (selectedProvider == code) ConfidenceHighDot else null,
                        onClick = {
                            selectedProvider = code
                            statusError = null
                        },
                    )
                }
            }

            OutlinedTextField(
                value = emailAddress,
                onValueChange = {
                    emailAddress = it
                    if (selectedProvider == EmailAccountEntity.PROVIDER_IMAP && imapUsername.isBlank()) {
                        imapUsername = it
                    }
                },
                label = { Text("Email address") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = displayName,
                onValueChange = { displayName = it },
                label = { Text("Label (e.g. Work or Personal)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            when (selectedProvider) {
                EmailAccountEntity.PROVIDER_GMAIL -> {
                    Text(
                        text = "Uses on-device OAuth (AppAuth) with read-only Gmail scope — never stores your Google password.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = googleClientId,
                        onValueChange = { googleClientId = it },
                        label = { Text("Google OAuth Android Client ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    HandledPrimaryButton(
                        text = if (isWorking) "Signing in…" else "Sign in with Google",
                        enabled = !isWorking && emailAddress.contains("@") && googleClientId.isNotBlank(),
                        onClick = {
                            statusError = null
                            credentialStore.saveOAuthClientId("gmail", googleClientId)
                            val (service, intent) = EmailOAuthManager.buildGmailAuthorizationIntent(
                                context = context,
                                googleClientId = googleClientId,
                            )
                            activeAuthService = service
                            gmailAuthLauncher.launch(intent)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(
                        onClick = {
                            selectedProvider = EmailAccountEntity.PROVIDER_IMAP
                            imapHost = "imap.gmail.com"
                            imapPort = "993"
                            imapSecurity = ImapSecurityMode.SSL_TLS
                            imapUsername = emailAddress
                        },
                    ) {
                        Text(
                            "Or connect Gmail via IMAP App Password →",
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                EmailAccountEntity.PROVIDER_OUTLOOK -> {
                    Text(
                        text = "Uses Microsoft MSAL on-device with Mail.Read scope — never stores your Microsoft password.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = microsoftClientId,
                        onValueChange = { microsoftClientId = it },
                        label = { Text("Microsoft Azure App Client ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    HandledPrimaryButton(
                        text = if (isWorking) "Signing in…" else "Sign in with Microsoft",
                        enabled = !isWorking && microsoftClientId.isNotBlank(),
                        onClick = {
                            val activity = context as? Activity
                            if (activity == null) {
                                statusError = "Unable to start Microsoft sign-in from this context."
                                return@HandledPrimaryButton
                            }
                            isWorking = true
                            statusError = null
                            credentialStore.saveOAuthClientId("outlook", microsoftClientId)
                            scope.launch {
                                val outcome = EmailOAuthManager.signInOutlookWithMsal(
                                    activity = activity,
                                    microsoftClientId = microsoftClientId,
                                )
                                isWorking = false
                                if (outcome.success && outcome.tokenPayload != null) {
                                    val cleanAddr = (outcome.emailAddress ?: emailAddress).trim()
                                    if (cleanAddr.isEmpty()) {
                                        statusError = "Enter your Outlook email address above."
                                    } else {
                                        onSaveOAuthAccount(
                                            cleanAddr,
                                            displayName.trim().ifEmpty { "Work Outlook" },
                                            EmailAccountEntity.PROVIDER_OUTLOOK,
                                            outcome.tokenPayload,
                                        )
                                    }
                                } else {
                                    statusError = outcome.errorMessage ?: "Microsoft sign-in did not complete."
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(
                        onClick = {
                            selectedProvider = EmailAccountEntity.PROVIDER_IMAP
                            imapHost = "outlook.office365.com"
                            imapPort = "993"
                            imapSecurity = ImapSecurityMode.SSL_TLS
                            imapUsername = emailAddress
                        },
                    ) {
                        Text(
                            "Or connect Outlook via IMAP App Password →",
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                else -> {
                    // Quick IMAP server presets
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        HandledChip(
                            text = "Gmail IMAP",
                            onClick = {
                                imapHost = "imap.gmail.com"
                                imapPort = "993"
                                imapSecurity = ImapSecurityMode.SSL_TLS
                            },
                        )
                        HandledChip(
                            text = "Outlook IMAP",
                            onClick = {
                                imapHost = "outlook.office365.com"
                                imapPort = "993"
                                imapSecurity = ImapSecurityMode.SSL_TLS
                            },
                        )
                        HandledChip(
                            text = "Yahoo IMAP",
                            onClick = {
                                imapHost = "imap.mail.yahoo.com"
                                imapPort = "993"
                                imapSecurity = ImapSecurityMode.SSL_TLS
                            },
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = imapHost,
                            onValueChange = { imapHost = it },
                            label = { Text("IMAP host") },
                            singleLine = true,
                            modifier = Modifier.weight(2f),
                        )
                        OutlinedTextField(
                            value = imapPort,
                            onValueChange = { imapPort = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Port") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ImapSecurityMode.entries.forEach { sec ->
                            HandledChip(
                                text = sec.label,
                                dotColor = if (imapSecurity == sec) ConfidenceHighDot else null,
                                onClick = {
                                    imapSecurity = sec
                                    imapPort = sec.defaultPort.toString()
                                },
                            )
                        }
                    }

                    OutlinedTextField(
                        value = imapUsername,
                        onValueChange = { imapUsername = it },
                        label = { Text("Username (usually your full email)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OutlinedTextField(
                        value = imapAppPassword,
                        onValueChange = { imapAppPassword = it },
                        label = { Text("App password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    TextButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(
                                        Intent.ACTION_VIEW,
                                        Uri.parse(EmailCredentialStore.GOOGLE_APP_PASSWORD_HELP_URL),
                                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        },
                    ) {
                        Text(
                            "Need a Google App Password? Open Google help ↗",
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }

                    HandledPrimaryButton(
                        text = if (isWorking) "Verifying IMAP…" else "Verify & connect IMAP",
                        enabled = !isWorking &&
                            emailAddress.contains("@") &&
                            imapHost.isNotBlank() &&
                            imapAppPassword.isNotBlank(),
                        onClick = {
                            val creds = ImapCredentialPayload(
                                host = imapHost.trim(),
                                port = imapPort.toIntOrNull() ?: imapSecurity.defaultPort,
                                username = imapUsername.trim().ifEmpty { emailAddress.trim() },
                                appPassword = imapAppPassword,
                                security = imapSecurity.key,
                            )
                            isWorking = true
                            statusError = null
                            scope.launch {
                                val res = withContext(Dispatchers.IO) {
                                    EmailFetchClient.verifyImapConnection(creds)
                                }
                                isWorking = false
                                if (res.isSuccess) {
                                    onSaveImapAccount(
                                        emailAddress.trim(),
                                        displayName.trim().ifEmpty { emailAddress.trim().substringBefore('@') },
                                        creds,
                                    )
                                } else {
                                    statusError = res.exceptionOrNull()?.message
                                        ?: "IMAP login failed. Check host, port, security, and App password."
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            if (!statusError.isNullOrBlank()) {
                Text(
                    text = statusError.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = FlagshipError,
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
        }
    }
}
