package com.example.firebase

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

private const val TAG = "AppCheckInit"

private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        val firebaseApp = FirebaseDiagnostics.initializeDefaultApp(context)
        if (firebaseApp == null || FirebaseApp.getApps(context).isEmpty()) {
            val reason = FirebaseDiagnostics.state.value.lastError
                ?: "Default FirebaseApp is not initialized; skipping App Check setup."
            Log.e(TAG, reason)
            FirebaseDiagnostics.recordAppCheckProvider(
                provider = "Unavailable",
                tokenStatus = "Blocked (FirebaseApp uninitialized)",
                error = reason
            )
            return
        }

        if (BuildConfig.DEBUG) {
            val debugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)

            if (!debugToken.isNullOrEmpty()) {
                val persistenceKey = firebaseApp.persistenceKey
                val prefs = context.getSharedPreferences(
                    "$DEBUG_STORE_PREFIX$persistenceKey",
                    Context.MODE_PRIVATE
                )
                // Synchronous commit ensures the debug secret is persisted before provider initialization.
                prefs.edit()
                    .putString(DEBUG_SECRET_KEY, debugToken)
                    .commit()
                Log.d(TAG, "App Check debug secret configured successfully.")
                FirebaseDiagnostics.recordAppCheckProvider(
                    provider = "Debug",
                    tokenStatus = "Debug secret injected",
                    hasInjectedDebugToken = true
                )
            } else {
                Log.w(TAG, "No debug token found in Intent extra; using generated debug secret.")
                FirebaseDiagnostics.recordAppCheckProvider(
                    provider = "Debug",
                    tokenStatus = "Local debug secret (requires Firebase Console allowlist on physical device)",
                    hasInjectedDebugToken = false
                )
            }

            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance()
            )
            FirebaseDiagnostics.refreshLocalDebugToken(context, firebaseApp)
            Log.d(TAG, "DebugAppCheckProviderFactory installed.")
        } else {
            val resId = context.resources.getIdentifier(
                RECAPTCHA_SITE_KEY_RES,
                "string",
                context.packageName
            )
            if (resId != 0) {
                val siteKey = context.getString(resId)
                if (siteKey.isNotBlank()) {
                    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                        RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                    )
                    Log.d(TAG, "RecaptchaAppCheckProviderFactory installed.")
                    FirebaseDiagnostics.recordAppCheckProvider(
                        provider = "reCAPTCHA Enterprise",
                        tokenStatus = "Configured"
                    )
                } else {
                    val msg = "recaptcha_site_key resource string is blank."
                    Log.e(TAG, msg)
                    FirebaseDiagnostics.recordAppCheckProvider(
                        provider = "reCAPTCHA Enterprise",
                        tokenStatus = "Missing site key",
                        error = msg
                    )
                }
            } else {
                val msg = "recaptcha_site_key string resource not found in package."
                Log.e(TAG, msg)
                FirebaseDiagnostics.recordAppCheckProvider(
                    provider = "reCAPTCHA Enterprise",
                    tokenStatus = "Missing site key resource",
                    error = msg
                )
            }
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
        FirebaseDiagnostics.recordAppCheckProvider(
            provider = if (BuildConfig.DEBUG) "Debug" else "reCAPTCHA Enterprise",
            tokenStatus = "Initialization failed",
            error = e.localizedMessage ?: e::class.java.simpleName
        )
    }
}
