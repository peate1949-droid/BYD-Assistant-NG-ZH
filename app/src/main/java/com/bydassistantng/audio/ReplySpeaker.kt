package com.bydassistantng.audio

import com.bydassistantng.data.AssistantLanguage
import com.bydassistantng.data.PreferencesRepository
import com.bydassistantng.data.SecureCredentials
import com.bydassistantng.gemini.ApiFormat
import com.bydassistantng.util.AppLogger
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "ReplySpeaker"

/**
 * Speaks a classic-pipeline text reply. With the Gemini format the device's own text-to-speech engine is used as
 * before; with the OpenAI format the reply is spoken by the API's `/audio/speech` endpoint (the car's head unit has no
 * TTS engine of its own), falling back to the device engine when one exists.
 */
@Singleton
class ReplySpeaker @Inject constructor(
    private val secureCredentials: SecureCredentials,
    private val preferencesRepository: PreferencesRepository,
    private val textToSpeech: TextToSpeechEngine,
    private val openAiSpeech: OpenAiSpeechEngine,
) {
    /** Whether a classic reply can be spoken at all. */
    suspend fun canSpeak(): Boolean =
        preferencesRepository.apiFormat.first() == ApiFormat.OPENAI || textToSpeech.canSpeak()

    suspend fun speak(text: String, language: AssistantLanguage) {
        if (preferencesRepository.apiFormat.first() == ApiFormat.OPENAI) {
            val apiKey = secureCredentials.getApiKey()
            val baseUrl = preferencesRepository.apiBaseUrl.first()
            if (!apiKey.isNullOrBlank() && openAiSpeech.speak(text, apiKey, baseUrl)) return
            AppLogger.logError(TAG, "OpenAI speech was not available — falling back to the device's speech engine")
        }
        textToSpeech.speak(text, language)
    }

    fun stop() {
        openAiSpeech.stop()
    }
}
