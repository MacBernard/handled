package com.macbernardsoft.handled.email

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.microsoft.identity.client.AuthenticationCallback
import com.microsoft.identity.client.IAuthenticationResult
import com.microsoft.identity.client.IPublicClientApplication
import com.microsoft.identity.client.ISingleAccountPublicClientApplication
import com.microsoft.identity.client.PublicClientApplication
import com.microsoft.identity.client.SignInParameters
import com.microsoft.identity.client.exception.MsalException
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.AuthorizationService
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.GrantTypeValues
import net.openid.appauth.ResponseTypeValues
import net.openid.appauth.TokenRequest
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

data class OAuthSignInOutcome(
    val success: Boolean,
    val emailAddress: String? = null,
    val tokenPayload: OAuthTokenPayload? = null,
    val errorMessage: String? = null,
)

/**
 * Prompt E1: On-device OAuth 2.0 managers for Gmail (AppAuth `net.openid:appauth`, scope `https://mail.google.com/`)
 * and Microsoft Outlook (MSAL `com.microsoft.identity.client:msal`, scope `Mail.Read`).
 * Tokens are persisted exclusively in Keystore-backed [EmailCredentialStore].
 */
object EmailOAuthManager {
    const val GMAIL_SCOPE = "https://mail.google.com/"
    const val OUTLOOK_SCOPE = "Mail.Read"
    private const val GMAIL_AUTH_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth"
    private const val GMAIL_TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token"
    const val APPAUTH_REDIRECT_URI = "com.macbernardsoft.handled:/oauth2redirect"

    fun buildGmailAuthorizationIntent(
        context: Context,
        googleClientId: String,
    ): Pair<AuthorizationService, Intent> {
        val serviceConfig = AuthorizationServiceConfiguration(
            Uri.parse(GMAIL_AUTH_ENDPOINT),
            Uri.parse(GMAIL_TOKEN_ENDPOINT),
        )
        val authRequest = AuthorizationRequest.Builder(
            serviceConfig,
            googleClientId.trim(),
            ResponseTypeValues.CODE,
            Uri.parse(APPAUTH_REDIRECT_URI),
        )
            .setScopes(GMAIL_SCOPE, "email", "profile")
            .setAdditionalParameters(mapOf("access_type" to "offline", "prompt" to "consent"))
            .build()
        val authService = AuthorizationService(context)
        return authService to authService.getAuthorizationRequestIntent(authRequest)
    }

    suspend fun handleGmailAuthResult(
        context: Context,
        resultIntent: Intent?,
        googleClientId: String,
    ): OAuthSignInOutcome {
        if (resultIntent == null) {
            return OAuthSignInOutcome(false, errorMessage = "Google sign-in was cancelled.")
        }
        val resp = AuthorizationResponse.fromIntent(resultIntent)
        val ex = AuthorizationException.fromIntent(resultIntent)
        if (resp == null) {
            return OAuthSignInOutcome(
                false,
                errorMessage = ex?.errorDescription ?: ex?.message ?: "Google sign-in failed.",
            )
        }
        val authService = AuthorizationService(context.applicationContext)
        return try {
            suspendCoroutine { cont ->
                authService.performTokenRequest(resp.createTokenExchangeRequest()) { tokenResp, tokenEx ->
                    val access = tokenResp?.accessToken
                    if (!access.isNullOrBlank()) {
                        val payload = OAuthTokenPayload(
                            accessToken = access,
                            refreshToken = tokenResp.refreshToken,
                            expiresAtMillis = tokenResp.accessTokenExpirationTime ?: (System.currentTimeMillis() + 3_500_000L),
                            clientId = googleClientId.trim(),
                        )
                        cont.resume(OAuthSignInOutcome(true, tokenPayload = payload))
                    } else {
                        cont.resume(
                            OAuthSignInOutcome(
                                false,
                                errorMessage = tokenEx?.errorDescription ?: tokenEx?.message ?: "Token exchange failed.",
                            ),
                        )
                    }
                }
            }
        } finally {
            authService.dispose()
        }
    }

    suspend fun refreshGmailTokenIfNeeded(
        context: Context,
        refKey: String,
        credentialStore: EmailCredentialStore,
    ): String? {
        val current = credentialStore.readOAuthTokens(refKey) ?: return null
        val now = System.currentTimeMillis()
        if (current.accessToken.isNotBlank() && current.expiresAtMillis > now + 60_000L) {
            return current.accessToken
        }
        val refresh = current.refreshToken ?: return current.accessToken.takeIf { it.isNotBlank() }
        val clientId = current.clientId?.takeIf { it.isNotBlank() }
            ?: credentialStore.getOAuthClientId("gmail").takeIf { it.isNotBlank() }
            ?: return current.accessToken.takeIf { it.isNotBlank() }

        val config = AuthorizationServiceConfiguration(
            Uri.parse(GMAIL_AUTH_ENDPOINT),
            Uri.parse(GMAIL_TOKEN_ENDPOINT),
        )
        val tokenReq = TokenRequest.Builder(config, clientId)
            .setGrantType(GrantTypeValues.REFRESH_TOKEN)
            .setRefreshToken(refresh)
            .build()

        val authService = AuthorizationService(context.applicationContext)
        return try {
            suspendCoroutine { cont ->
                authService.performTokenRequest(tokenReq) { resp, _ ->
                    val newAccess = resp?.accessToken
                    if (!newAccess.isNullOrBlank()) {
                        val updated = current.copy(
                            accessToken = newAccess,
                            refreshToken = resp.refreshToken ?: current.refreshToken,
                            expiresAtMillis = resp.accessTokenExpirationTime ?: (now + 3_500_000L),
                        )
                        credentialStore.saveOAuthTokens(refKey, updated)
                        cont.resume(newAccess)
                    } else {
                        cont.resume(current.accessToken.takeIf { it.isNotBlank() })
                    }
                }
            }
        } finally {
            authService.dispose()
        }
    }

    /**
     * Prompt E1: Microsoft Outlook OAuth sign-in via MSAL (`com.microsoft.identity.client:msal`)
     * requesting `Mail.Read`. Writes an ephemeral MSAL JSON config with the configured client ID.
     */
    suspend fun signInOutlookWithMsal(
        activity: Activity,
        microsoftClientId: String,
    ): OAuthSignInOutcome {
        val cleanClientId = microsoftClientId.trim()
        if (cleanClientId.isEmpty()) {
            return OAuthSignInOutcome(
                false,
                errorMessage = "Enter a Microsoft Azure App Client ID (or use IMAP with an App Password).",
            )
        }
        val configFile = writeMsalConfigFile(activity.applicationContext, cleanClientId)
        return suspendCoroutine { cont ->
            PublicClientApplication.createSingleAccountPublicClientApplication(
                activity.applicationContext,
                configFile,
                object : IPublicClientApplication.ISingleAccountApplicationCreatedListener {
                    override fun onCreated(application: ISingleAccountPublicClientApplication) {
                        val params = SignInParameters.builder()
                            .withActivity(activity)
                            .withScopes(listOf(OUTLOOK_SCOPE))
                            .withCallback(object : AuthenticationCallback {
                                override fun onSuccess(authenticationResult: IAuthenticationResult) {
                                    val email = authenticationResult.account?.username
                                    val payload = OAuthTokenPayload(
                                        accessToken = authenticationResult.accessToken,
                                        refreshToken = null,
                                        expiresAtMillis = authenticationResult.expiresOn.time,
                                        clientId = cleanClientId,
                                    )
                                    cont.resume(
                                        OAuthSignInOutcome(
                                            success = true,
                                            emailAddress = email,
                                            tokenPayload = payload,
                                        ),
                                    )
                                }

                                override fun onError(exception: MsalException) {
                                    cont.resume(
                                        OAuthSignInOutcome(
                                            success = false,
                                            errorMessage = exception.message ?: "Microsoft sign-in failed.",
                                        ),
                                    )
                                }

                                override fun onCancel() {
                                    cont.resume(OAuthSignInOutcome(false, errorMessage = "Microsoft sign-in was cancelled."))
                                }
                            })
                            .build()
                        application.signIn(params)
                    }

                    override fun onError(exception: MsalException) {
                        cont.resume(
                            OAuthSignInOutcome(
                                success = false,
                                errorMessage = exception.message ?: "Could not initialize MSAL.",
                            ),
                        )
                    }
                },
            )
        }
    }

    private fun writeMsalConfigFile(context: Context, clientId: String): File {
        val configJson = JSONObject().apply {
            put("client_id", clientId)
            put("authorization_user_agent", "DEFAULT")
            put("redirect_uri", "msauth://${context.packageName}/oauth2redirect")
            put("account_mode", "SINGLE")
            put("broker_redirect_uri_registered", false)
            put(
                "authorities",
                JSONArray().put(
                    JSONObject().apply {
                        put("type", "AAD")
                        put(
                            "audience",
                            JSONObject().apply {
                                put("type", "AzureADandPersonalMicrosoftAccount")
                            },
                        )
                    },
                ),
            )
        }
        val file = File(context.noBackupFilesDir, "handled_msal_config.json")
        file.writeText(configJson.toString(2))
        return file
    }
}
