package com.example.ui.viewmodel

import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AriaPreferencesStore
import com.example.data.local.LocalAriaPrefs
import com.example.data.repository.AriaRepository
import com.example.domain.GreetingEngine
import com.example.model.AiChatModelOption
import com.example.model.AssistantMemory
import com.example.model.ChatMessage
import com.example.model.ChatUiState
import com.example.model.DecideSearchUiState
import com.example.model.DecisionRecord
import com.example.model.DocAudioAnalysisUiState
import com.example.model.ImageStudioUiState
import com.example.model.LanguageMode
import com.example.model.LiveSessionMode
import com.example.model.LiveTranscriptTurn
import com.example.model.LiveVoiceUiState
import com.example.model.MemoryCategory
import com.example.model.MessageRole
import com.example.model.MessageStatus
import com.example.model.ResourceState
import com.example.model.UserProfile
import com.example.model.VoiceRecognitionLocale
import com.example.model.VoiceUiState
import com.example.voice.AriaVoiceManager
import com.google.firebase.ai.type.LiveSession
import com.google.firebase.ai.type.PublicPreviewAPI
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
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

@OptIn(PublicPreviewAPI::class)
class AriaViewModel(
    private val repository: AriaRepository,
    private val prefsStore: AriaPreferencesStore,
    private val voiceManager: AriaVoiceManager,
    private val initialDisplayName: String? = null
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

    val decisionsState: StateFlow<List<DecisionRecord>> = repository.observeDecisions()
        .catch { error ->
            if (error is CancellationException) throw error
            Log.w(TAG, "Error observing decisions", error)
            emit(emptyList())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = emptyList()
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

    private val _liveVoiceUiState = MutableStateFlow(LiveVoiceUiState())
    val liveVoiceUiState: StateFlow<LiveVoiceUiState> = _liveVoiceUiState.asStateFlow()
    private var activeLiveSession: LiveSession? = null
    private var liveSessionJob: Job? = null

    private val _imageStudioState = MutableStateFlow(ImageStudioUiState())
    val imageStudioState: StateFlow<ImageStudioUiState> = _imageStudioState.asStateFlow()

    private val _docAudioState = MutableStateFlow(DocAudioAnalysisUiState())
    val docAudioState: StateFlow<DocAudioAnalysisUiState> = _docAudioState.asStateFlow()

    private val _decideSearchState = MutableStateFlow(DecideSearchUiState())
    val decideSearchState: StateFlow<DecideSearchUiState> = _decideSearchState.asStateFlow()

    init {
        bootstrapSession()
        startGreetingClock()
    }

    private fun bootstrapSession() {
        viewModelScope.launch {
            repository.ensureUserProfileInitialized(initialDisplayName)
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

    // --- Chat & Grounding ---

    fun onInputTextChanged(newText: String) {
        _chatUiState.update { it.copy(inputText = newText) }
    }

    fun selectChatModel(option: AiChatModelOption) {
        _chatUiState.update { it.copy(selectedModel = option) }
    }

    fun toggleSearchGrounding() {
        _chatUiState.update { it.copy(useSearchGrounding = !it.useSearchGrounding) }
    }

    fun toggleMapsGrounding() {
        _chatUiState.update { it.copy(useMapsGrounding = !it.useMapsGrounding) }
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

        val stateSnapshot = _chatUiState.value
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
                modelOption = stateSnapshot.selectedModel,
                useSearchGrounding = stateSnapshot.useSearchGrounding,
                useMapsGrounding = stateSnapshot.useMapsGrounding,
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
        val stateSnapshot = _chatUiState.value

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
                modelOption = stateSnapshot.selectedModel,
                useSearchGrounding = stateSnapshot.useSearchGrounding,
                useMapsGrounding = stateSnapshot.useMapsGrounding,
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

    // --- Local Voice Dictation / TTS ---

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

    // --- Gemini Live Voice Conversations & Live BN<->EN Translation ---

    fun setLiveSessionMode(mode: LiveSessionMode) {
        if (_liveVoiceUiState.value.isActive || _liveVoiceUiState.value.isConnecting) return
        _liveVoiceUiState.update { it.copy(mode = mode, errorMessage = null) }
    }

    fun clearLiveTranscripts() {
        _liveVoiceUiState.update { it.copy(transcriptTurns = emptyList(), errorMessage = null) }
    }

    fun startLiveVoiceSession() {
        if (_liveVoiceUiState.value.isActive || _liveVoiceUiState.value.isConnecting) return
        val mode = _liveVoiceUiState.value.mode
        val langLabel = userProfile.value.languageModeEnum().labelEn

        _liveVoiceUiState.update {
            it.copy(isConnecting = true, errorMessage = null)
        }

        liveSessionJob?.cancel()
        liveSessionJob = viewModelScope.launch {
            val connectResult = repository.studioAiService.connectLiveSession(
                mode = mode,
                preferredLanguageLabel = langLabel
            )
            connectResult.onSuccess { session ->
                activeLiveSession = session
                _liveVoiceUiState.update {
                    it.copy(isConnecting = false, isActive = true, errorMessage = null)
                }
                val config = repository.studioAiService.buildLiveAudioConfig { inputText, outputText ->
                    appendLiveTranscript("You", inputText)
                    appendLiveTranscript("Aria", outputText)
                }
                try {
                    session.startAudioConversation(config)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Live audio conversation error", e)
                    _liveVoiceUiState.update {
                        it.copy(
                            isConnecting = false,
                            isActive = false,
                            errorMessage = e.localizedMessage ?: "Live audio conversation interrupted."
                        )
                    }
                    stopLiveVoiceSession()
                }
            }.onFailure { err ->
                _liveVoiceUiState.update {
                    it.copy(
                        isConnecting = false,
                        isActive = false,
                        errorMessage = err.localizedMessage ?: "Failed to start Live Voice session."
                    )
                }
            }
        }
    }

    private fun appendLiveTranscript(speaker: String, delta: String?) {
        val clean = delta?.trim().orEmpty()
        if (clean.isEmpty()) return
        _liveVoiceUiState.update { state ->
            val current = state.transcriptTurns.toMutableList()
            val last = current.lastOrNull()
            if (last != null && last.speaker == speaker) {
                current[current.lastIndex] = last.copy(text = "${last.text} $clean".trim())
            } else {
                current.add(
                    LiveTranscriptTurn(
                        id = UUID.randomUUID().toString(),
                        speaker = speaker,
                        text = clean
                    )
                )
            }
            state.copy(transcriptTurns = current.takeLast(30))
        }
    }

    fun stopLiveVoiceSession() {
        liveSessionJob?.cancel()
        liveSessionJob = null
        val session = activeLiveSession
        activeLiveSession = null
        _liveVoiceUiState.update { it.copy(isConnecting = false, isActive = false) }
        if (session != null) {
            viewModelScope.launch {
                runCatching { session.stopAudioConversation() }
                runCatching { session.close() }
            }
        }
    }

    // --- Image Generation & Editing Studio ---

    fun onImagePromptChange(value: String) {
        _imageStudioState.update { it.copy(prompt = value) }
    }

    fun onImageAspectRatioChange(ratio: String) {
        _imageStudioState.update { it.copy(aspectRatioKey = ratio) }
    }

    fun onSourceImageSelected(bitmap: Bitmap?) {
        _imageStudioState.update { it.copy(sourceImageBitmap = bitmap, errorMessage = null) }
    }

    fun generateOrEditImage() {
        val state = _imageStudioState.value
        if (state.isGenerating) return
        _imageStudioState.update { it.copy(isGenerating = true, errorMessage = null) }
        viewModelScope.launch {
            val result = repository.studioAiService.generateOrEditImage(
                prompt = state.prompt,
                aspectRatioKey = state.aspectRatioKey,
                sourceImage = state.sourceImageBitmap
            )
            result.onSuccess { output ->
                _imageStudioState.update {
                    it.copy(
                        isGenerating = false,
                        generatedBitmap = output.bitmap,
                        generatedCaption = output.caption,
                        errorMessage = null
                    )
                }
            }.onFailure { err ->
                _imageStudioState.update {
                    it.copy(
                        isGenerating = false,
                        errorMessage = err.localizedMessage ?: "Failed to generate image."
                    )
                }
            }
        }
    }

    // --- Docs & Audio Analyzer ---

    fun setAnalysisAudioMode(isAudio: Boolean) {
        _docAudioState.update {
            it.copy(
                isAudioMode = isAudio,
                selectedFileName = "",
                selectedMimeType = "",
                selectedBytes = null,
                resultText = "",
                errorMessage = null
            )
        }
    }

    fun onAnalysisFilePicked(fileName: String, mimeType: String, bytes: ByteArray) {
        _docAudioState.update {
            it.copy(
                selectedFileName = fileName,
                selectedMimeType = mimeType,
                selectedBytes = bytes,
                errorMessage = null
            )
        }
    }

    fun onDocInstructionChanged(instruction: String) {
        _docAudioState.update { it.copy(instruction = instruction) }
    }

    fun onAudioActionModeChanged(actionMode: String) {
        _docAudioState.update { it.copy(audioActionMode = actionMode) }
    }

    fun runDocOrAudioAnalysis() {
        val state = _docAudioState.value
        if (state.isAnalyzing) return
        val bytes = state.selectedBytes
        if (bytes == null || bytes.isEmpty()) {
            _docAudioState.update {
                it.copy(errorMessage = "অনুগ্রহ করে একটি ফাইল নির্বাচন করুন। / Please pick a document or audio file first.")
            }
            return
        }
        _docAudioState.update { it.copy(isAnalyzing = true, errorMessage = null) }
        viewModelScope.launch {
            val result = if (state.isAudioMode) {
                repository.studioAiService.transcribeAndTranslateAudio(
                    bytes = bytes,
                    mimeType = state.selectedMimeType.ifBlank { "audio/mpeg" },
                    actionMode = state.audioActionMode
                )
            } else {
                repository.studioAiService.analyzeDocumentOrFile(
                    bytes = bytes,
                    mimeType = state.selectedMimeType.ifBlank { "application/pdf" },
                    fileName = state.selectedFileName.ifBlank { "document" },
                    instruction = state.instruction
                )
            }
            result.onSuccess { text ->
                _docAudioState.update { it.copy(isAnalyzing = false, resultText = text, errorMessage = null) }
            }.onFailure { err ->
                _docAudioState.update {
                    it.copy(
                        isAnalyzing = false,
                        errorMessage = err.localizedMessage ?: "Analysis failed."
                    )
                }
            }
        }
    }

    // --- Sort, Score & Decide + Smart Search & Match ---

    fun onDecisionTopicChange(topic: String) {
        _decideSearchState.update { it.copy(decisionTopic = topic) }
    }

    fun onDecisionContextChange(ctx: String) {
        _decideSearchState.update { it.copy(decisionContext = ctx) }
    }

    fun evaluateDecision() {
        val state = _decideSearchState.value
        if (state.isScoring) return
        _decideSearchState.update { it.copy(isScoring = true, decisionError = null) }
        viewModelScope.launch {
            val uid = userProfile.value.userId.ifBlank { "user" }
            val result = repository.studioAiService.evaluateSortScoreDecide(
                userId = uid,
                topic = state.decisionTopic,
                extraContext = state.decisionContext
            )
            result.onSuccess { record ->
                val saveRes = repository.saveDecisionRecord(record)
                val saved = saveRes.getOrDefault(record)
                _decideSearchState.update {
                    it.copy(isScoring = false, latestDecision = saved, decisionError = null)
                }
            }.onFailure { err ->
                _decideSearchState.update {
                    it.copy(
                        isScoring = false,
                        decisionError = err.localizedMessage ?: "Decision evaluation failed."
                    )
                }
            }
        }
    }

    fun deleteDecision(decisionId: String) {
        viewModelScope.launch {
            repository.deleteDecisionRecord(decisionId)
        }
    }

    fun onSearchQueryChange(query: String) {
        _decideSearchState.update { it.copy(searchQuery = query) }
    }

    fun runSmartSearch() {
        val state = _decideSearchState.value
        if (state.isSearching) return
        _decideSearchState.update { it.copy(isSearching = true, searchError = null) }
        viewModelScope.launch {
            val memories = (memoriesState.value as? ResourceState.Success)?.data.orEmpty()
            val messages = (messagesState.value as? ResourceState.Success)?.data.orEmpty()
            val result = repository.studioAiService.smartSemanticSearch(
                query = state.searchQuery,
                memories = memories,
                messages = messages
            )
            result.onSuccess { matches ->
                _decideSearchState.update {
                    it.copy(isSearching = false, searchMatches = matches, searchError = null)
                }
            }.onFailure { err ->
                _decideSearchState.update {
                    it.copy(
                        isSearching = false,
                        searchError = err.localizedMessage ?: "Smart search failed."
                    )
                }
            }
        }
    }

    // --- Settings & Memories ---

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
        stopLiveVoiceSession()
        voiceManager.release()
    }
}
