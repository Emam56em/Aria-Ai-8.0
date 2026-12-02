package com.example.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AriaPreferencesStore
import com.example.data.local.LocalAriaPrefs
import com.example.data.repository.AriaRepository
import com.example.domain.GreetingEngine
import com.example.model.AssistantMemory
import com.example.model.ChatMessage
import com.example.model.ChatUiState
import com.example.model.LanguageMode
import com.example.model.MemoryCategory
import com.example.model.MessageRole
import com.example.model.MessageStatus
import com.example.model.ResourceState
import com.example.model.UserProfile
import com.example.model.VoiceRecognitionLocale
import com.example.model.VoiceUiState
import com.example.voice.AriaVoiceManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val TAG = "AriaViewModel"
private const val STOP_TIMEOUT_MS = 5_000L

class AriaViewModel(
    private val repository: AriaRepository,
    private val prefsStore: AriaPreferencesStore,
    private val voiceManager: AriaVoiceManager
) : ViewModel() {

    val localPrefs: StateFlow<LocalAriaPrefs> = prefsStore.prefsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = LocalAriaPrefs()
    )

    val userProfile: StateFlow<UserProfile> = repository.observeUserProfile()
        .catch { error ->
            if (error is CancellationException) throw error
            Log.w(TAG, "Profile stream error", error)
            emit(UserProfile())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UserProfile()
        )

    val messagesState: StateFlow<ResourceState<List<ChatMessage>>> = repository.observeMessages()
        .map<List<ChatMessage>, ResourceState<List<ChatMessage>>> { ResourceState.Success(it) }
        .catch { error ->
            if (error is CancellationException) throw error
            Log.w(TAG, "Error observing messages", error)
            emit(ResourceState.Error(error.localizedMessage ?: "Failed to load messages"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = ResourceState.Loading
        )

    val memoriesState: StateFlow<ResourceState<List<AssistantMemory>>> = repository.observeMemories()
        .map<List<AssistantMemory>, ResourceState<List<AssistantMemory>>> { ResourceState.Success(it) }
        .catch { error ->
            if (error is CancellationException) throw error
            Log.w(TAG, "Error observing memories", error)
            emit(ResourceState.Error(error.localizedMessage ?: "Failed to load memories"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = ResourceState.Loading
        )

    private val _chatUiState = MutableStateFlow(
        ChatUiState(greeting = GreetingEngine.currentGreeting())
    )
    val chatUiState: StateFlow<ChatUiState> = _chatUiState.asStateFlow()

    private val _voiceError = MutableStateFlow<String?>(null)
    private val _voiceLocale = MutableStateFlow(VoiceRecognitionLocale.BENGALI)

    val voiceUiState: StateFlow<VoiceUiState> = combine(
        voiceManager.isListening,
        voiceManager.isSpeechReady,
        voiceManager.partialTranscript,
        voiceManager.rmsDb,
        _voiceLocale,
        voiceManager.isSpeaking,
        voiceManager.speakingMessageId,
        voiceManager.isTtsReady,
        localPrefs,
        _voiceError
    ) { values ->
        VoiceUiState(
            isListening = values[0] as Boolean,
            isSpeechReady = values[1] as Boolean,
            partialTranscript = values[2] as String,
            rmsDb = values[3] as Float,
            voiceLocale = values[4] as VoiceRecognitionLocale,
            isRecognitionAvailable = voiceManager.isSpeechRecognitionAvailable(),
            isSpeaking = values[5] as Boolean,
            speakingMessageId = values[6] as String?,
            isTtsReady = values[7] as Boolean,
            isVoiceAutoSend = (values[8] as LocalAriaPrefs).voiceAutoSend,
            voiceError = values[9] as String?
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = VoiceUiState(
            isRecognitionAvailable = voiceManager.isSpeechRecognitionAvailable()
        )
    )

    private val _memoryActionMessage = MutableStateFlow<String?>(null)
    val memoryActionMessage: StateFlow<String?> = _memoryActionMessage.asStateFlow()

    init {
        bootstrapSession()
        startGreetingClock()
    }

    private fun bootstrapSession() {
        viewModelScope.launch {
            val profile = repository.observeUserProfile().first()
            _voiceLocale.value = VoiceRecognitionLocale.fromLanguageMode(profile.languageModeEnum())
            _chatUiState.update {
                it.copy(greeting = GreetingEngine.currentGreeting(profile.timezoneId))
            }
            repository.seedInitialGreetingIfNeeded(profile)
            launch {
                repository.warmUpAppCheck()
            }
        }
    }

    private fun startGreetingClock() {
        viewModelScope.launch {
            while (true) {
                val tzId = userProfile.value.timezoneId
                _chatUiState.update {
                    it.copy(greeting = GreetingEngine.currentGreeting(tzId))
                }
                delay(30_000L)
            }
        }
    }

    fun onInputTextChanged(newText: String) {
        _chatUiState.update { it.copy(inputText = newText) }
    }

    fun dismissError() {
        _chatUiState.update { it.copy(errorMessage = null) }
    }

    fun dismissVoiceError() {
        _voiceError.value = null
    }

    fun dismissMemoryActionMessage() {
        _memoryActionMessage.value = null
    }

    fun sendMessage(
        overrideText: String? = null,
        fromVoice: Boolean = false
    ) {
        if (_chatUiState.value.isSending) return
        val rawText = (overrideText ?: _chatUiState.value.inputText).trim()
        if (rawText.isEmpty()) {
            _chatUiState.update {
                it.copy(errorMessage = "অনুগ্রহ করে কিছু লিখুন বা বলুন। / Please enter or speak a message.")
            }
            return
        }

        _chatUiState.update {
            it.copy(
                inputText = if (overrideText == null) "" else it.inputText,
                isSending = true,
                streamingReply = "",
                errorMessage = null,
                lastFailedPrompt = null
            )
        }

        viewModelScope.launch {
            val profile = userProfile.value
            val currentMessages = (messagesState.value as? ResourceState.Success)?.data.orEmpty()
            val memories = (memoriesState.value as? ResourceState.Success)?.data.orEmpty()

            val userMsg = ChatMessage(
                role = MessageRole.USER.name,
                content = rawText,
                languageTag = GreetingEngine.detectLanguageTag(rawText).name,
                status = MessageStatus.SENT.name
            )
            val saveUserResult = repository.saveMessage(userMsg)
            if (saveUserResult.isFailure) {
                val err = saveUserResult.exceptionOrNull()
                _chatUiState.update {
                    it.copy(
                        isSending = false,
                        streamingReply = "",
                        errorMessage = err?.localizedMessage ?: "Failed to save message.",
                        lastFailedPrompt = rawText
                    )
                }
                return@launch
            }

            val aiResult = repository.generateAriaReplyStream(
                prompt = rawText,
                historyMessages = currentMessages,
                memories = memories,
                profile = profile,
                onChunk = { partial ->
                    _chatUiState.update { it.copy(streamingReply = partial) }
                }
            )

            aiResult.onSuccess { assistantMessage ->
                _chatUiState.update {
                    it.copy(
                        isSending = false,
                        streamingReply = "",
                        errorMessage = null,
                        lastFailedPrompt = null
                    )
                }
                if (fromVoice && profile.ttsEnabled && profile.autoSpeakVoice) {
                    speakMessage(
                        messageId = assistantMessage.id.ifBlank { "latest_voice_reply" },
                        text = assistantMessage.content
                    )
                }
            }.onFailure { err ->
                _chatUiState.update {
                    it.copy(
                        isSending = false,
                        streamingReply = "",
                        errorMessage = err.localizedMessage ?: "Aria could not generate a reply. Please retry.",
                        lastFailedPrompt = rawText
                    )
                }
            }
        }
    }

    fun retryLastFailedMessage() {
        val failedPrompt = _chatUiState.value.lastFailedPrompt ?: return
        if (_chatUiState.value.isSending) return

        _chatUiState.update {
            it.copy(
                isSending = true,
                streamingReply = "",
                errorMessage = null
            )
        }

        viewModelScope.launch {
            val profile = userProfile.value
            val currentMessages = (messagesState.value as? ResourceState.Success)?.data.orEmpty()
            val memories = (memoriesState.value as? ResourceState.Success)?.data.orEmpty()

            val aiResult = repository.generateAriaReplyStream(
                prompt = failedPrompt,
                historyMessages = currentMessages,
                memories = memories,
                profile = profile,
                onChunk = { partial ->
                    _chatUiState.update { it.copy(streamingReply = partial) }
                }
            )

            aiResult.onSuccess {
                _chatUiState.update {
                    it.copy(
                        isSending = false,
                        streamingReply = "",
                        errorMessage = null,
                        lastFailedPrompt = null
                    )
                }
            }.onFailure { err ->
                _chatUiState.update {
                    it.copy(
                        isSending = false,
                        streamingReply = "",
                        errorMessage = err.localizedMessage ?: "Retry failed. Please check your connection.",
                        lastFailedPrompt = failedPrompt
                    )
                }
            }
        }
    }

    fun startVoiceListening() {
        _voiceError.value = null
        val mode = userProfile.value.languageModeEnum()
        val activeLocale = _voiceLocale.value
        voiceManager.startListening(
            voiceLocale = activeLocale,
            languageMode = mode,
            onFinalResult = { spokenText ->
                if (localPrefs.value.voiceAutoSend) {
                    sendMessage(overrideText = spokenText, fromVoice = true)
                } else {
                    _chatUiState.update { state ->
                        val combined = if (state.inputText.isBlank()) spokenText else "${state.inputText} $spokenText"
                        state.copy(inputText = combined)
                    }
                }
            },
            onError = { errMsg ->
                _voiceError.value = errMsg
            }
        )
    }

    fun stopVoiceListening() {
        voiceManager.stopListening()
    }

    fun cancelVoiceListening() {
        _voiceError.value = null
        voiceManager.cancelListening()
    }

    fun toggleVoiceLocale() {
        val nextLocale = _voiceLocale.value.toggled()
        _voiceLocale.value = nextLocale
        if (voiceManager.isListening.value) {
            startVoiceListening()
        }
    }

    fun speakMessage(messageId: String, text: String) {
        val currentSpeakingId = voiceManager.speakingMessageId.value
        if (voiceManager.isSpeaking.value && currentSpeakingId == messageId) {
            voiceManager.stopSpeaking()
            return
        }
        val rate = userProfile.value.speechRate.toFloat()
        voiceManager.speak(
            messageId = messageId,
            text = text,
            speechRate = rate,
            onUnavailable = { err -> _voiceError.value = err }
        )
    }

    fun setLanguageMode(mode: LanguageMode) {
        if (mode != LanguageMode.AUTO) {
            _voiceLocale.value = VoiceRecognitionLocale.fromLanguageMode(mode)
            if (voiceManager.isListening.value) {
                startVoiceListening()
            }
        }
        viewModelScope.launch {
            repository.setLanguageMode(mode)
        }
    }

    fun updateSettings(
        displayName: String,
        preferredLanguage: LanguageMode,
        timezoneId: String,
        ttsEnabled: Boolean,
        autoSpeakVoice: Boolean,
        speechRate: Double
    ) {
        if (preferredLanguage != LanguageMode.AUTO) {
            _voiceLocale.value = VoiceRecognitionLocale.fromLanguageMode(preferredLanguage)
        }
        viewModelScope.launch {
            val result = repository.updateUserProfile(
                displayName = displayName,
                preferredLanguage = preferredLanguage,
                timezoneId = timezoneId,
                ttsEnabled = ttsEnabled,
                autoSpeakVoice = autoSpeakVoice,
                speechRate = speechRate
            )
            result.onSuccess {
                _chatUiState.update {
                    it.copy(
                        greeting = GreetingEngine.currentGreeting(timezoneId),
                        statusBanner = "সেটিংস সংরক্ষণ করা হয়েছে। / Settings saved."
                    )
                }
            }.onFailure { err ->
                _chatUiState.update {
                    it.copy(errorMessage = err.localizedMessage ?: "Failed to update settings.")
                }
            }
        }
    }

    fun setVoiceAutoSend(enabled: Boolean) {
        viewModelScope.launch {
            prefsStore.setVoiceAutoSend(enabled)
        }
    }

    fun setThemeOverride(darkOverride: Boolean?) {
        viewModelScope.launch {
            prefsStore.setThemeMode(darkOverride)
        }
    }

    fun clearChatHistory() {
        viewModelScope.launch {
            val result = repository.clearConversationHistory()
            result.onSuccess {
                repository.seedInitialGreetingIfNeeded(userProfile.value)
                _chatUiState.update {
                    it.copy(statusBanner = "কথোপকথন পরিষ্কার করা হয়েছে। / Conversation cleared.")
                }
            }.onFailure { err ->
                _chatUiState.update {
                    it.copy(errorMessage = err.localizedMessage ?: "Failed to clear chat history.")
                }
            }
        }
    }

    fun addMemory(category: MemoryCategory, title: String, content: String, pinned: Boolean) {
        viewModelScope.launch {
            val result = repository.addMemory(category, title, content, pinned)
            result.onSuccess {
                _memoryActionMessage.value = "মেমোরি সংরক্ষিত হয়েছে। / Memory saved."
            }.onFailure { err ->
                _memoryActionMessage.value = err.localizedMessage ?: "Failed to save memory."
            }
        }
    }

    fun updateMemory(
        memoryId: String,
        category: MemoryCategory,
        title: String,
        content: String,
        pinned: Boolean
    ) {
        viewModelScope.launch {
            val result = repository.updateMemory(memoryId, category, title, content, pinned)
            result.onSuccess {
                _memoryActionMessage.value = "মেমোরি আপডেট হয়েছে। / Memory updated."
            }.onFailure { err ->
                _memoryActionMessage.value = err.localizedMessage ?: "Failed to update memory."
            }
        }
    }

    fun toggleMemoryPin(memory: AssistantMemory) {
        viewModelScope.launch {
            val result = repository.toggleMemoryPin(memory.id, !memory.pinned)
            result.onFailure { err ->
                _memoryActionMessage.value = err.localizedMessage ?: "Failed to update memory pin."
            }
        }
    }

    fun deleteMemory(memoryId: String) {
        viewModelScope.launch {
            val result = repository.deleteMemory(memoryId)
            result.onSuccess {
                _memoryActionMessage.value = "মেমোরি মুছে ফেলা হয়েছে। / Memory deleted."
            }.onFailure { err ->
                _memoryActionMessage.value = err.localizedMessage ?: "Failed to delete memory."
            }
        }
    }

    fun clearStatusBanner() {
        _chatUiState.update { it.copy(statusBanner = null) }
    }

    override fun onCleared() {
        super.onCleared()
        voiceManager.release()
    }
}
