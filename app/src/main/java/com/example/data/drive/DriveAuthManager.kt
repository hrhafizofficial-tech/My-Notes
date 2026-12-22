package com.example.data.drive

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.result.IntentSenderRequest
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import com.example.data.preferences.AppPreferences
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.security.MessageDigest
import kotlin.coroutines.resume

class DriveAuthManager(
    private val context: Context,
    private val preferences: AppPreferences,
    private val okHttpClient: OkHttpClient
) {
    companion object {
        const val SCOPE_DRIVE_FILE = "https://www.googleapis.com/auth/drive.file"
        const val SCOPE_EMAIL = "https://www.googleapis.com/auth/userinfo.email"
        const val SCOPE_PROFILE = "https://www.googleapis.com/auth/userinfo.profile"
        const val SCOPE_OPENID = "openid"
    }

    sealed class AuthLaunchResult {
        data class Authorized(val email: String?, val name: String?, val accessToken: String) : AuthLaunchResult()
        data class NeedsConsent(val intentSenderRequest: IntentSenderRequest) : AuthLaunchResult()
        data class Failed(val message: String) : AuthLaunchResult()
    }

    suspend fun requestDriveAuthorization(activity: Activity): AuthLaunchResult {
        val scopes = listOf(
            Scope(SCOPE_DRIVE_FILE),
            Scope(SCOPE_EMAIL),
            Scope(SCOPE_PROFILE),
            Scope(SCOPE_OPENID)
        )
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(scopes)
            .build()

        return suspendCancellableCoroutine { cont ->
            Identity.getAuthorizationClient(activity)
                .authorize(request)
                .addOnSuccessListener { result ->
                    if (result.hasResolution()) {
                        val pendingIntent = result.pendingIntent
                        if (pendingIntent != null) {
                            cont.resume(
                                AuthLaunchResult.NeedsConsent(
                                    IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                                )
                            )
                        } else {
                            cont.resume(AuthLaunchResult.Failed("Authorization resolution missing"))
                        }
                    } else {
                        val token = result.accessToken
                        if (!token.isNullOrBlank()) {
                            cont.resume(AuthLaunchResult.Authorized(null, null, token))
                        } else {
                            cont.resume(AuthLaunchResult.Failed("No access token returned"))
                        }
                    }
                }
                .addOnFailureListener { e ->
                    cont.resume(AuthLaunchResult.Failed(formatOAuthError(e)))
                }
        }
    }

    private val refreshMutex = kotlinx.coroutines.sync.Mutex()

    /**
     * Silently requests a fresh Drive OAuth access token via Google Play Services using the
     * application context. Returns null (without clearing driveConsentGranted) if offline,
     * Play Services needs interactive consent, or a transient error occurs.
     */
    suspend fun trySilentTokenRefresh(): String? {
        if (!refreshMutex.tryLock()) {
            refreshMutex.lock()
            return try {
                preferences.getAccessToken()
            } finally {
                refreshMutex.unlock()
            }
        }
        return try {
            val scopes = listOf(
                Scope(SCOPE_DRIVE_FILE),
                Scope(SCOPE_EMAIL),
                Scope(SCOPE_PROFILE),
                Scope(SCOPE_OPENID)
            )
            val request = AuthorizationRequest.builder()
                .setRequestedScopes(scopes)
                .build()
            val freshToken = suspendCancellableCoroutine<String?> { cont ->
                Identity.getAuthorizationClient(context)
                    .authorize(request)
                    .addOnSuccessListener { result ->
                        if (!result.hasResolution() && !result.accessToken.isNullOrBlank()) {
                            cont.resume(result.accessToken)
                        } else {
                            cont.resume(null)
                        }
                    }
                    .addOnFailureListener {
                        cont.resume(null)
                    }
            }
            if (!freshToken.isNullOrBlank()) {
                val (email, name) = fetchUserInfo(freshToken)
                preferences.saveGoogleAccountAndToken(
                    email = email,
                    name = name,
                    accessToken = freshToken,
                    driveConsentGranted = true
                )
            }
            freshToken
        } finally {
            refreshMutex.unlock()
        }
    }

    fun getAppSigningSha1(): String {
        return runCatching {
            val pm = context.packageManager
            val certBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                val signingInfo = info.signingInfo
                val sigs = if (signingInfo?.hasMultipleSigners() == true) {
                    signingInfo.apkContentsSigners
                } else {
                    signingInfo?.signingCertificateHistory
                }
                sigs?.firstOrNull()?.toByteArray()
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
                    .signatures?.firstOrNull()?.toByteArray()
            } ?: return@runCatching "3A:9D:1F:2D:2F:22:DE:38:B6:CC:FE:09:08:D8:38:E8:FF:CD:5E:BD"

            val digest = MessageDigest.getInstance("SHA-1").digest(certBytes)
            digest.joinToString(":") { "%02X".format(it) }
        }.getOrDefault("3A:9D:1F:2D:2F:22:DE:38:B6:CC:FE:09:08:D8:38:E8:FF:CD:5E:BD")
    }

    internal fun formatOAuthError(e: Exception): String {
        val raw = e.localizedMessage.orEmpty()
        val statusCode = (e as? ApiException)?.statusCode
        return if (
            raw.contains("unregistered", ignoreCase = true) ||
            raw.contains("DEVELOPER_ERROR", ignoreCase = true) ||
            statusCode == 10 ||
            statusCode == 28442
        ) {
            val androidClientId = context.getString(com.example.R.string.google_android_client_id)
            "Verify Android OAuth Client ID ($androidClientId) for ${context.packageName} (SHA-1: ${getAppSigningSha1()}) and enable Google Drive API in Google Cloud Console."
        } else {
            raw.ifBlank { "Authorization failed" }
        }
    }

    suspend fun handleAuthorizationIntentResult(data: Intent?): AuthLaunchResult {
        return runCatching {
            val result = Identity.getAuthorizationClient(context)
                .getAuthorizationResultFromIntent(data)
            val token = result.accessToken
            if (token.isNullOrBlank()) {
                AuthLaunchResult.Failed("Authorization cancelled or token missing")
            } else {
                val (email, name) = fetchUserInfo(token)
                preferences.saveGoogleAccountAndToken(
                    email = email,
                    name = name,
                    accessToken = token,
                    driveConsentGranted = true
                )
                AuthLaunchResult.Authorized(email, name, token)
            }
        }.getOrElse { e ->
            AuthLaunchResult.Failed(formatOAuthError(e as? Exception ?: Exception(e)))
        }
    }

    suspend fun finalizeTokenAndFetchProfile(accessToken: String): Pair<String?, String?> {
        val (email, name) = fetchUserInfo(accessToken)
        preferences.saveGoogleAccountAndToken(
            email = email,
            name = name,
            accessToken = accessToken,
            driveConsentGranted = true
        )
        return email to name
    }

    private suspend fun fetchUserInfo(accessToken: String): Pair<String?, String?> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("https://www.googleapis.com/oauth2/v3/userinfo")
                .addHeader("Authorization", "Bearer $accessToken")
                .get()
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null to null
                val body = resp.body?.string().orEmpty()
                val json = JSONObject(body)
                val email = json.optString("email").takeIf { it.isNotBlank() }
                val name = json.optString("name").takeIf { it.isNotBlank() }
                email to name
            }
        }.getOrDefault(null to null)
    }

    suspend fun disconnectAccountOnly() {
        // Clears Credential Manager state + encrypted OAuth token; NEVER deletes Room data!
        runCatching {
            CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
        }
        preferences.clearGoogleAuthOnly()
    }
}
