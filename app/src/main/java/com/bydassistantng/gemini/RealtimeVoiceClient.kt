package com.bydassistantng.gemini

import kotlinx.coroutines.flow.SharedFlow

/**
 * One realtime voice WebSocket session, as [LiveConversationController] needs it. Two wire protocols implement
 * this: [GeminiLiveClient] (Gemini's `BidiGenerateContent`) and [DoubaoRealtimeClient] (Doubao Seeduplex
 * `/api/v3/duplex/realtime/dialogue`). Both deliver the same [LiveEvent]s so the conversation orchestration,
 * barge-in, playback and UI are shared.
 */
interface RealtimeVoiceClient {
    val eventFlow: SharedFlow<LiveEvent>
    val isOpen: Boolean
    val lastSetupFailure: FailureKind?
    val lastSetupTimedOut: Boolean

    /** Best-effort warm-up of the connection (no-op where the protocol opens a fresh socket per session). */
    fun preconnect(baseUrl: String)

    suspend fun connectAndSetup(
        apiKey: String,
        baseUrl: String,
        model: String,
        systemInstruction: GeminiContent,
        tools: List<GeminiTool>?,
        voiceName: String?,
        timeoutMs: Long,
    ): Boolean

    /** Sends 16 kHz mono 16-bit little-endian PCM. */
    fun sendAudioChunk(pcm: ByteArray)

    /** Tells the server the current audio stream has ended (no-op where it is not part of the protocol). */
    fun sendAudioStreamEnd()

    /** Asks the assistant to speak [text] first (the greeting / text in place of speech). */
    fun sendText(text: String)

    fun sendToolResponses(responses: List<LiveFunctionResponse>)

    /** Mutes or unmutes the microphone on protocols with an explicit mute control (no-op for Gemini). */
    fun setInputMuted(muted: Boolean) {}

    fun close()
}
