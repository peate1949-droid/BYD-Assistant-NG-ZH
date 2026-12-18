package com.bydassistantng.gemini

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ApiEndpointTest {
    private val gemini = ApiEndpoint.DEFAULT_GEMINI_BASE_URL
    private val openAi = ApiEndpoint.DEFAULT_OPENAI_BASE_URL

    @Test
    fun theDefaultEndpointsAreGoogleGeminiV1BetaAndOpenAiV1() {
        val doubao = ApiEndpoint.DEFAULT_DOUBAO_ENDPOINT
        assertEquals("https://generativelanguage.googleapis.com/v1beta", gemini)
        assertEquals("https://api.openai.com/v1", openAi)
        assertEquals("wss://openspeech.bytedance.com/api/v3/duplex/realtime/dialogue", doubao)
        assertEquals(gemini, ApiEndpoint.normalizeBaseUrl(ApiFormat.GEMINI, gemini))
        assertEquals(gemini, ApiEndpoint.normalizeBaseUrl(ApiFormat.GEMINI, "$gemini/"))
        assertEquals(gemini, ApiEndpoint.normalizeBaseUrl(ApiFormat.GEMINI, "https://generativelanguage.googleapis.com"))
        assertEquals(gemini, ApiEndpoint.normalizeBaseUrl(ApiFormat.GEMINI, "generativelanguage.googleapis.com"))
        assertEquals(openAi, ApiEndpoint.normalizeBaseUrl(ApiFormat.OPENAI, openAi))
        assertEquals(openAi, ApiEndpoint.normalizeBaseUrl(ApiFormat.OPENAI, "https://api.openai.com"))
        assertEquals(openAi, ApiEndpoint.normalizeBaseUrl(ApiFormat.OPENAI, "api.openai.com"))
        assertEquals(doubao, ApiEndpoint.normalizeBaseUrl(ApiFormat.DOUBAO, doubao))
        assertEquals(doubao, ApiEndpoint.normalizeBaseUrl(ApiFormat.DOUBAO, "openspeech.bytedance.com"))
        assertEquals("wss://proxy.example.com/ws", ApiEndpoint.normalizeBaseUrl(ApiFormat.DOUBAO, "wss://proxy.example.com/ws"))
        assertEquals("ws://192.168.1.20:8080/api/v3/duplex/realtime/dialogue", ApiEndpoint.normalizeBaseUrl(ApiFormat.DOUBAO, "ws://192.168.1.20:8080"))
        assertEquals(doubao, ApiEndpoint.doubaoDialogueUrl(null))
    }

    @Test
    fun pastedEndpointUrlsAndTrailingSlashesAreAccepted() {
        assertEquals(gemini, ApiEndpoint.normalizeBaseUrl(ApiFormat.GEMINI, "$gemini/models"))
        assertEquals(gemini, ApiEndpoint.normalizeBaseUrl(ApiFormat.GEMINI, "$gemini/models/"))
        assertEquals(gemini, ApiEndpoint.normalizeBaseUrl(ApiFormat.GEMINI, "$gemini/models/gemini-3.6-flash:generateContent"))
        assertEquals("https://proxy.example.com/gemini/v1beta", ApiEndpoint.normalizeBaseUrl(ApiFormat.GEMINI, "https://proxy.example.com/gemini/"))
        assertEquals("https://proxy.example.com/gemini/v1beta", ApiEndpoint.normalizeBaseUrl(ApiFormat.GEMINI, "https://proxy.example.com/gemini"))
        assertEquals("http://192.168.1.20:8080/v1beta", ApiEndpoint.normalizeBaseUrl(ApiFormat.GEMINI, "http://192.168.1.20:8080"))
        assertEquals("https://proxy.example.com/v1beta", ApiEndpoint.normalizeBaseUrl(ApiFormat.GEMINI, "https://proxy.example.com/v1beta?x=1#frag"))

        assertEquals(openAi, ApiEndpoint.normalizeBaseUrl(ApiFormat.OPENAI, "https://api.openai.com/v1/chat/completions"))
        assertEquals(openAi, ApiEndpoint.normalizeBaseUrl(ApiFormat.OPENAI, "https://api.openai.com/v1/audio/speech"))
        assertEquals("https://api.deepseek.com/v1", ApiEndpoint.normalizeBaseUrl(ApiFormat.OPENAI, "https://api.deepseek.com"))
        assertEquals("https://dashscope.aliyuncs.com/compatible-mode/v1", ApiEndpoint.normalizeBaseUrl(ApiFormat.OPENAI, "https://dashscope.aliyuncs.com/compatible-mode/v1"))
        assertEquals("https://generativelanguage.googleapis.com/v1beta/openai", ApiEndpoint.normalizeBaseUrl(ApiFormat.OPENAI, "https://generativelanguage.googleapis.com/v1beta/openai/"))
        assertEquals("http://192.168.1.20:8080/v1", ApiEndpoint.normalizeBaseUrl(ApiFormat.OPENAI, "http://192.168.1.20:8080/v1?x=1#frag"))
    }

    @Test
    fun invalidAddressesAreRejected() {
        for (format in ApiFormat.entries) {
            for (input in listOf("", "   ", "ftp://example.com", "https://", "http://exa mple.com", "not a url")) {
                assertNull("$format $input", ApiEndpoint.normalizeBaseUrl(format, input))
            }
            assertEquals(ApiEndpoint.defaultBaseUrl(format), ApiEndpoint.baseUrlOr(format, null))
            assertEquals(ApiEndpoint.defaultBaseUrl(format), ApiEndpoint.baseUrlOr(format, "ftp://example.com"))
        }
    }

    @Test
    fun geminiRestAndLiveUrlsFollowTheConfiguredBase() {
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.6-flash:generateContent",
            ApiEndpoint.generateContentUrl(gemini, "gemini-3.6-flash"),
        )
        assertEquals(
            "https://proxy.example.com/gemini/v1beta/models/gemini-3.6-flash:generateContent",
            ApiEndpoint.generateContentUrl("https://proxy.example.com/gemini", "gemini-3.6-flash"),
        )
        assertEquals(
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent",
            ApiEndpoint.webSocketUrl(gemini),
        )
        assertEquals(
            "wss://proxy.example.com/gemini/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent",
            ApiEndpoint.webSocketUrl("https://proxy.example.com/gemini/v1beta"),
        )
        assertEquals(
            "ws://192.168.1.20:8080/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent",
            ApiEndpoint.webSocketUrl("http://192.168.1.20:8080"),
        )
        assertEquals("https://proxy.example.com/", ApiEndpoint.preconnectUrl("https://proxy.example.com/gemini/v1beta"))
    }

    @Test
    fun openAiEndpointsFollowTheConfiguredBase() {
        assertEquals("$openAi/chat/completions", ApiEndpoint.chatCompletionsUrl(openAi))
        assertEquals("$openAi/audio/transcriptions", ApiEndpoint.transcriptionsUrl(openAi))
        assertEquals("$openAi/audio/speech", ApiEndpoint.speechUrl(openAi))
        assertEquals(
            "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions",
            ApiEndpoint.chatCompletionsUrl("https://dashscope.aliyuncs.com/compatible-mode/v1"),
        )
        assertEquals(
            "http://192.168.1.20:8080/v1/audio/speech",
            ApiEndpoint.speechUrl("http://192.168.1.20:8080"),
        )
    }
}
