package com.bydassistantng.gemini

import android.os.SystemClock
import com.bydassistantng.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "OpenAiClient"
private val JSON_MEDIA_TYPE = "application/json".toMediaTypeOrNull()

sealed interface OpenAiResult<out T> {
    data class Success<T>(val value: T) : OpenAiResult<T>
    data class Failure(val error: GeminiError, val detail: String? = null) : OpenAiResult<Nothing> {
        /** The human-readable `error.message` from an OpenAI-style JSON error body, if it parses. */
        val serverMessage: String?
            get() = detail?.let {
                runCatching {
                    Json.parseToJsonElement(it).jsonObject["error"]?.jsonObject?.get("message")?.let { m -> (m as? JsonPrimitive)?.contentOrNull }
                }.getOrNull()
            }
    }
}

data class OpenAiToolCall(val id: String, val name: String, val arguments: String)

data class OpenAiChatReply(val content: String?, val toolCalls: List<OpenAiToolCall>) {
    /** The assistant turn to append to the history before the tool results. */
    fun assistantMessage(): JsonObject = buildJsonObject {
        put("role", "assistant")
        put("content", content?.let { JsonPrimitive(it) } ?: JsonNull)
        put(
            "tool_calls",
            JsonArray(
                toolCalls.map { call ->
                    buildJsonObject {
                        put("id", call.id)
                        put("type", "function")
                        put(
                            "function",
                            buildJsonObject {
                                put("name", call.name)
                                put("arguments", call.arguments)
                            },
                        )
                    }
                },
            ),
        )
    }
}

/**
 * Plain-OkHttp client for an OpenAI-compatible API: `/audio/transcriptions` for the recorded voice,
 * `/chat/completions` for the reply and function calls, and `/audio/speech` for the spoken answer.
 * The wire shapes are the standard OpenAI ones (bearer auth, `tools`/`tool_calls`, multipart upload), so any
 * OpenAI-compatible server or relay can be used without the Gemini protocol.
 */
@Singleton
class OpenAiClient @Inject constructor() {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val longHttpClient = httpClient.newBuilder()
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    suspend fun transcribe(apiKey: String, baseUrl: String, audioFile: File, mimeType: String): OpenAiResult<String> =
        withContext(Dispatchers.IO) {
            val body = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("model", ApiEndpoint.OPENAI_TRANSCRIPTION_MODEL)
                .addFormDataPart("file", audioFile.name, audioFile.asRequestBody(mimeType.toMediaTypeOrNull()))
                .build()
            val request = Request.Builder()
                .url(ApiEndpoint.transcriptionsUrl(baseUrl))
                .addHeader("Authorization", "Bearer $apiKey")
                .post(body)
                .build()
            val startMs = SystemClock.elapsedRealtime()
            AppLogger.log(TAG, "-> POST /audio/transcriptions (${audioFile.length()} bytes, model=${ApiEndpoint.OPENAI_TRANSCRIPTION_MODEL})")
            try {
                longHttpClient.newCall(request).execute().use { response ->
                    val elapsedMs = SystemClock.elapsedRealtime() - startMs
                    val responseBody = response.body?.string()
                    if (!response.isSuccessful) {
                        AppLogger.logError(TAG, "<- HTTP ${response.code} after ${elapsedMs}ms — $responseBody")
                        return@withContext OpenAiResult.Failure(errorForHttpCode(response.code, responseBody), responseBody)
                    }
                    val text = runCatching {
                        json.parseToJsonElement(responseBody.orEmpty()).jsonObject["text"]?.let { (it as? JsonPrimitive)?.contentOrNull }
                    }.getOrNull()?.trim()
                    if (text.isNullOrBlank()) {
                        AppLogger.logError(TAG, "<- HTTP ${response.code} after ${elapsedMs}ms but no transcript was returned")
                        return@withContext OpenAiResult.Failure(GeminiError.EMPTY_RESPONSE, responseBody)
                    }
                    AppLogger.log(TAG, "<- HTTP ${response.code} after ${elapsedMs}ms (${text.length} chars transcript)")
                    OpenAiResult.Success(text)
                }
            } catch (e: IOException) {
                AppLogger.logError(TAG, "Network error after ${SystemClock.elapsedRealtime() - startMs}ms", e)
                OpenAiResult.Failure(GeminiError.NETWORK_ERROR, e.message)
            } catch (e: Exception) {
                AppLogger.logError(TAG, "Transcription parsing error after ${SystemClock.elapsedRealtime() - startMs}ms", e)
                OpenAiResult.Failure(GeminiError.PROVIDER_ERROR, e.message)
            }
        }

    suspend fun chatCompletion(
        apiKey: String,
        baseUrl: String,
        model: String,
        messages: List<JsonObject>,
        tools: List<GeminiTool>?,
    ): OpenAiResult<OpenAiChatReply> = withContext(Dispatchers.IO) {
        val declarations = tools.orEmpty().flatMap { it.functionDeclarations.orEmpty() }
        val requestJson = buildJsonObject {
            put("model", model)
            put("messages", JsonArray(messages))
            if (declarations.isNotEmpty()) {
                put(
                    "tools",
                    JsonArray(
                        declarations.map { declaration ->
                            buildJsonObject {
                                put("type", "function")
                                put(
                                    "function",
                                    buildJsonObject {
                                        put("name", declaration.name)
                                        put("description", declaration.description)
                                        declaration.parameters?.let { put("parameters", schemaToJson(it)) }
                                    },
                                )
                            }
                        },
                    ),
                )
                put("tool_choice", "auto")
            }
        }
        val request = Request.Builder()
            .url(ApiEndpoint.chatCompletionsUrl(baseUrl))
            .addHeader("Authorization", "Bearer $apiKey")
            .post(json.encodeToString(JsonObject.serializer(), requestJson).toRequestBody(JSON_MEDIA_TYPE))
            .build()
        val startMs = SystemClock.elapsedRealtime()
        AppLogger.log(TAG, "-> POST /chat/completions (model=$model, ${messages.size} messages, ${declarations.size} tools)")
        try {
            longHttpClient.newCall(request).execute().use { response ->
                val elapsedMs = SystemClock.elapsedRealtime() - startMs
                val responseBody = response.body?.string()
                if (!response.isSuccessful) {
                    AppLogger.logError(TAG, "<- HTTP ${response.code} after ${elapsedMs}ms — $responseBody")
                    return@withContext OpenAiResult.Failure(errorForHttpCode(response.code, responseBody), responseBody)
                }
                if (responseBody.isNullOrBlank()) {
                    AppLogger.logError(TAG, "<- HTTP ${response.code} after ${elapsedMs}ms but response body was empty")
                    return@withContext OpenAiResult.Failure(GeminiError.EMPTY_RESPONSE)
                }
                AppLogger.log(TAG, "<- HTTP ${response.code} after ${elapsedMs}ms (${responseBody.length} chars response)")
                val parsed = parseChatReply(responseBody)
                    ?: return@withContext OpenAiResult.Failure(GeminiError.EMPTY_RESPONSE, responseBody)
                OpenAiResult.Success(parsed)
            }
        } catch (e: IOException) {
            AppLogger.logError(TAG, "Network error after ${SystemClock.elapsedRealtime() - startMs}ms", e)
            OpenAiResult.Failure(GeminiError.NETWORK_ERROR, e.message)
        } catch (e: Exception) {
            AppLogger.logError(TAG, "Request/response parsing error after ${SystemClock.elapsedRealtime() - startMs}ms", e)
            OpenAiResult.Failure(GeminiError.PROVIDER_ERROR, e.message)
        }
    }

    suspend fun speech(apiKey: String, baseUrl: String, text: String): OpenAiResult<ByteArray> = withContext(Dispatchers.IO) {
        val requestJson = buildJsonObject {
            put("model", ApiEndpoint.OPENAI_TTS_MODEL)
            put("voice", ApiEndpoint.OPENAI_TTS_VOICE)
            put("input", text)
            put("response_format", "pcm")
        }
        val request = Request.Builder()
            .url(ApiEndpoint.speechUrl(baseUrl))
            .addHeader("Authorization", "Bearer $apiKey")
            .post(json.encodeToString(JsonObject.serializer(), requestJson).toRequestBody(JSON_MEDIA_TYPE))
            .build()
        val startMs = SystemClock.elapsedRealtime()
        AppLogger.log(TAG, "-> POST /audio/speech (${text.length} chars, model=${ApiEndpoint.OPENAI_TTS_MODEL})")
        try {
            longHttpClient.newCall(request).execute().use { response ->
                val elapsedMs = SystemClock.elapsedRealtime() - startMs
                if (!response.isSuccessful) {
                    val errorBody = response.body?.string()
                    AppLogger.logError(TAG, "<- HTTP ${response.code} after ${elapsedMs}ms — $errorBody")
                    return@withContext OpenAiResult.Failure(errorForHttpCode(response.code, errorBody), errorBody)
                }
                val contentType = response.header("Content-Type").orEmpty().lowercase()
                if (contentType.contains("mpeg") || contentType.contains("mp3") || contentType.contains("ogg") ||
                    contentType.contains("aac") || contentType.contains("flac")
                ) {
                    AppLogger.logError(TAG, "Speech came back as $contentType instead of raw PCM")
                    return@withContext OpenAiResult.Failure(GeminiError.PROVIDER_ERROR, "response_format pcm was not honoured ($contentType)")
                }
                val bytes = response.body?.bytes()
                if (bytes == null || bytes.isEmpty()) {
                    AppLogger.logError(TAG, "<- HTTP ${response.code} after ${elapsedMs}ms but no audio was returned")
                    return@withContext OpenAiResult.Failure(GeminiError.EMPTY_RESPONSE)
                }
                AppLogger.log(TAG, "<- HTTP ${response.code} after ${elapsedMs}ms (${bytes.size} bytes PCM)")
                OpenAiResult.Success(bytes)
            }
        } catch (e: IOException) {
            AppLogger.logError(TAG, "Network error after ${SystemClock.elapsedRealtime() - startMs}ms", e)
            OpenAiResult.Failure(GeminiError.NETWORK_ERROR, e.message)
        } catch (e: Exception) {
            AppLogger.logError(TAG, "Speech request error after ${SystemClock.elapsedRealtime() - startMs}ms", e)
            OpenAiResult.Failure(GeminiError.PROVIDER_ERROR, e.message)
        }
    }

    internal fun parseChatReply(body: String): OpenAiChatReply? {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        val choice = (root["choices"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val message = choice["message"] as? JsonObject ?: return null
        val content = parseContent(message["content"])
        val toolCalls = (message["tool_calls"] as? JsonArray).orEmpty().mapIndexedNotNull { index, element ->
            val call = element as? JsonObject ?: return@mapIndexedNotNull null
            val function = call["function"] as? JsonObject ?: return@mapIndexedNotNull null
            val name = (function["name"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapIndexedNotNull null
            val arguments = when (val raw = function["arguments"]) {
                is JsonPrimitive -> raw.contentOrNull.orEmpty()
                is JsonObject -> raw.toString()
                else -> ""
            }.ifBlank { "{}" }
            val id = (call["id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: "call_$index"
            OpenAiToolCall(id, name, arguments)
        }
        if (content.isNullOrBlank() && toolCalls.isEmpty()) return null
        return OpenAiChatReply(content?.takeIf { it.isNotBlank() }, toolCalls)
    }

    private fun parseContent(element: JsonElement?): String? = when (element) {
        null, is JsonNull -> null
        is JsonPrimitive -> element.contentOrNull
        is JsonArray -> element.mapNotNull { part ->
            val obj = part as? JsonObject ?: return@mapNotNull null
            (obj["text"] as? JsonPrimitive)?.contentOrNull
        }.joinToString("").takeIf { it.isNotEmpty() }
        else -> null
    }

    internal fun schemaToJson(schema: GeminiSchema): JsonObject = schema.toJsonSchema()

    internal fun errorForHttpCode(code: Int, body: String?): GeminiError = when {
        code == 401 -> GeminiError.INVALID_API_KEY
        code == 403 -> GeminiError.PERMISSION_DENIED
        code == 400 && body != null && body.contains("api_key", ignoreCase = true) &&
            (body.contains("invalid", ignoreCase = true) || body.contains("incorrect", ignoreCase = true)) -> GeminiError.INVALID_API_KEY
        code == 429 -> GeminiError.RATE_LIMITED
        else -> GeminiError.PROVIDER_ERROR
    }
}
