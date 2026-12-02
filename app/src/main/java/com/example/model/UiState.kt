package com.example.model

import com.example.domain.GreetingInfo

sealed interface ResourceState<out T> {
    data object Loading : ResourceState<Nothing>
    data class Success<T>(val data: T) : ResourceState<T>
    data class Error(val message: String) : ResourceState<Nothing>
}

enum class VoiceRecognitionLocale(
    val languageTag: String,
    val fallbackTag: String?,
    val shortLabel: String,
    val displayLabel: String
) {
    BENGALI(
        languageTag = "bn-BD",
        fallbackTag = "bn-IN",
        shortLabel = "বাংলা",
        displayLabel = "বাংলা (bn-BD)"
    ),
    ENGLISH(
        languageTag = "en-US",
        fallbackTag = "en-GB",
        shortLabel = "EN",
        displayLabel = "English (en-US)"
    );

    fun toggled(): VoiceRecognitionLocale =
        if (this == BENGALI) ENGLISH else BENGALI

    companion object {
        fun fromLanguageMode(mode: LanguageMode): VoiceRecognitionLocale = when (mode) {
            LanguageMode.EN -> ENGLISH
            LanguageMode.BN, LanguageMode.AUTO -> BENGALI
        }
    }
}

data class VoiceUiState(
    val isListening: Boolean = false,
    val isSpeechReady: Boolean = false,
    val partialTranscript: String = "",
    val rmsDb: Float = 0f,
    val voiceLocale: VoiceRecognitionLocale = VoiceRecognitionLocale.BENGALI,
    val isRecognitionAvailable: Boolean = true,
    val isSpeaking: Boolean = false,
    val speakingMessageId: String? = null,
    val isTtsReady: Boolean = false,
    val voiceError: String? = null,
    val isVoiceAutoSend: Boolean = true
)

data class ChatUiState(
    val greeting: GreetingInfo? = null,
    val inputText: String = "",
    val isSending: Boolean = false,
    val streamingReply: String = "",
    val errorMessage: String? = null,
    val lastFailedPrompt: String? = null,
    val statusBanner: String? = null
)
