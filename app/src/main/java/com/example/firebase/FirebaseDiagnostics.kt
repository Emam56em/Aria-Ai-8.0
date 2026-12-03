package com.example.firebase

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val TAG = "FirebaseDiagnostics"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"

data class FirebaseDiagnosticState(
    val isDefaultAppInitialized: Boolean = false,
    val hasGoogleAppId: Boolean = false,
    val projectId: String? = null,
    val buildMode: String = if (BuildConfig.DEBUG) "Debug" else "Release",
    val appCheckProvider: String = "Not configured",
    val appCheckTokenStatus: String = "Pending",
    val localDebugToken: String? = null,
    val hasInjectedDebugToken: Boolean = false,
    val lastError: String? = null
)

object FirebaseDiagnostics {
    private val _state = MutableStateFlow(FirebaseDiagnosticState())
    val state: StateFlow<FirebaseDiagnosticState> = _state.asStateFlow()

    fun initializeDefaultApp(context: Context): FirebaseApp? {
        val appContext = context.applicationContext ?: context
        val googleAppIdRes = appContext.resources.getIdentifier(
            "google_app_id",
            "string",
            appContext.packageName
        )
        val projectIdRes = appContext.resources.getIdentifier(
            "project_id",
            "string",
            appContext.packageName
        )

        val googleAppId = if (googleAppIdRes != 0) appContext.getString(googleAppIdRes).trim() else ""
        val projectId = if (projectIdRes != 0) appContext.getString(projectIdRes).trim() else ""
        val hasGoogleAppId = googleAppId.isNotBlank()

        if (!hasGoogleAppId) {
            val msg = "Missing google_app_id resource in APK (google-services.json was not packaged)."
            Log.e(TAG, msg)
            _state.value = _state.value.copy(
                isDefaultAppInitialized = false,
                hasGoogleAppId = false,
                projectId = projectId.ifBlank { null },
                lastError = msg
            )
            return null
        }

        val existing = runCatching { FirebaseApp.getApps(appContext) }.getOrNull().orEmpty()
        val app = if (existing.isNotEmpty()) {
            existing.firstOrNull { it.name == FirebaseApp.DEFAULT_APP_NAME } ?: existing.first()
        } else {
            runCatching { FirebaseApp.initializeApp(appContext) }
                .onFailure { err ->
                    Log.e(TAG, "FirebaseApp.initializeApp threw an exception", err)
                }
                .getOrNull()
        }

        val initialized = app != null &&
            runCatching { FirebaseApp.getApps(appContext).isNotEmpty() }.getOrDefault(false)

        val resolvedProjectId = app?.options?.projectId?.takeIf { it.isNotBlank() }
            ?: projectId.ifBlank { null }

        if (initialized) {
            Log.d(TAG, "Default FirebaseApp ready (project=$resolvedProjectId, mode=${if (BuildConfig.DEBUG) "Debug" else "Release"})")
            _state.value = _state.value.copy(
                isDefaultAppInitialized = true,
                hasGoogleAppId = true,
                projectId = resolvedProjectId,
                lastError = null
            )
        } else {
            val msg = "Default FirebaseApp failed to initialize for package ${appContext.packageName}."
            Log.e(TAG, msg)
            _state.value = _state.value.copy(
                isDefaultAppInitialized = false,
                hasGoogleAppId = true,
                projectId = resolvedProjectId,
                lastError = msg
            )
        }
        return app
    }

    fun recordAppCheckProvider(
        provider: String,
        tokenStatus: String,
        error: String? = null,
        hasInjectedDebugToken: Boolean = _state.value.hasInjectedDebugToken
    ) {
        _state.value = _state.value.copy(
            appCheckProvider = provider,
            appCheckTokenStatus = tokenStatus,
            hasInjectedDebugToken = hasInjectedDebugToken,
            lastError = error ?: _state.value.lastError
        )
    }

    fun recordAppCheckTokenStatus(status: String, error: String? = null) {
        _state.value = _state.value.copy(
            appCheckTokenStatus = status,
            lastError = error
        )
    }

    fun refreshLocalDebugToken(context: Context?, app: FirebaseApp?) {
        if (!BuildConfig.DEBUG || context == null || app == null) return
        val secret = runCatching {
            val prefs = context.getSharedPreferences(
                "$DEBUG_STORE_PREFIX${app.persistenceKey}",
                Context.MODE_PRIVATE
            )
            prefs.getString(DEBUG_SECRET_KEY, null)?.trim()?.takeIf { it.isNotBlank() }
        }.getOrNull()
        if (secret != null && !_state.value.hasInjectedDebugToken) {
            _state.value = _state.value.copy(localDebugToken = secret)
        }
    }

    fun ensureFirebaseReady(context: Context?): FirebaseApp {
        if (context != null) {
            val app = initializeDefaultApp(context)
            if (app != null) return app
        } else {
            val app = runCatching { FirebaseApp.getInstance() }.getOrNull()
            if (app != null) return app
        }
        val reason = _state.value.lastError
            ?: "Default FirebaseApp is not initialized. Ensure google-services.json matches ${BuildConfig.APPLICATION_ID}."
        throw IllegalStateException(reason)
    }
}
