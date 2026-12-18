package com.bydassistantng.gemini

import androidx.annotation.StringRes
import com.bydassistantng.R
import com.bydassistantng.util.AppLanguage
import android.content.Context
import android.os.SystemClock
import android.util.Base64
import com.bydassistantng.data.AssistantLanguage
import com.bydassistantng.data.PreferencesRepository
import com.bydassistantng.data.SecureCredentials
import com.bydassistantng.util.AppLogger
import com.bydassistantng.vehicle.ShellHelperVehicleController
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "ConversationController"
// Model history, per real HTTP responses seen in the app log (not guesswork):
//  - gemini-3.7-flash: consistent HTTP 503 "experiencing high demand" — capacity-constrained this
//    close to its 2026-08-13 GA.
//  - gemini-2.5-flash: consistent HTTP 404 "no longer available to new users... use
//    models/gemini-3.6-flash" — retired outright for this account, not a transient issue at all.
// gemini-3.6-flash is literally the model Google's own 404 named as the replacement, and (GA'd
// 2026-07-21) has had longer to scale capacity than 3.7. Revisit only against another real error.
private const val MODEL = "gemini-3.6-flash"

/** One turn's progress, reported back to the caller (service/UI) as it happens. */
sealed interface TurnStatus {
    data object Thinking : TurnStatus
    data class DispatchingCommand(val displayName: String) : TurnStatus
    data class Speaking(val text: String, val language: AssistantLanguage) : TurnStatus
    data class Failed(val message: String) : TurnStatus

    /** A Live turn finished with nothing further to report — lets a UI that was showing
     * "Listening…" go back to idle even when the turn produced no transcript (e.g. silence). The
     * classic path never emits this: its callers already treat the end of `runTurn` as the end. */
    data object Done : TurnStatus

    /** The mic has (re)opened for the user's next utterance — in a conversation this happens after
     * every reply, without a press. */
    data object Listening : TurnStatus
}

/**
 * Owns one full voice turn: recorded audio in, spoken (well, text-to-speak) reply out, with an
 * optional Gemini-function-call detour through the vehicle-control registry in between. Replaces
 * the old app's local bilingual keyword matcher entirely — Gemini decides whether to reply
 * conversationally or call a function, and can only ever call one that was declared to it.
 *
 * [Mutex]-guarded: a second call while a turn is in flight waits rather than racing it, since both
 * would share the same conversation-less, single-turn history (no multi-turn memory across calls
 * by design — each tap is a fresh, independent request).
 */
@Singleton
class ConversationController @Inject constructor(
    private val geminiClient: GeminiClient,
    private val openAiClient: OpenAiClient,
    private val secureCredentials: SecureCredentials,
    private val preferencesRepository: PreferencesRepository,
    // The same instance the Live path uses, so there is only ever one helper process. It does
    // nothing (no ADB, no process) until a vehicle command is actually dispatched or warmed up.
    private val vehicleController: ShellHelperVehicleController,
    @ApplicationContext private val context: Context,
) {
    private val mutex = Mutex()

    suspend fun runTurn(audioFile: File, mimeType: String, onStatus: suspend (TurnStatus) -> Unit) {
        val turnId = SystemClock.elapsedRealtime() % 100_000
        val turnStartMs = SystemClock.elapsedRealtime()
        AppLogger.log(TAG, "[turn $turnId] requesting mutex (audio=${audioFile.length()} bytes, mime=$mimeType)")

        mutex.withLock {
            AppLogger.log(TAG, "[turn $turnId] acquired mutex after ${SystemClock.elapsedRealtime() - turnStartMs}ms")
            VehicleFunctionDispatcher.newUserTurn()
            onStatus(TurnStatus.Thinking)

            val apiKey = secureCredentials.getApiKey()
            if (apiKey.isNullOrBlank()) {
                AppLogger.log(TAG, "[turn $turnId] aborted: no API key configured")
                onStatus(TurnStatus.Failed(text(R.string.classic_no_key)))
                return
            }

            val language = preferencesRepository.assistantLanguage.first()
            val apiFormat = preferencesRepository.apiFormat.first()
            val apiBaseUrl = preferencesRepository.apiBaseUrl.first()
            if (apiFormat == ApiFormat.OPENAI) {
                runOpenAiTurn(turnId, turnStartMs, apiKey, apiBaseUrl, language, audioFile, mimeType, onStatus)
                return@withLock
            }
            if (apiFormat == ApiFormat.DOUBAO) {
                AppLogger.logError(TAG, "[turn $turnId] Doubao format has no classic REST pipeline")
                onStatus(TurnStatus.Failed(text(R.string.fail_generic)))
                return@withLock
            }
            // Vehicle commands are only ever declared when the user has explicitly armed vehicle
            // control, so Gemini structurally cannot call one otherwise (navigation is always offered).
            val vehicleControlEnabled = preferencesRepository.vehicleControlEnabled.first()
            val webSearchEnabled = preferencesRepository.webSearchEnabled.first()
            val tools = assistantTools(
                vehicleControlEnabled,
                webSearch = webSearchEnabled,
                favoritePlaces = preferencesRepository.favoritePlaces.first().map { it.name },
            )

            val encodeStartMs = SystemClock.elapsedRealtime()
            val audioBase64 = try {
                withContext(Dispatchers.IO) { Base64.encodeToString(audioFile.readBytes(), Base64.NO_WRAP) }
            } catch (e: IOException) {
                AppLogger.logError(TAG, "[turn $turnId] failed to read recorded audio", e)
                onStatus(TurnStatus.Failed(text(R.string.classic_cant_read)))
                return
            }
            AppLogger.log(TAG, "[turn $turnId] encoded audio in ${SystemClock.elapsedRealtime() - encodeStartMs}ms (${audioBase64.length} base64 chars, vehicleControl=$vehicleControlEnabled)")

            // A turn without a conversation has no experimental features or memory to switch on; vehicle control is the one
            // switch that matters here, and when it is off the assistant says where to switch it on. Web search is a tool.
            val switchedOff = if (vehicleControlEnabled) {
                emptyList()
            } else {
                listOf(SwitchedOff(SwitchableFeature.VEHICLE_CONTROL, SettingsPaths.of(context, SwitchableFeature.VEHICLE_CONTROL)))
            }
            val systemInstruction = GeminiContent(
                parts = listOf(
                    GeminiPart(
                        text = voiceAssistantSystemPrompt(
                            language,
                            webSearch = webSearchEnabled,
                            switchedOff = switchedOff,
                            navigationAppPath = SettingsPaths.navigationApp(context),
                            favoritePlacesPath = SettingsPaths.favoritePlaces(context),
                        ),
                    ),
                ),
            )
            val history = mutableListOf(
                GeminiContent(role = "user", parts = listOf(GeminiPart(inlineData = GeminiInlineData(mimeType, audioBase64)))),
            )

            val firstCallStartMs = SystemClock.elapsedRealtime()
            val firstContent = when (val result = geminiClient.generateContent(apiKey, apiBaseUrl, MODEL, GeminiRequest(history, systemInstruction, tools))) {
                is GeminiResult.Failure -> {
                    AppLogger.log(TAG, "[turn $turnId] first call failed after ${SystemClock.elapsedRealtime() - firstCallStartMs}ms: ${result.error}")
                    return onStatus(TurnStatus.Failed(describeError(result)))
                }
                is GeminiResult.Success -> result.content
            }
            AppLogger.log(TAG, "[turn $turnId] first call succeeded after ${SystemClock.elapsedRealtime() - firstCallStartMs}ms")

            val functionCall = firstContent.parts.firstOrNull { it.functionCall != null }?.functionCall
            if (functionCall == null) {
                val text = firstContent.parts.firstOrNull { !it.text.isNullOrBlank() }?.text
                AppLogger.log(TAG, "[turn $turnId] done (text reply, total ${SystemClock.elapsedRealtime() - turnStartMs}ms)")
                onStatus(if (text != null) TurnStatus.Speaking(text, language) else TurnStatus.Failed(text(R.string.classic_empty_reply)))
                return
            }

            AppLogger.log(TAG, "[turn $turnId] function call: ${functionCall.name}(${functionCall.args})")
            val dispatchResponse = VehicleFunctionDispatcher.dispatch(
                functionCall, vehicleControlEnabled, vehicleController, context,
            ) { displayName -> onStatus(TurnStatus.DispatchingCommand(displayName)) }

            history += GeminiContent(role = "model", parts = firstContent.parts)
            history += GeminiContent(
                role = "user",
                parts = listOf(GeminiPart(functionResponse = GeminiFunctionResponse(functionCall.name, dispatchResponse))),
            )

            val secondCallStartMs = SystemClock.elapsedRealtime()
            when (val followUp = geminiClient.generateContent(apiKey, apiBaseUrl, MODEL, GeminiRequest(history, systemInstruction, tools))) {
                is GeminiResult.Failure -> {
                    AppLogger.log(TAG, "[turn $turnId] follow-up call failed after ${SystemClock.elapsedRealtime() - secondCallStartMs}ms: ${followUp.error}")
                    onStatus(TurnStatus.Failed(describeError(followUp)))
                }
                is GeminiResult.Success -> {
                    AppLogger.log(TAG, "[turn $turnId] follow-up call succeeded after ${SystemClock.elapsedRealtime() - secondCallStartMs}ms, total ${SystemClock.elapsedRealtime() - turnStartMs}ms")
                    val text = followUp.content.parts.firstOrNull { !it.text.isNullOrBlank() }?.text
                    onStatus(if (text != null) TurnStatus.Speaking(text, language) else TurnStatus.Failed(text(R.string.classic_empty_reply)))
                }
            }
        }
    }

    /**
     * One OpenAI-format turn: the recorded audio is transcribed by `/audio/transcriptions`, the text goes to
     * `/chat/completions` (with the same function declarations), tool calls are dispatched through the same
     * [VehicleFunctionDispatcher], and the final text is returned for [com.bydassistantng.audio.ReplySpeaker] to speak.
     */
    private suspend fun runOpenAiTurn(
        turnId: Long,
        turnStartMs: Long,
        apiKey: String,
        apiBaseUrl: String,
        language: AssistantLanguage,
        audioFile: File,
        mimeType: String,
        onStatus: suspend (TurnStatus) -> Unit,
    ) {
        val vehicleControlEnabled = preferencesRepository.vehicleControlEnabled.first()
        val webSearchEnabled = preferencesRepository.webSearchEnabled.first()
        val tools = assistantTools(
            vehicleControlEnabled,
            webSearch = webSearchEnabled,
            favoritePlaces = preferencesRepository.favoritePlaces.first().map { it.name },
        )
        val model = preferencesRepository.apiModel.first()

        val transcribeStartMs = SystemClock.elapsedRealtime()
        val userText = when (val result = openAiClient.transcribe(apiKey, apiBaseUrl, audioFile, mimeType)) {
            is OpenAiResult.Failure -> {
                AppLogger.log(TAG, "[turn $turnId] transcription failed after ${SystemClock.elapsedRealtime() - transcribeStartMs}ms: ${result.error}")
                onStatus(TurnStatus.Failed(describeError(result)))
                return
            }
            is OpenAiResult.Success -> result.value
        }
        AppLogger.log(TAG, "[turn $turnId] transcribed in ${SystemClock.elapsedRealtime() - transcribeStartMs}ms (${userText.length} chars)")
        if (userText.isBlank()) {
            onStatus(TurnStatus.Failed(text(R.string.err_no_audio)))
            return
        }

        val switchedOff = if (vehicleControlEnabled) {
            emptyList()
        } else {
            listOf(SwitchedOff(SwitchableFeature.VEHICLE_CONTROL, SettingsPaths.of(context, SwitchableFeature.VEHICLE_CONTROL)))
        }
        val systemPrompt = voiceAssistantSystemPrompt(
            language,
            webSearch = webSearchEnabled,
            switchedOff = switchedOff,
            navigationAppPath = SettingsPaths.navigationApp(context),
            favoritePlacesPath = SettingsPaths.favoritePlaces(context),
        )
        val messages = mutableListOf(
            buildJsonObject {
                put("role", "system")
                put("content", systemPrompt)
            },
            buildJsonObject {
                put("role", "user")
                put("content", userText)
            },
        )

        val maxRounds = 3
        for (round in 1..maxRounds) {
            val callStartMs = SystemClock.elapsedRealtime()
            val reply = when (val result = openAiClient.chatCompletion(apiKey, apiBaseUrl, model, messages, tools)) {
                is OpenAiResult.Failure -> {
                    AppLogger.log(TAG, "[turn $turnId] chat call failed after ${SystemClock.elapsedRealtime() - callStartMs}ms: ${result.error}")
                    onStatus(TurnStatus.Failed(describeError(result)))
                    return
                }
                is OpenAiResult.Success -> result.value
            }
            AppLogger.log(TAG, "[turn $turnId] chat call $round succeeded after ${SystemClock.elapsedRealtime() - callStartMs}ms (${reply.toolCalls.size} tool calls)")
            if (reply.toolCalls.isEmpty()) {
                val answer = reply.content?.trim().orEmpty()
                if (answer.isEmpty()) {
                    onStatus(TurnStatus.Failed(text(R.string.classic_empty_reply)))
                } else {
                    AppLogger.log(TAG, "[turn $turnId] done (text reply, total ${SystemClock.elapsedRealtime() - turnStartMs}ms)")
                    onStatus(TurnStatus.Speaking(answer, language))
                }
                return
            }
            if (round == maxRounds) {
                AppLogger.log(TAG, "[turn $turnId] the model kept calling tools after $maxRounds rounds")
                onStatus(TurnStatus.Failed(text(R.string.classic_provider_error)))
                return
            }
            messages += reply.assistantMessage()
            for (call in reply.toolCalls) {
                val args = parseToolArguments(call.arguments)
                val functionCall = GeminiFunctionCall(call.name, args, id = call.id)
                AppLogger.log(TAG, "[turn $turnId] function call: ${functionCall.name}(${functionCall.args})")
                val dispatchResponse = VehicleFunctionDispatcher.dispatch(
                    functionCall, vehicleControlEnabled, vehicleController, context,
                ) { displayName -> onStatus(TurnStatus.DispatchingCommand(displayName)) }
                messages += buildJsonObject {
                    put("role", "tool")
                    put("tool_call_id", call.id)
                    put("content", dispatchResponse.toString())
                }
            }
        }
    }

    private fun parseToolArguments(raw: String): JsonObject =
        runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrElse { JsonObject(emptyMap()) }

    private fun text(@StringRes id: Int, vararg args: Any): String = AppLanguage.string(context, id, *args)

    private fun describeError(failure: GeminiResult.Failure): String = describeError(failure.error, failure.serverMessage)

    private fun describeError(failure: OpenAiResult.Failure): String = describeError(failure.error, failure.serverMessage)

    private fun describeError(error: GeminiError, serverMessage: String?): String = when (error) {
        GeminiError.INVALID_API_KEY -> text(R.string.classic_key_rejected)
        GeminiError.PERMISSION_DENIED -> text(R.string.classic_permission_denied, serverMessage?.let { " (\"$it\")" } ?: "")
        GeminiError.RATE_LIMITED -> text(R.string.classic_rate_limited)
        GeminiError.NETWORK_ERROR -> text(R.string.classic_network)
        GeminiError.PROVIDER_ERROR -> text(R.string.classic_provider_error)
        GeminiError.EMPTY_RESPONSE -> text(R.string.classic_empty_response)
    }
}
