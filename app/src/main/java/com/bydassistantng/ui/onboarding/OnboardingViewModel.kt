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
import kotlinx.coroutines.flow.first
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

    /** The provider settings already saved, so running setup again shows them instead of resetting them. */
    private val _apiSetup = MutableStateFlow<OnboardingApiSetup?>(null)
    val apiSetup: StateFlow<OnboardingApiSetup?> = _apiSetup.asStateFlow()

    /** Whether a key is already saved (the setup run again): the key field may then be left empty to keep it. */
    private val _hasSavedKey = MutableStateFlow(false)
    val hasSavedKey: StateFlow<Boolean> = _hasSavedKey.asStateFlow()

    /** Whether the head unit's auto-start screen was opened since the last update, as Settings shows it. */
    private val _autoStartVisited = MutableStateFlow(false)
    val autoStartVisited: StateFlow<Boolean> = _autoStartVisited.asStateFlow()

    /**
     * Reads what is set now, each time the setup is shown: it can be run again from Settings, and shows the current choices
     * rather than the defaults. This model lives as long as the activity, so nothing may be left over from the last run.
     */
    fun load() {
        _errorMessage.value = null
        _appLanguage.value = AppLanguage.choice(context)
        viewModelScope.launch {
            _language.value = preferencesRepository.assistantLanguage.first()
            _hasSavedKey.value = secureCredentials.hasApiKey()
            val format = preferencesRepository.apiFormat.first()
            _apiSetup.value = OnboardingApiSetup(
                format = format,
                baseUrl = preferencesRepository.apiBaseUrl.first(),
                model = preferencesRepository.apiModel.first(),
                appId = preferencesRepository.doubaoAppId.first(),
                voice = preferencesRepository.doubaoVoice.first(),
            )
            val updated = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime }.getOrDefault(0L)
            _autoStartVisited.value = preferencesRepository.autoStartVisitedAt.first() > updated
        }
    }

    fun setLanguage(language: AssistantLanguage) {
        _language.value = language
        viewModelScope.launch { preferencesRepository.setAssistantLanguage(language) }
    }

    /** The user has been sent to the head unit's auto-start screen (the app cannot see what they did there). */
    fun markAutoStartVisited() {
        viewModelScope.launch { preferencesRepository.markAutoStartVisited() }
    }

    /** Saves the provider settings and the typed key, then finishes. An empty key keeps one saved before (setup run again). */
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
        val appIdValue = appId.trim()
        viewModelScope.launch {
            if (apiKey.isBlank()) {
                if (!secureCredentials.hasApiKey()) {
                    _errorMessage.value = AppLanguage.string(context, R.string.onb_enter_key)
                    return@launch
                }
            } else if (!secureCredentials.setApiKey(apiKey.trim())) {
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

data class OnboardingApiSetup(
    val format: ApiFormat,
    val baseUrl: String,
    val model: String,
    val appId: String,
    val voice: String,
)
