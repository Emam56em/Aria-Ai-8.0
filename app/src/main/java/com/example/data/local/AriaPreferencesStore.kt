package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.GreetingEngine
import com.example.model.LanguageMode
import com.example.model.UserProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.ariaDataStore: DataStore<Preferences> by preferencesDataStore(name = "aria_prefs")

data class LocalAriaPrefs(
    val darkThemeOverride: Boolean? = null,
    val voiceAutoSend: Boolean = true
)

class AriaPreferencesStore(private val context: Context) {
    private val appContext = context.applicationContext

    private object Keys {
        val DARK_THEME_MODE = stringPreferencesKey("dark_theme_mode")
        val VOICE_AUTO_SEND = booleanPreferencesKey("voice_auto_send")
        val DISPLAY_NAME = stringPreferencesKey("profile_display_name")
        val PREFERRED_LANGUAGE = stringPreferencesKey("profile_preferred_language")
        val TIMEZONE_ID = stringPreferencesKey("profile_timezone_id")
        val TTS_ENABLED = booleanPreferencesKey("profile_tts_enabled")
        val AUTO_SPEAK_VOICE = booleanPreferencesKey("profile_auto_speak_voice")
        val SPEECH_RATE = doublePreferencesKey("profile_speech_rate")
    }

    val prefsFlow: Flow<LocalAriaPrefs> = appContext.ariaDataStore.data.map { prefs ->
        val darkOverride = when (prefs[Keys.DARK_THEME_MODE]) {
            "DARK" -> true
            "LIGHT" -> false
            else -> null
        }
        LocalAriaPrefs(
            darkThemeOverride = darkOverride,
            voiceAutoSend = prefs[Keys.VOICE_AUTO_SEND] ?: true
        )
    }

    val userProfileFlow: Flow<UserProfile> = appContext.ariaDataStore.data.map { prefs ->
        UserProfile(
            displayName = prefs[Keys.DISPLAY_NAME]?.takeIf { it.isNotBlank() } ?: "Boss",
            preferredLanguage = LanguageMode.fromRaw(prefs[Keys.PREFERRED_LANGUAGE]).name,
            timezoneId = prefs[Keys.TIMEZONE_ID]?.takeIf { it.isNotBlank() }
                ?: GreetingEngine.BANGLADESH_TIMEZONE_ID,
            ttsEnabled = prefs[Keys.TTS_ENABLED] ?: true,
            autoSpeakVoice = prefs[Keys.AUTO_SPEAK_VOICE] ?: false,
            speechRate = (prefs[Keys.SPEECH_RATE] ?: 0.95).coerceIn(0.5, 1.5)
        )
    }

    suspend fun saveUserProfile(
        displayName: String,
        preferredLanguage: LanguageMode,
        timezoneId: String,
        ttsEnabled: Boolean,
        autoSpeakVoice: Boolean,
        speechRate: Double
    ) {
        appContext.ariaDataStore.edit { prefs ->
            prefs[Keys.DISPLAY_NAME] = displayName.trim().ifBlank { "Boss" }.take(80)
            prefs[Keys.PREFERRED_LANGUAGE] = preferredLanguage.name
            prefs[Keys.TIMEZONE_ID] = timezoneId.trim().ifBlank { GreetingEngine.BANGLADESH_TIMEZONE_ID }.take(64)
            prefs[Keys.TTS_ENABLED] = ttsEnabled
            prefs[Keys.AUTO_SPEAK_VOICE] = autoSpeakVoice
            prefs[Keys.SPEECH_RATE] = speechRate.coerceIn(0.5, 1.5)
        }
    }

    suspend fun setLanguageMode(mode: LanguageMode) {
        appContext.ariaDataStore.edit { prefs ->
            prefs[Keys.PREFERRED_LANGUAGE] = mode.name
        }
    }

    suspend fun setThemeMode(darkOverride: Boolean?) {
        appContext.ariaDataStore.edit { prefs ->
            prefs[Keys.DARK_THEME_MODE] = when (darkOverride) {
                true -> "DARK"
                false -> "LIGHT"
                null -> "SYSTEM"
            }
        }
    }

    suspend fun setVoiceAutoSend(enabled: Boolean) {
        appContext.ariaDataStore.edit { prefs ->
            prefs[Keys.VOICE_AUTO_SEND] = enabled
        }
    }
}
