package com.bydassistantng.ui.onboarding

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bydassistantng.R
import com.bydassistantng.data.AssistantLanguage
import com.bydassistantng.data.PreferencesRepository
import com.bydassistantng.data.SecureCredentials
import com.bydassistantng.gemini.ApiEndpoint
import com.bydassistantng.gemini.ApiFormat
import com.bydassistantng.util.AppLanguage
import com.bydassistantng.util.AppLanguageChoice
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val secureCredentials: SecureCredentials,
    private val preferencesRepository: PreferencesRepository,
) : ViewModel() {
    private val _appLanguage = MutableStateFlow(AppLanguage.choice(context))
    val appLanguage: StateFlow<AppLanguageChoice> = _appLanguage.asStateFlow()

    fun setAppLanguage(choice: AppLanguageChoice) {
        AppLanguage.setChoice(context, choice)
        _appLanguage.value = choice
        _errorMessage.value = null
    }

    private val _language = MutableStateFlow(AssistantLanguage.AUTO)
    val language: StateFlow<AssistantLanguage> = _language.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    fun setLanguage(language: AssistantLanguage) {
        _language.value = language
        viewModelScope.launch { preferencesRepository.setAssistantLanguage(language) }
    }

    /** The user has been sent to the head unit's auto-start screen (the app cannot see what they did there). */
    fun markAutoStartVisited() {
        viewModelScope.launch { preferencesRepository.markAutoStartVisited() }
    }

    fun saveApiSettingsAndFinish(
        format: ApiFormat,
        baseUrl: String,
        model: String,
        apiKey: String,
        appId: String,
        voice: String,
        onFinished: () -> Unit,
    ) {
        val normalizedUrl = ApiEndpoint.normalizeBaseUrl(format, baseUrl)
        if (normalizedUrl == null) {
            _errorMessage.value = AppLanguage.string(context, R.string.api_endpoint_invalid)
            return
        }
        val modelName = model.trim()
        if (format != ApiFormat.GEMINI && modelName.isEmpty()) {
            _errorMessage.value = AppLanguage.string(context, R.string.api_model_required)
            return
        }
        val voiceId = voice.trim()
        if (format == ApiFormat.DOUBAO && voiceId.isEmpty()) {
            _errorMessage.value = AppLanguage.string(context, R.string.doubao_voice_required)
            return
        }
        if (apiKey.isBlank()) {
            _errorMessage.value = AppLanguage.string(context, R.string.onb_enter_key)
            return
        }
        val appIdValue = appId.trim()
        viewModelScope.launch {
            val saved = secureCredentials.setApiKey(apiKey.trim())
            if (!saved) {
                _errorMessage.value = AppLanguage.string(context, R.string.api_save_failed)
                return@launch
            }
            val settingsSaved = runCatching {
                preferencesRepository.setApiFormat(format)
                preferencesRepository.setApiBaseUrl(format, normalizedUrl)
                if (format != ApiFormat.GEMINI) preferencesRepository.setApiModel(modelName)
                if (format == ApiFormat.DOUBAO) {
                    preferencesRepository.setDoubaoAppId(appIdValue)
                    preferencesRepository.setDoubaoVoice(voiceId)
                }
            }.isSuccess
            if (!settingsSaved) {
                _errorMessage.value = AppLanguage.string(context, R.string.api_save_failed)
                return@launch
            }
            preferencesRepository.setOnboardingCompleted(true)
            onFinished()
        }
    }
}
