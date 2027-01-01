package com.tree.slipring.studio

import android.app.Activity
import android.credentials.CredentialManager
import android.credentials.CredentialOption
import android.credentials.GetCredentialException
import android.credentials.GetCredentialRequest
import android.credentials.GetCredentialResponse
import android.os.Build
import android.os.Bundle
import android.os.OutcomeReceiver
import org.json.JSONObject

/**
 * "Sign in with Google" through the account sheet that Android 14 and later have built in.
 * The names below are the ones Google's own sign-in library uses for the same request.
 */
object GoogleLine {
    private const val G = "com.google.android.libraries.identity.googleid."
    private const val X = "androidx.credentials."
    private const val TOKEN = G + "TYPE_GOOGLE_ID_TOKEN_CREDENTIAL"

    fun ready() = Build.VERSION.SDK_INT >= 34

    /** Answers with {"token": ...} or {"error": ...}. */
    fun ask(activity: Activity, clientId: String, nonce: String, answer: (JSONObject) -> Unit) {
        if (!ready()) return answer(JSONObject().put("error", "GOOGLE_FAILED"))
        try {
            Sheet.open(activity, clientId, nonce, true, answer)
        } catch (e: Exception) {
            android.util.Log.w("Stylise", "Google sign-in could not start", e)
            answer(JSONObject().put("error", "GOOGLE_FAILED"))
        }
    }

    /** Only touched on Android 14 and later. */
    @android.annotation.TargetApi(34)
    private object Sheet {
        fun open(activity: Activity, clientId: String, nonce: String, button: Boolean, answer: (JSONObject) -> Unit) {
            val manager = activity.getSystemService(CredentialManager::class.java)
                ?: return answer(JSONObject().put("error", "GOOGLE_FAILED"))
            val wish = Bundle().apply {
                putString(G + "BUNDLE_KEY_SERVER_CLIENT_ID", clientId)
                putString(G + "BUNDLE_KEY_NONCE", nonce)
                if (button) putString(G + "BUNDLE_KEY_GOOGLE_ID_TOKEN_SUBTYPE", G + "TYPE_GOOGLE_ID_TOKEN_SIWG_CREDENTIAL")
                else putBoolean(G + "BUNDLE_KEY_FILTER_BY_AUTHORIZED_ACCOUNTS", false)
                putBoolean(X + "BUNDLE_KEY_IS_AUTO_SELECT_ALLOWED", false)
                putInt(X + "BUNDLE_KEY_TYPE_PRIORITY_VALUE", 500)
            }
            val option = CredentialOption.Builder(TOKEN, wish, Bundle(wish)).setIsSystemProviderRequired(true).build()
            val request = GetCredentialRequest.Builder(Bundle().apply {
                putBoolean(X + "BUNDLE_KEY_PREFER_IDENTITY_DOC_UI", false)
                putBoolean(X + "BUNDLE_KEY_PREFER_IMMEDIATELY_AVAILABLE_CREDENTIALS", false)
            }).addCredentialOption(option).build()
            manager.getCredential(activity, request, null, activity.mainExecutor, object : OutcomeReceiver<GetCredentialResponse, GetCredentialException> {
                override fun onResult(result: GetCredentialResponse) {
                    val token = result.credential.data.getString(G + "BUNDLE_KEY_ID_TOKEN")
                    answer(if (token.isNullOrEmpty()) JSONObject().put("error", "GOOGLE_FAILED") else JSONObject().put("token", token))
                }

                override fun onError(error: GetCredentialException) {
                    android.util.Log.w("Stylise", "Google sign-in: ${error.type} ${error.message}")
                    val words = error.message ?: ""
                    if (error.type == GetCredentialException.TYPE_NO_CREDENTIAL && button) return open(activity, clientId, nonce, false, answer)
                    answer(JSONObject().put("error", when {
                        words.contains("28444") || words.contains("eveloper console") -> "28444"
                        error.type == GetCredentialException.TYPE_USER_CANCELED || error.type == GetCredentialException.TYPE_INTERRUPTED -> "GOOGLE_CANCELLED"
                        error.type == GetCredentialException.TYPE_NO_CREDENTIAL -> "GOOGLE_NONE"
                        else -> "GOOGLE_FAILED"
                    }))
                }
            })
        }
    }
}
