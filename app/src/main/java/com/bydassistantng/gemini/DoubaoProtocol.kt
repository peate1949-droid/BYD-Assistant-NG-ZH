package com.bydassistantng.gemini

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okio.ByteString.Companion.toByteString

/** Events of Doubao's full-duplex realtime dialogue protocol (`/api/v3/duplex/realtime/dialogue`). */
internal sealed interface DoubaoServerEvent {
    data class SessionCreated(val dialogId: String?) : DoubaoServerEvent
    data object SessionClosed : DoubaoServerEvent
    data class AudioDelta(val pcmBase64: String) : DoubaoServerEvent
    data object AudioDone : DoubaoServerEvent
    data object InputSpeechStarted : DoubaoServerEvent
    data class InputTranscript(val text: String) : DoubaoServerEvent
    data class OutputTranscript(val text: String) : DoubaoServerEvent
    data class ToolCalls(val calls: List<DoubaoFunctionCall>) : DoubaoServerEvent
    data object ResponseDone : DoubaoServerEvent
    data class Error(val code: Int?, val message: String) : DoubaoServerEvent
    data class Other(val type: String) : DoubaoServerEvent
}

/** One tool call from `response.function_call_arguments.done` (`items[]`). */
internal data class DoubaoFunctionCall(val callId: String, val name: String, val arguments: String)

/** Pure JSON protocol codec for Doubao Seeduplex realtime voice, kept separate from the WebSocket transport. */
internal object DoubaoProtocol {
    private const val INPUT_SAMPLE_RATE = 16_000
    private const val OUTPUT_SAMPLE_RATE = 24_000
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    fun sessionCreate(
        eventId: String,
        model: String,
        instructions: String,
        voice: String,
        tools: List<GeminiTool>? = null,
    ): JsonObject {
        val declarations = tools.orEmpty().flatMap { it.functionDeclarations.orEmpty() }
        return buildJsonObject {
            put("type", "session.create")
            put("event_id", eventId)
            put(
                "session",
                buildJsonObject {
                    put("model", model.ifBlank { ApiEndpoint.DEFAULT_DOUBAO_MODEL })
                    put("instructions", instructions)
                    put(
                        "audio",
                        buildJsonObject {
                            put(
                                "input",
                                buildJsonObject {
                                    put(
                                        "format",
                                        buildJsonObject {
                                            // Official schema uses "type"; the legacy "format"/bits/channel fields are kept too.
                                            put("type", "pcm")
                                            put("format", "pcm")
                                            put("rate", INPUT_SAMPLE_RATE)
                                            put("bits", 16)
                                            put("channel", 1)
                                        },
                                    )
                                },
                            )
                            put(
                                "output",
                                buildJsonObject {
                                    put(
                                        "format",
                                        buildJsonObject {
                                            put("type", "pcm_s16le")
                                            put("format", "pcm_s16le")
                                            put("rate", OUTPUT_SAMPLE_RATE)
                                            put("bits", 16)
                                            put("channel", 1)
                                        },
                                    )
                                    put("voice", voice.ifBlank { ApiEndpoint.DEFAULT_DOUBAO_VOICE })
                                },
                            )
                        },
                    )
                    if (declarations.isNotEmpty()) {
                        put("tools", JsonArray(declarations.map { declaration ->
                            buildJsonObject {
                                put("type", "function")
                                put("name", declaration.name)
                                put("description", declaration.description)
                                put(
                                    "parameters",
                                    declaration.parameters?.toJsonSchema() ?: buildJsonObject {
                                        put("type", "object")
                                        put("properties", JsonObject(emptyMap()))
                                    },
                                )
                            }
                        }))
                    }
                },
            )
            // Must be top-level for the service to return raw 24 kHz PCM instead of OGG.
            put(
                "extension",
                buildJsonObject {
                    put("asr", JsonObject(emptyMap()))
                    put(
                        "tts",
                        buildJsonObject {
                            put(
                                "audio_config",
                                buildJsonObject {
                                    put("format", "pcm")
                                    put("sample_rate", OUTPUT_SAMPLE_RATE)
                                    put("bit_depth", 16)
                                    put("channel", 1)
                                },
                            )
                        },
                    )
                    put("dialog", JsonObject(emptyMap()))
                },
            )
        }
    }

    fun audioAppend(eventId: String, pcm: ByteArray): JsonObject = buildJsonObject {
        put("type", "input_audio_buffer.append")
        put("event_id", eventId)
        put("audio", pcm.toByteString().base64())
    }

    fun speechText(eventId: String, text: String): JsonObject = buildJsonObject {
        put("type", "speech_text_buffer.commit")
        put("event_id", eventId)
        put("text", text)
    }

    /**
     * Sends Function Calling results back as `conversation.item.create` (`role: tool`), matching each result to
     * the downstream call by `call_id`. [results] is `call_id` to the tool result text.
     */
    fun toolResult(eventId: String, results: List<Pair<String, String>>): JsonObject = buildJsonObject {
        put("type", "conversation.item.create")
        put("event_id", eventId)
        put(
            "items",
            JsonArray(
                results.map { (callId, text) ->
                    buildJsonObject {
                        put("call_id", callId)
                        put("role", "tool")
                        put(
                            "content",
                            JsonArray(
                                listOf(
                                    buildJsonObject {
                                        put("type", "input_text")
                                        put("text", text)
                                    },
                                ),
                            ),
                        )
                    }
                },
            ),
        )
    }

    fun parseArguments(raw: String): JsonObject =
        runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: JsonObject(emptyMap())

    fun mute(eventId: String, muted: Boolean): JsonObject = buildJsonObject {
        put("type", if (muted) "input_audio_mute.commit" else "input_audio_unmute.commit")
        put("event_id", eventId)
    }

    fun close(eventId: String): JsonObject = buildJsonObject {
        put("type", "session.close")
        put("event_id", eventId)
    }

    fun decode(text: String): DoubaoServerEvent? {
        val obj = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        val type = obj.string("type") ?: return null
        return when (type) {
            "session.created" -> DoubaoServerEvent.SessionCreated((obj["session"] as? JsonObject)?.string("id"))
            "session.closed" -> DoubaoServerEvent.SessionClosed
            "response.output_audio.delta" -> {
                val delta = obj.string("delta")
                if (delta.isNullOrEmpty()) DoubaoServerEvent.Other(type) else DoubaoServerEvent.AudioDelta(delta)
            }
            "response.output_audio.done" -> DoubaoServerEvent.AudioDone
            "conversation.item.input_audio_transcription.started" -> DoubaoServerEvent.InputSpeechStarted
            "conversation.item.input_audio_transcription.completed" ->
                DoubaoServerEvent.InputTranscript(firstString(obj, "transcript", "text", "delta").orEmpty())
            "response.output_audio_transcript.delta", "response.audio_transcript.delta", "response.output_text.delta" ->
                DoubaoServerEvent.OutputTranscript(firstString(obj, "delta", "text", "transcript").orEmpty())
            "response.function_call_arguments.done" -> {
                val calls = (obj["items"] as? JsonArray).orEmpty().mapNotNull { element ->
                    val item = element as? JsonObject ?: return@mapNotNull null
                    val callId = item.string("call_id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val name = item.string("name")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val arguments = when (val raw = item["arguments"]) {
                        is JsonPrimitive -> raw.contentOrNull.orEmpty()
                        is JsonObject -> raw.toString()
                        else -> ""
                    }.ifBlank { "{}" }
                    DoubaoFunctionCall(callId, name, arguments)
                }
                DoubaoServerEvent.ToolCalls(calls)
            }
            "response.done" -> DoubaoServerEvent.ResponseDone
            "error" -> {
                val error = obj["error"] as? JsonObject ?: obj
                DoubaoServerEvent.Error(error.string("code")?.toIntOrNull(), error.string("message").orEmpty())
            }
            else -> DoubaoServerEvent.Other(type)
        }
    }

    fun encode(obj: JsonObject): String = json.encodeToString(JsonObject.serializer(), obj)

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun firstString(obj: JsonObject, vararg keys: String): String? =
        keys.firstNotNullOfOrNull { key -> obj.string(key)?.takeIf { it.isNotEmpty() } }
}
