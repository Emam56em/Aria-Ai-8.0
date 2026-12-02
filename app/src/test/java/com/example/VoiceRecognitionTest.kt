package com.example

import android.speech.SpeechRecognizer
import com.example.model.LanguageMode
import com.example.model.VoiceRecognitionLocale
import com.example.model.VoiceUiState
import com.example.voice.AriaVoiceManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceRecognitionTest {

    @Test
    fun voiceRecognitionLocaleMapsLanguageModesAndToggles() {
        assertEquals(VoiceRecognitionLocale.BENGALI, VoiceRecognitionLocale.fromLanguageMode(LanguageMode.BN))
        assertEquals(VoiceRecognitionLocale.BENGALI, VoiceRecognitionLocale.fromLanguageMode(LanguageMode.AUTO))
        assertEquals(VoiceRecognitionLocale.ENGLISH, VoiceRecognitionLocale.fromLanguageMode(LanguageMode.EN))

        assertEquals("bn-BD", VoiceRecognitionLocale.BENGALI.languageTag)
        assertEquals("bn-IN", VoiceRecognitionLocale.BENGALI.fallbackTag)
        assertEquals("en-US", VoiceRecognitionLocale.ENGLISH.languageTag)
        assertEquals("en-GB", VoiceRecognitionLocale.ENGLISH.fallbackTag)

        assertEquals(VoiceRecognitionLocale.ENGLISH, VoiceRecognitionLocale.BENGALI.toggled())
        assertEquals(VoiceRecognitionLocale.BENGALI, VoiceRecognitionLocale.ENGLISH.toggled())
    }

    @Test
    fun voiceUiStateDefaultsSupportRealTimeBilingualInput() {
        val state = VoiceUiState()
        assertFalse(state.isListening)
        assertFalse(state.isSpeechReady)
        assertEquals("", state.partialTranscript)
        assertEquals(VoiceRecognitionLocale.BENGALI, state.voiceLocale)
        assertTrue(state.isVoiceAutoSend)
    }

    @Test
    fun resolveErrorMessageHandlesBengaliEnglishAndIgnoresClientError() {
        val bnNoMatch = AriaVoiceManager.resolveErrorMessage(SpeechRecognizer.ERROR_NO_MATCH, isEnglish = false)
        val enNoMatch = AriaVoiceManager.resolveErrorMessage(SpeechRecognizer.ERROR_NO_MATCH, isEnglish = true)
        val bnTimeout = AriaVoiceManager.resolveErrorMessage(SpeechRecognizer.ERROR_SPEECH_TIMEOUT, isEnglish = false)
        val enTimeout = AriaVoiceManager.resolveErrorMessage(SpeechRecognizer.ERROR_SPEECH_TIMEOUT, isEnglish = true)
        val bnUnsupported = AriaVoiceManager.resolveErrorMessage(12, isEnglish = false)
        val enUnsupported = AriaVoiceManager.resolveErrorMessage(13, isEnglish = true)

        assertNotNull(bnNoMatch)
        assertTrue(bnNoMatch!!.contains("স্পষ্ট"))
        assertNotNull(enNoMatch)
        assertTrue(enNoMatch!!.contains("Couldn't catch"))
        assertNotNull(bnTimeout)
        assertNotNull(enTimeout)
        assertNotNull(bnUnsupported)
        assertNotNull(enUnsupported)
        assertNull(AriaVoiceManager.resolveErrorMessage(SpeechRecognizer.ERROR_CLIENT, isEnglish = true))
    }
}
