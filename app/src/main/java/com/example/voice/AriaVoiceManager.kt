package com.example.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.example.domain.GreetingEngine
import com.example.model.LanguageMode
import com.example.model.LanguageTag
import com.example.model.VoiceRecognitionLocale
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val TAG = "AriaVoiceManager"
private const val ERROR_LANGUAGE_NOT_SUPPORTED_COMPAT = 12
private const val ERROR_LANGUAGE_UNAVAILABLE_COMPAT = 13

class AriaVoiceManager(context: Context) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null

    private var activeSessionId = 0L
    private var stopRequestedSessionId = -1L
    private var cancelledSessionId = -1L
    private var activePartialFallback = ""

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _isSpeechReady = MutableStateFlow(false)
    val isSpeechReady: StateFlow<Boolean> = _isSpeechReady.asStateFlow()

    private val _partialTranscript = MutableStateFlow("")
    val partialTranscript: StateFlow<String> = _partialTranscript.asStateFlow()

    private val _rmsDb = MutableStateFlow(0f)
    val rmsDb: StateFlow<Float> = _rmsDb.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _speakingMessageId = MutableStateFlow<String?>(null)
    val speakingMessageId: StateFlow<String?> = _speakingMessageId.asStateFlow()

    private val _isTtsReady = MutableStateFlow(false)
    val isTtsReady: StateFlow<Boolean> = _isTtsReady.asStateFlow()

    init {
        initTextToSpeech()
    }

    private fun runOnMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            mainHandler.post(action)
        }
    }

    private fun initTextToSpeech() {
        try {
            textToSpeech = TextToSpeech(appContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    _isTtsReady.value = true
                    textToSpeech?.setPitch(1.03f)
                    textToSpeech?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            _isSpeaking.value = true
                        }

                        override fun onDone(utteranceId: String?) {
                            _isSpeaking.value = false
                            _speakingMessageId.value = null
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            _isSpeaking.value = false
                            _speakingMessageId.value = null
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            _isSpeaking.value = false
                            _speakingMessageId.value = null
                        }
                    })
                } else {
                    Log.w(TAG, "TextToSpeech initialization failed with status=$status")
                    _isTtsReady.value = false
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create TextToSpeech engine", e)
            _isTtsReady.value = false
        }
    }

    fun isSpeechRecognitionAvailable(): Boolean = try {
        SpeechRecognizer.isRecognitionAvailable(appContext)
    } catch (e: Exception) {
        Log.w(TAG, "Unable to query SpeechRecognizer availability", e)
        false
    }

    fun startListening(
        voiceLocale: VoiceRecognitionLocale = VoiceRecognitionLocale.BENGALI,
        languageMode: LanguageMode = LanguageMode.AUTO,
        onPartialResult: (String) -> Unit = {},
        onFinalResult: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        runOnMain {
            if (!isSpeechRecognitionAvailable()) {
                val msg = if (voiceLocale == VoiceRecognitionLocale.ENGLISH || languageMode == LanguageMode.EN) {
                    "Speech recognition service is unavailable on this device."
                } else {
                    "এই ডিভাইসে ভয়েস রিকগনিশন সেবা পাওয়া যায়নি। / Speech recognition is unavailable on this device."
                }
                onError(msg)
                return@runOnMain
            }

            startSessionOnMain(
                locale = voiceLocale,
                overrideTag = voiceLocale.languageTag,
                allowFallbackRetry = true,
                onPartialResult = onPartialResult,
                onFinalResult = onFinalResult,
                onError = onError
            )
        }
    }

    private fun startSessionOnMain(
        locale: VoiceRecognitionLocale,
        overrideTag: String,
        allowFallbackRetry: Boolean,
        onPartialResult: (String) -> Unit,
        onFinalResult: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        stopSpeaking()
        destroyRecognizerOnMain()

        val sessionId = ++activeSessionId
        stopRequestedSessionId = -1L
        cancelledSessionId = -1L
        activePartialFallback = ""

        try {
            val recognizer = SpeechRecognizer.createSpeechRecognizer(appContext)
            speechRecognizer = recognizer

            val intent = buildSpeechRecognizerIntent(
                callingPackage = appContext.packageName,
                languageTag = overrideTag
            )

            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    if (sessionId != activeSessionId || sessionId == cancelledSessionId) return
                    _isListening.value = true
                    _isSpeechReady.value = true
                    _partialTranscript.value = ""
                }

                override fun onBeginningOfSpeech() {
                    if (sessionId != activeSessionId || sessionId == cancelledSessionId) return
                    _isSpeechReady.value = true
                }

                override fun onRmsChanged(rmsdB: Float) {
                    if (sessionId != activeSessionId || sessionId == cancelledSessionId) return
                    _rmsDb.value = rmsdB.coerceIn(0f, 12f)
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    if (sessionId != activeSessionId) return
                    _isListening.value = false
                    _isSpeechReady.value = false
                    _rmsDb.value = 0f
                }

                override fun onError(error: Int) {
                    if (sessionId != activeSessionId) return
                    if (sessionId == cancelledSessionId) {
                        resetListeningIndicators()
                        destroyRecognizerOnMain()
                        return
                    }

                    // Fallback automatically if primary region tag (e.g. bn-BD) is unavailable
                    val fallback = locale.fallbackTag
                    if (allowFallbackRetry &&
                        fallback != null &&
                        overrideTag != fallback &&
                        (error == ERROR_LANGUAGE_NOT_SUPPORTED_COMPAT || error == ERROR_LANGUAGE_UNAVAILABLE_COMPAT)
                    ) {
                        Log.w(TAG, "Locale $overrideTag unavailable (code=$error); retrying with fallback $fallback")
                        mainHandler.post {
                            if (sessionId == activeSessionId && sessionId != cancelledSessionId) {
                                startSessionOnMain(
                                    locale = locale,
                                    overrideTag = fallback,
                                    allowFallbackRetry = false,
                                    onPartialResult = onPartialResult,
                                    onFinalResult = onFinalResult,
                                    onError = onError
                                )
                            }
                        }
                        return
                    }

                    // Recover once if system recognizer was temporarily busy
                    if (allowFallbackRetry && error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
                        Log.w(TAG, "SpeechRecognizer busy; recreating session")
                        destroyRecognizerOnMain()
                        mainHandler.postDelayed({
                            if (sessionId == activeSessionId && sessionId != cancelledSessionId) {
                                startSessionOnMain(
                                    locale = locale,
                                    overrideTag = overrideTag,
                                    allowFallbackRetry = false,
                                    onPartialResult = onPartialResult,
                                    onFinalResult = onFinalResult,
                                    onError = onError
                                )
                            }
                        }, 160L)
                        return
                    }

                    val capturedPartial = activePartialFallback.trim()
                    val wasManualStop = (sessionId == stopRequestedSessionId)
                    resetListeningIndicators()
                    destroyRecognizerOnMain()

                    if (wasManualStop &&
                        capturedPartial.isNotBlank() &&
                        (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                    ) {
                        onFinalResult(capturedPartial)
                        return
                    }

                    val message = resolveErrorMessage(error, isEnglish = (locale == VoiceRecognitionLocale.ENGLISH))
                    if (message != null) {
                        onError(message)
                    }
                }

                override fun onResults(results: Bundle?) {
                    if (sessionId != activeSessionId || sessionId == cancelledSessionId) return
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val spoken = matches
                        ?.firstOrNull { !it.isNullOrBlank() }
                        ?.trim()
                        .orEmpty()
                        .ifBlank { activePartialFallback.trim() }

                    resetListeningIndicators()
                    destroyRecognizerOnMain()

                    if (spoken.isNotBlank()) {
                        onFinalResult(spoken)
                    } else {
                        val msg = if (locale == VoiceRecognitionLocale.ENGLISH) {
                            "No speech recognized. Please try speaking again."
                        } else {
                            "কোনো কথা শোনা যায়নি, অনুগ্রহ করে আবার বলুন।"
                        }
                        onError(msg)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    if (sessionId != activeSessionId || sessionId == cancelledSessionId) return
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull { !it.isNullOrBlank() }
                        ?.trim()
                        .orEmpty()
                    if (partial.isNotBlank()) {
                        activePartialFallback = partial
                        _partialTranscript.value = partial
                        onPartialResult(partial)
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            _isListening.value = true
            _isSpeechReady.value = false
            _partialTranscript.value = ""
            Log.d(TAG, "Starting SpeechRecognizer with language=$overrideTag")
            recognizer.startListening(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Error starting SpeechRecognizer", e)
            resetListeningIndicators()
            destroyRecognizerOnMain()
            onError(e.localizedMessage ?: "Voice input failed to start.")
        }
    }

    fun stopListening() {
        runOnMain {
            stopRequestedSessionId = activeSessionId
            activePartialFallback = _partialTranscript.value.trim()
            try {
                speechRecognizer?.stopListening()
            } catch (e: Exception) {
                Log.w(TAG, "stopListening ignored: ${e.message}")
            } finally {
                _isListening.value = false
                _isSpeechReady.value = false
                _rmsDb.value = 0f
            }
        }
    }

    fun cancelListening() {
        runOnMain {
            cancelledSessionId = activeSessionId
            activeSessionId++
            activePartialFallback = ""
            try {
                speechRecognizer?.cancel()
            } catch (e: Exception) {
                Log.w(TAG, "cancelListening ignored: ${e.message}")
            }
            resetListeningIndicators()
            destroyRecognizerOnMain()
        }
    }

    private fun resetListeningIndicators() {
        _isListening.value = false
        _isSpeechReady.value = false
        _rmsDb.value = 0f
        _partialTranscript.value = ""
        activePartialFallback = ""
    }

    fun speak(
        messageId: String,
        text: String,
        speechRate: Float = 0.95f,
        onUnavailable: (String) -> Unit = {}
    ) {
        val tts = textToSpeech
        if (tts == null || !_isTtsReady.value) {
            onUnavailable("ভয়েস আউটপুট (TTS) এখনো প্রস্তুত নয়।")
            return
        }

        val cleanText = text.replace(Regex("[*_`#>]"), " ").trim()
        if (cleanText.isBlank()) return

        val detected = GreetingEngine.detectLanguageTag(cleanText)
        val targetLocale = when (detected) {
            LanguageTag.BN, LanguageTag.MIXED -> Locale("bn", "BD")
            LanguageTag.EN -> Locale.US
        }

        val langStatus = tts.setLanguage(targetLocale)
        if (langStatus == TextToSpeech.LANG_MISSING_DATA || langStatus == TextToSpeech.LANG_NOT_SUPPORTED) {
            if (targetLocale.language == "bn") {
                val indiaBn = tts.setLanguage(Locale("bn", "IN"))
                if (indiaBn == TextToSpeech.LANG_MISSING_DATA || indiaBn == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.setLanguage(Locale.US)
                }
            }
        }

        tts.setSpeechRate(speechRate.coerceIn(0.5f, 1.5f))
        tts.setPitch(1.03f)

        _speakingMessageId.value = messageId
        _isSpeaking.value = true
        val params = Bundle()
        tts.speak(cleanText, TextToSpeech.QUEUE_FLUSH, params, messageId)
    }

    fun stopSpeaking() {
        try {
            textToSpeech?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "stopSpeaking error: ${e.message}")
        } finally {
            _isSpeaking.value = false
            _speakingMessageId.value = null
        }
    }

    private fun destroyRecognizerOnMain() {
        try {
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        }
        speechRecognizer = null
    }

    fun release() {
        runOnMain {
            cancelledSessionId = activeSessionId
            activeSessionId++
            try {
                speechRecognizer?.cancel()
            } catch (_: Exception) {
            }
            resetListeningIndicators()
            destroyRecognizerOnMain()
            stopSpeaking()
            try {
                textToSpeech?.shutdown()
            } catch (_: Exception) {
            }
            textToSpeech = null
        }
    }

    companion object {
        fun buildSpeechRecognizerIntent(callingPackage: String, languageTag: String): Intent {
            return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, callingPackage)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            }
        }

        fun resolveErrorMessage(errorCode: Int, isEnglish: Boolean): String? {
            return when (errorCode) {
                SpeechRecognizer.ERROR_AUDIO ->
                    if (isEnglish) "Audio recording error. Please check your microphone."
                    else "অডিও রেকর্ডিং সমস্যা হয়েছে, অনুগ্রহ করে মাইক্রোফোন পরীক্ষা করুন।"

                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                    if (isEnglish) "Microphone permission is required for voice input."
                    else "ভয়েস ব্যবহারের জন্য মাইক্রোফোন অনুমতি প্রয়োজন।"

                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                    if (isEnglish) "Network error during speech recognition. Please check your connection."
                    else "নেটওয়ার্ক সমস্যার কারণে ভয়েস বোঝা যায়নি।"

                SpeechRecognizer.ERROR_NO_MATCH ->
                    if (isEnglish) "Couldn't catch that clearly. Please speak again."
                    else "কথাটি স্পষ্ট বোঝা যায়নি, অনুগ্রহ করে আবার বলুন।"

                SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                    if (isEnglish) "No speech detected. Tap the mic to try again."
                    else "কোনো কথা শোনা যায়নি। আবার চেষ্টা করতে মাইক চাপুন।"

                SpeechRecognizer.ERROR_SERVER ->
                    if (isEnglish) "Speech server unavailable right now. Please try again."
                    else "ভয়েস সার্ভার এই মুহূর্তে সাড়া দিচ্ছে না। আবার চেষ্টা করুন।"

                ERROR_LANGUAGE_NOT_SUPPORTED_COMPAT, ERROR_LANGUAGE_UNAVAILABLE_COMPAT ->
                    if (isEnglish) "Selected speech language is not available on this device."
                    else "নির্বাচিত ভাষাটি ডিভাইসের ভয়েস প্যাক হিসেবে পাওয়া যায়নি। English মোডে চেষ্টা করতে পারেন।"

                SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                    if (isEnglish) "Microphone is busy. Please try again in a moment."
                    else "মাইক্রোফোন ব্যস্ত রয়েছে। একটু পরে আবার চেষ্টা করুন।"

                SpeechRecognizer.ERROR_CLIENT -> null

                else ->
                    if (isEnglish) "Voice recognition error ($errorCode). Please try again."
                    else "ভয়েস ইনপুট ত্রুটি ($errorCode)। অনুগ্রহ করে আবার চেষ্টা করুন।"
            }
        }
    }
}
