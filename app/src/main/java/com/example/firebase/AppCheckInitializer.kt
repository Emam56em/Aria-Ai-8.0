package com.example.firebase

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory

private const val TAG = "AppCheckInit"

fun configureAppCheck(context: Context) {
    val appContext = context.applicationContext
    try {
        val firebaseApp = FirebaseDiagnostics.initializeDefaultApp(appContext)
        if (firebaseApp == null || FirebaseApp.getApps(appContext).none { it.name == FirebaseApp.DEFAULT_APP_NAME }) {
            val reason = FirebaseDiagnostics.state.value.lastError
                ?: "Default FirebaseApp is not initialized; App Check setup was skipped."
            Log.e(TAG, reason)
            FirebaseDiagnostics.recordAppCheckProvider(
                provider = "Unavailable",
                tokenStatus = "Blocked (FirebaseApp uninitialized)",
                error = reason
            )
            return
        }

        val appCheck = FirebaseAppCheck.getInstance(firebaseApp)
        if (BuildConfig.DEBUG) {
            appCheck.installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance(),
                true
            )
            Log.w(TAG, "Debug App Check provider installed. Register the generated debug token in Firebase Console > App Check > Apps before making Firebase requests.")
            FirebaseDiagnostics.recordAppCheckProvider(
                provider = "Debug",
                tokenStatus = "Installed; debug token must be allowlisted in Firebase Console"
            )
        } else {
            appCheck.installAppCheckProviderFactory(
                PlayIntegrityAppCheckProviderFactory.getInstance(),
                true
            )
            Log.i(TAG, "Play Integrity App Check provider installed.")
            FirebaseDiagnostics.recordAppCheckProvider(
                provider = "Play Integrity",
                tokenStatus = "Installed; verify app registration, signing SHA-256 and Play Integrity project linkage in Firebase Console"
            )
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
        FirebaseDiagnostics.recordAppCheckProvider(
            provider = if (BuildConfig.DEBUG) "Debug" else "Play Integrity",
            tokenStatus = "Initialization failed",
            error = e.localizedMessage ?: e::class.java.simpleName
        )
    }
}
