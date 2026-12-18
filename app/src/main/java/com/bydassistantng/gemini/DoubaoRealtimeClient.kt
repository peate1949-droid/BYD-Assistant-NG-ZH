package com.bydassistantng.gemini

import android.os.SystemClock
import com.bydassistantng.data.PreferencesRepository
import com.bydassistantng.util.AppLogger
import com.bydassistantng.util.NetworkDebug
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "DoubaoRealtimeClient"

/**
 * Doubao Seeduplex full-duplex realtime voice transport: JSON text frames over WebSocket at
 * `wss://openspeech.bytedance.com/api/v3/duplex/realtime/dialogue` (see [DoubaoProtocol] for the codec).
 * Audio goes up as 16 kHz mono PCM16 Base64 and comes back as 24 kHz mono PCM16 in `response.output_audio.delta` —
 * the same PCM [com.bydassistantng.audio.LivePcmPlayer] already plays for Gemini Live.
 *
 * Auth: the new Volcano Engine console uses `X-Api-Key`; the old console uses `X-Api-App-Key` (App ID) and
 * `X-Api-Access-Key` (access token stored in the API key field).
 *
 * Function Calling is supported by the same session: `session.create` carries flat `{type:"function", name,
 * description, parameters}` tools; `response.function_call_arguments.done` delivers `{call_id, name, arguments}`
 * items, which are dispatched through [VehicleFunctionDispatcher] (car controls, navigation, media, Baidu search…)
 * and sent back as `conversation.item.create` items with `role: "tool"` and the same `call_id`.
 */
@Singleton
class DoubaoRealtimeClient @Inject constructor(
    private val preferencesRepository: PreferencesRepository,
) : RealtimeVoiceClient {
    private val httpClient = OkHttpClient.Builder().pingInterval(15, TimeUnit.SECONDS).build()

    private var webSocket: WebSocket? = null
    private val events = MutableSharedFlow<LiveEvent>(extraBufferCapacity = 64)
    override val eventFlow: SharedFlow<LiveEvent> = events.asSharedFlow()

    private val generation = AtomicInteger(0)
    private val eventCounter = AtomicLong(0)

    @Volatile override var isOpen = false
        private set

    @Volatile override var lastSetupFailure: FailureKind? = null
        private set

    @Volatile override var lastSetupTimedOut = false
        private set

    @Volatile private var inputMuted = false
    @Volatile private var setupSentAtMs = 0L

    override fun preconnect(baseUrl: String) = Unit

    override suspend fun connectAndSetup(
        apiKey: String,
        baseUrl: String,
        model: String,
        systemInstruction: GeminiContent,
        tools: List<GeminiTool>?,
        voiceName: String?,
        timeoutMs: Long,
    ): Boolean {
        close()
        lastSetupFailure = null
        lastSetupTimedOut = false
        inputMuted = false
        val ready = CompletableDeferred<Boolean>()
        val myGeneration = generation.incrementAndGet()
        fun isCurrent() = generation.get() == myGeneration
        val startedAt = SystemClock.elapsedRealtime()
        val endpoint = ApiEndpoint.doubaoDialogueUrl(baseUrl)
        val effectiveEndpoint = if (NetworkDebug.simulateOffline) offlineEndpoint(endpoint) else endpoint
        val appId = preferencesRepository.doubaoAppId.first()
        val requestBuilder = Request.Builder().url(effectiveEndpoint)
        if (appId.isNotBlank()) {
            requestBuilder.header("X-Api-App-Key", appId)
            requestBuilder.header("X-Api-Access-Key", apiKey)
        } else {
            requestBuilder.header("X-Api-Key", apiKey)
        }
        val modelName = model.ifBlank { ApiEndpoint.DEFAULT_DOUBAO_MODEL }
        AppLogger.log(TAG, "Opening Doubao realtime WebSocket (model=$modelName, auth=${if (appId.isNotBlank()) "AppID+AccessKey" else "ApiKey"})")

        webSocket = httpClient.newWebSocket(requestBuilder.build(), object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                if (!isCurrent()) return
                val openedAt = SystemClock.elapsedRealtime()
                setupSentAtMs = openedAt
                val instructions = systemInstruction.parts.mapNotNull { it.text }.joinToString("\n").trim()
                val voice = voiceName?.takeIf { it.isNotBlank() } ?: ApiEndpoint.DEFAULT_DOUBAO_VOICE
                val create = DoubaoProtocol.sessionCreate(nextEventId(), modelName, instructions, voice, tools)
                ws.send(DoubaoProtocol.encode(create))
                AppLogger.log(TAG, "WS open, sent session.create [connected in ${openedAt - startedAt}ms]")
            }

            override fun onMessage(ws: WebSocket, text: String) {
                if (isCurrent()) handleServerMessage(text, ready)
            }

            override fun onMessage(ws: WebSocket, bytes: ByteString) {
                if (isCurrent()) handleServerMessage(bytes.utf8(), ready)
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                if (!isCurrent()) return
                AppLogger.logError(TAG, "WS failure (http=${response?.code})", t)
                val kind = ConnectionFailures.classify(t, response?.code)
                if (!ready.isCompleted) lastSetupFailure = kind
                isOpen = false
                ready.complete(false)
                events.tryEmit(LiveEvent.Failed(t.message ?: "WebSocket failure", kind))
            }

            override fun onClosing(ws: WebSocket, code: Int, reason: String) {
                ws.close(1000, null)
                if (!isCurrent()) return
                AppLogger.log(TAG, "WS closing: code=$code reason=$reason")
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                if (!isCurrent()) return
                AppLogger.log(TAG, "WS closed: code=$code reason=$reason")
                if (!ready.isCompleted && code != 1000) lastSetupFailure = ConnectionFailures.classifyClose(code, reason)
                isOpen = false
                ready.complete(false)
                events.tryEmit(LiveEvent.Closed)
            }
        })

        val outcome = withTimeoutOrNull(timeoutMs) { ready.await() }
        val result = outcome ?: false
        if (outcome == null && isCurrent()) lastSetupTimedOut = true
        if (isCurrent()) isOpen = result
        if (!result) {
            AppLogger.log(TAG, "Doubao setup did not complete within ${timeoutMs}ms (failure=$lastSetupFailure, timedOut=$lastSetupTimedOut)")
        }
        return result
    }

    override fun sendAudioChunk(pcm: ByteArray) {
        val ws = webSocket ?: return
        ws.send(DoubaoProtocol.encode(DoubaoProtocol.audioAppend(nextEventId(), pcm)))
    }

    override fun sendAudioStreamEnd() = Unit

    override fun sendText(text: String) {
        val ws = webSocket ?: return
        ws.send(DoubaoProtocol.encode(DoubaoProtocol.speechText(nextEventId(), text)))
    }

    override fun sendToolResponses(responses: List<LiveFunctionResponse>) {
        if (responses.isEmpty()) return
        val ws = webSocket ?: return
        val results = responses.mapNotNull { response ->
            response.id?.takeIf { it.isNotBlank() }?.let { callId -> callId to response.response.toString() }
        }
        if (results.isEmpty()) {
            AppLogger.log(TAG, "Skipping ${responses.size} tool response(s) without a call_id")
            return
        }
        ws.send(DoubaoProtocol.encode(DoubaoProtocol.toolResult(nextEventId(), results)))
    }

    override fun setInputMuted(muted: Boolean) {
        if (!isOpen || inputMuted == muted) return
        val ws = webSocket ?: return
        inputMuted = muted
        ws.send(DoubaoProtocol.encode(DoubaoProtocol.mute(nextEventId(), muted)))
    }

    override fun close() {
        generation.incrementAndGet()
        isOpen = false
        inputMuted = false
        val ws = webSocket
        webSocket = null
        if (ws != null) {
            runCatching { ws.send(DoubaoProtocol.encode(DoubaoProtocol.close(nextEventId()))) }
            runCatching { ws.close(1000, "done") }
        }
    }

    private fun nextEventId(): String = "event_${eventCounter.incrementAndGet()}"

    private fun handleServerMessage(text: String, ready: CompletableDeferred<Boolean>) {
        when (val event = DoubaoProtocol.decode(text) ?: return) {
            is DoubaoServerEvent.SessionCreated -> {
                AppLogger.log(TAG, "session.created [setup took ${SystemClock.elapsedRealtime() - setupSentAtMs}ms]")
                ready.complete(true)
            }
            DoubaoServerEvent.SessionClosed -> {
                AppLogger.log(TAG, "session.closed")
                isOpen = false
                if (!ready.isCompleted) {
                    lastSetupFailure = FailureKind.OTHER
                    ready.complete(false)
                }
                events.tryEmit(LiveEvent.Closed)
            }
            is DoubaoServerEvent.AudioDelta -> events.tryEmit(LiveEvent.Audio(event.pcmBase64))
            DoubaoServerEvent.AudioDone, DoubaoServerEvent.InputSpeechStarted -> Unit
            is DoubaoServerEvent.InputTranscript -> if (event.text.isNotBlank()) events.tryEmit(LiveEvent.InputTranscript(event.text))
            is DoubaoServerEvent.OutputTranscript -> if (event.text.isNotEmpty()) events.tryEmit(LiveEvent.OutputTranscript(event.text))
            is DoubaoServerEvent.ToolCalls -> {
                val calls = event.calls.map { call ->
                    GeminiFunctionCall(
                        name = call.name,
                        args = DoubaoProtocol.parseArguments(call.arguments),
                        id = call.callId.takeIf { it.isNotBlank() },
                    )
                }
                if (calls.isNotEmpty()) events.tryEmit(LiveEvent.ToolCall(calls))
            }
            DoubaoServerEvent.ResponseDone -> events.tryEmit(LiveEvent.TurnComplete)
            is DoubaoServerEvent.Error -> handleServerError(event, ready)
            is DoubaoServerEvent.Other -> AppLogger.log(TAG, "Ignoring Doubao event type=${event.type}")
        }
    }

    private fun handleServerError(error: DoubaoServerEvent.Error, ready: CompletableDeferred<Boolean>) {
        AppLogger.logError(TAG, "Doubao error code=${error.code} message=${error.message}")
        val kind = when {
            error.code == 45000003 || error.code == 50700000 -> null
            error.code != null && error.code in 40000000..49999999 -> FailureKind.API_KEY_REJECTED
            else -> FailureKind.OTHER
        }
        isOpen = false
        if (kind == null) {
            if (!ready.isCompleted) {
                lastSetupFailure = FailureKind.OTHER
                ready.complete(false)
            }
            events.tryEmit(LiveEvent.Closed)
            return
        }
        if (!ready.isCompleted) {
            lastSetupFailure = kind
            ready.complete(false)
        }
        events.tryEmit(LiveEvent.Failed(error.message.ifBlank { "Doubao error ${error.code ?: "unknown"}" }, kind))
    }

    private fun offlineEndpoint(url: String): String {
        val scheme = url.substringBefore("://")
        val rest = url.substringAfter("://")
        val path = rest.substringAfter('/', "")
        return if (path.isEmpty()) "$scheme://offline.invalid" else "$scheme://offline.invalid/$path"
    }
}
