package com.example.data.drive

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.activity.result.IntentSenderRequest
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import com.example.data.preferences.AppPreferences
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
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
                    cont.resume(AuthLaunchResult.Failed(e.localizedMessage ?: "Authorization failed"))
                }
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
            AuthLaunchResult.Failed(e.localizedMessage ?: "Authorization intent failed")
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
