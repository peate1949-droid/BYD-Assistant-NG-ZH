package com.bydassistantng.gemini

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** The wire format the user's API request address speaks. */
enum class ApiFormat(val key: String) {
    GEMINI("gemini"),
    OPENAI("openai"),
    DOUBAO("doubao");

    companion object {
        fun from(key: String?): ApiFormat = entries.find { it.key == key } ?: GEMINI
    }
}

/**
 * Where the API lives: the request address the user enters in Settings, plus the API key that goes with it.
 * Two wire formats are supported:
 *
 *  - [ApiFormat.GEMINI]: Google's `v1beta` REST and Live WebSocket protocol, defaulting to
 *    `https://generativelanguage.googleapis.com/v1beta`.
 *  - [ApiFormat.OPENAI]: the OpenAI Chat Completions protocol (`/chat/completions`, `/audio/transcriptions`,
 *    `/audio/speech`), defaulting to `https://api.openai.com/v1`.
 *
 * Input is forgiving: a trailing slash, a pasted endpoint path (`/models`, `/chat/completions`, ...), a missing scheme
 * or a missing default version segment are accepted.
 */
object ApiEndpoint {
    const val DEFAULT_GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
    const val DEFAULT_OPENAI_BASE_URL = "https://api.openai.com/v1"
    const val DEFAULT_OPENAI_MODEL = "gpt-4o-mini"
    const val DEFAULT_DOUBAO_ENDPOINT = "wss://openspeech.bytedance.com/api/v3/duplex/realtime/dialogue"
    const val DEFAULT_DOUBAO_MODEL = "1.2.6.1"
    const val DEFAULT_DOUBAO_VOICE = "zh_female_vv_jupiter_bigtts"
    const val OPENAI_TRANSCRIPTION_MODEL = "whisper-1"
    const val OPENAI_TTS_MODEL = "tts-1"
    const val OPENAI_TTS_VOICE = "alloy"

    private const val LIVE_SERVICE_PATH = "/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
    private const val DOUBAO_DEFAULT_PATH = "/api/v3/duplex/realtime/dialogue"
    private val VERSION_SEGMENT = Regex("""v\d+[A-Za-z0-9]*""")
    private val OPENAI_ENDPOINT_PATHS = listOf("/chat/completions", "/audio/transcriptions", "/audio/speech", "/models")
    private val WEBSOCKET_AUTHORITY = Regex("""^[A-Za-z0-9.\-]+(?::\d+)?$|^\[[0-9A-Fa-f:]+\](?::\d+)?$""")

    fun defaultBaseUrl(format: ApiFormat): String = when (format) {
        ApiFormat.GEMINI -> DEFAULT_GEMINI_BASE_URL
        ApiFormat.OPENAI -> DEFAULT_OPENAI_BASE_URL
        ApiFormat.DOUBAO -> DEFAULT_DOUBAO_ENDPOINT
    }

    /** The model name a format uses when the user has not typed another (empty for Gemini, whose models are fixed). */
    fun defaultModel(format: ApiFormat): String = when (format) {
        ApiFormat.GEMINI -> ""
        ApiFormat.OPENAI -> DEFAULT_OPENAI_MODEL
        ApiFormat.DOUBAO -> DEFAULT_DOUBAO_MODEL
    }

    /** The canonical base URL / endpoint for [format], or null when [input] is not a valid address. */
    fun normalizeBaseUrl(format: ApiFormat, input: String): String? {
        if (format == ApiFormat.DOUBAO) return normalizeDoubaoEndpoint(input)
        var raw = input.trim()
        if (raw.isEmpty()) return null
        if (!raw.contains("://")) raw = "https://$raw"
        val parsed = raw.toHttpUrlOrNull() ?: return null
        if (parsed.scheme != "http" && parsed.scheme != "https") return null
        if (parsed.host.isBlank()) return null

        var path = parsed.encodedPath.trimEnd('/')
        when (format) {
            ApiFormat.GEMINI -> {
                // A user may paste the `models` list or a full model URL from the API docs; keep only the base before `models`.
                if (path.contains("/models/")) path = path.substringBefore("/models/")
                if (path.endsWith("/models")) path = path.removeSuffix("/models")
                if (path.isEmpty()) {
                    path = "/v1beta"
                } else if (!VERSION_SEGMENT.matches(path.substringAfterLast('/'))) {
                    path = "$path/v1beta"
                }
            }
            ApiFormat.OPENAI -> {
                // A pasted full endpoint keeps only the base before it.
                for (endpoint in OPENAI_ENDPOINT_PATHS) {
                    val at = path.indexOf(endpoint)
                    if (at >= 0) {
                        path = path.substring(0, at)
                        break
                    }
                }
                if (path.isEmpty()) path = "/v1"
            }
            ApiFormat.DOUBAO -> Unit // handled above (ws/wss endpoint, not an HTTP URL)
        }
        return parsed.newBuilder().encodedPath(path).query(null).fragment(null).build().toString().trimEnd('/')
    }

    /** The canonical base URL for [format], falling back to that format's default when the stored value is invalid. */
    fun baseUrlOr(format: ApiFormat, input: String?): String = input?.let { normalizeBaseUrl(format, it) } ?: defaultBaseUrl(format)

    /** Doubao full-duplex realtime WebSocket endpoint (full URL, not a REST base). */
    fun doubaoDialogueUrl(baseUrl: String?): String = baseUrlOr(ApiFormat.DOUBAO, baseUrl)

    private fun normalizeDoubaoEndpoint(input: String): String? {
        var raw = input.trim()
        if (raw.isEmpty()) return null
        if (!raw.contains("://")) raw = "wss://$raw"
        val scheme = raw.substringBefore("://").lowercase()
        if (scheme != "wss" && scheme != "ws") return null
        val rest = raw.substringAfter("://")
        val authority = rest.substringBefore('/').substringBefore('?').substringBefore('#')
        if (authority.isBlank() || !WEBSOCKET_AUTHORITY.matches(authority)) return null
        val path = rest.substringAfter('/', "").substringBefore('?').substringBefore('#').trimEnd('/')
        val normalizedPath = if (path.isEmpty()) DOUBAO_DEFAULT_PATH.trimStart('/') else path
        return "$scheme://$authority/$normalizedPath"
    }

    // ── Gemini protocol ─────────────────────────────────────────────────────────────────────────

    /** The classic `generateContent` request URL for [model]. */
    fun generateContentUrl(baseUrl: String, model: String): String =
        "${baseUrlOr(ApiFormat.GEMINI, baseUrl)}/models/$model:generateContent"

    /** The Live `BidiGenerateContent` WebSocket URL derived from the REST base. */
    fun webSocketUrl(baseUrl: String?): String {
        val base = baseUrlOr(ApiFormat.GEMINI, baseUrl).toHttpUrl()
        val prefix = base.encodedPath.trimEnd('/').removeSuffix("/v1beta").trimEnd('/')
        val wsPath = "$prefix$LIVE_SERVICE_PATH"
        val httpUrl = base.newBuilder().encodedPath(wsPath).query(null).fragment(null).build().toString()
        return if (base.isHttps) httpUrl.replaceFirst("https://", "wss://") else httpUrl.replaceFirst("http://", "ws://")
    }

    /** The host's root URL, used for the pre-connection before a Live session. */
    fun preconnectUrl(baseUrl: String?): String =
        baseUrlOr(ApiFormat.GEMINI, baseUrl).toHttpUrl().newBuilder().encodedPath("/").query(null).fragment(null).build().toString()

    // ── OpenAI protocol ─────────────────────────────────────────────────────────────────────────

    fun chatCompletionsUrl(baseUrl: String): String = "${baseUrlOr(ApiFormat.OPENAI, baseUrl)}/chat/completions"

    fun transcriptionsUrl(baseUrl: String): String = "${baseUrlOr(ApiFormat.OPENAI, baseUrl)}/audio/transcriptions"

    fun speechUrl(baseUrl: String): String = "${baseUrlOr(ApiFormat.OPENAI, baseUrl)}/audio/speech"
}
