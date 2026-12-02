package com.example.model

import android.graphics.Bitmap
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
    val selectedModel: AiChatModelOption = AiChatModelOption.BALANCED,
    val useSearchGrounding: Boolean = false,
    val useMapsGrounding: Boolean = false,
    val errorMessage: String? = null,
    val lastFailedPrompt: String? = null,
    val statusBanner: String? = null
)

enum class LiveSessionMode(val titleEn: String, val titleBn: String) {
    CONVERSATION("Voice Chat", "ভয়েস কথোপকথন"),
    TRANSLATE_BN_EN("Live Translate (BN ↔ EN)", "লাইভ অনুবাদ (BN ↔ EN)")
}

data class LiveTranscriptTurn(
    val id: String,
    val speaker: String, // "You" or "Aria"
    val text: String
)

data class LiveVoiceUiState(
    val mode: LiveSessionMode = LiveSessionMode.CONVERSATION,
    val isConnecting: Boolean = false,
    val isActive: Boolean = false,
    val transcriptTurns: List<LiveTranscriptTurn> = emptyList(),
    val errorMessage: String? = null
)

enum class StudioToolTab(val label: String) {
    LIVE("Live & Translate"),
    IMAGE("Images"),
    DOCS_AUDIO("Docs & Audio"),
    DECIDE_SEARCH("Decide & Search")
}

data class ImageStudioUiState(
    val prompt: String = "",
    val aspectRatioKey: String = "1:1",
    val sourceImageBitmap: Bitmap? = null,
    val generatedBitmap: Bitmap? = null,
    val generatedCaption: String = "",
    val isGenerating: Boolean = false,
    val errorMessage: String? = null
)

data class DocAudioAnalysisUiState(
    val selectedFileName: String = "",
    val selectedMimeType: String = "",
    val selectedBytes: ByteArray? = null,
    val isAudioMode: Boolean = false,
    val instruction: String = "",
    val audioActionMode: String = "TRANSCRIBE", // "TRANSCRIBE", "TO_BENGALI", "TO_ENGLISH"
    val resultText: String = "",
    val isAnalyzing: Boolean = false,
    val errorMessage: String? = null
)

data class DecideSearchUiState(
    val decisionTopic: String = "",
    val decisionContext: String = "",
    val isScoring: Boolean = false,
    val latestDecision: DecisionRecord? = null,
    val decisionError: String? = null,
    val searchQuery: String = "",
    val isSearching: Boolean = false,
    val searchMatches: List<SemanticMatchResult> = emptyList(),
    val searchError: String? = null
)
