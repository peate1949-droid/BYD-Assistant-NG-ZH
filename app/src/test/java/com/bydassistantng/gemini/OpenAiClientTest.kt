package com.bydassistantng.gemini

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenAiClientTest {
    private val client = OpenAiClient()

    @Test
    fun aTextReplyIsReadFromTheFirstChoice() {
        val reply = client.parseChatReply(
            """{"choices":[{"message":{"role":"assistant","content":"好的，车窗已经打开。"},"finish_reason":"stop"}]}""",
        )
        assertEquals("好的，车窗已经打开。", reply?.content)
        assertEquals(emptyList<OpenAiToolCall>(), reply?.toolCalls)
        assertNull(client.parseChatReply("""{"choices":[]}"""))
        assertNull(client.parseChatReply("""{"choices":[{"message":{"role":"assistant","content":""}}]}"""))
    }

    @Test
    fun aContentArrayIsJoinedIntoOneReply() {
        val reply = client.parseChatReply(
            """{"choices":[{"message":{"content":[{"type":"text","text":"第一句。"},{"type":"text","text":"第二句。"}]}}]}""",
        )
        assertEquals("第一句。第二句。", reply?.content)
    }

    @Test
    fun toolCallsAreParsedWithTheirIdsNamesAndArguments() {
        val reply = client.parseChatReply(
            """
            {"choices":[{"message":{"role":"assistant","content":null,"tool_calls":[
              {"id":"call_abc","type":"function","function":{"name":"window","arguments":"{\"setting\":\"driver\",\"value\":\"open\"}"}},
              {"type":"function","function":{"name":"audio","arguments":{"setting":"volume","value":"20"}}}
            ]},"finish_reason":"tool_calls"}]}
            """.trimIndent(),
        )
        assertEquals(null, reply?.content)
        assertEquals(2, reply?.toolCalls?.size)
        val first = reply!!.toolCalls[0]
        assertEquals("call_abc", first.id)
        assertEquals("window", first.name)
        assertEquals("""{"setting":"driver","value":"open"}""", first.arguments)
        val second = reply.toolCalls[1]
        assertEquals("call_1", second.id)
        assertEquals("audio", second.name)
        assertEquals("""{"setting":"volume","value":"20"}""", second.arguments)

        val assistant = reply.assistantMessage()
        assertEquals("assistant", assistant["role"]?.jsonPrimitive?.content)
        assertTrue(assistant["content"] is JsonNull)
        val calls = assistant["tool_calls"]!!.jsonArray
        assertEquals("call_abc", calls[0].jsonObject["id"]?.jsonPrimitive?.content)
        assertEquals("window", calls[0].jsonObject["function"]!!.jsonObject["name"]?.jsonPrimitive?.content)
        assertEquals(
            """{"setting":"driver","value":"open"}""",
            calls[0].jsonObject["function"]!!.jsonObject["arguments"]?.jsonPrimitive?.content,
        )
    }

    @Test
    fun blankToolArgumentsBecomeAnEmptyObject() {
        val reply = client.parseChatReply(
            """{"choices":[{"message":{"tool_calls":[{"id":"x","type":"function","function":{"name":"read_car","arguments":""}}]}}]}""",
        )
        assertEquals("{}", reply?.toolCalls?.single()?.arguments)
    }

    @Test
    fun geminiSchemasConvertToOpenAiJsonSchemaTypes() {
        val schema = GeminiSchema(
            type = "OBJECT",
            properties = mapOf(
                "setting" to GeminiSchema(type = "STRING", enum = listOf("driver", "passenger"), description = "Which seat"),
                "value" to GeminiSchema(type = "BOOLEAN"),
            ),
            required = listOf("setting"),
        )
        val converted = client.schemaToJson(schema)
        assertEquals("object", converted["type"]?.jsonPrimitive?.content)
        assertEquals(JsonArray(listOf(JsonPrimitive("setting"))), converted["required"])
        val properties = converted["properties"]!!.jsonObject
        val setting = properties["setting"]!!.jsonObject
        assertEquals("string", setting["type"]?.jsonPrimitive?.content)
        assertEquals("Which seat", setting["description"]?.jsonPrimitive?.content)
        assertEquals(listOf("driver", "passenger"), (setting["enum"] as JsonArray).map { it.jsonPrimitive.content })
        assertEquals("boolean", properties["value"]!!.jsonObject["type"]?.jsonPrimitive?.content)
    }

    @Test
    fun httpErrorsMapToTheSameFailureKindsAsTheGeminiClient() {
        assertEquals(GeminiError.INVALID_API_KEY, client.errorForHttpCode(401, null))
        assertEquals(GeminiError.PERMISSION_DENIED, client.errorForHttpCode(403, null))
        assertEquals(GeminiError.INVALID_API_KEY, client.errorForHttpCode(400, """{"error":{"code":"invalid_api_key"}}"""))
        assertEquals(GeminiError.RATE_LIMITED, client.errorForHttpCode(429, null))
        assertEquals(GeminiError.PROVIDER_ERROR, client.errorForHttpCode(400, """{"error":{"message":"model not found"}}"""))
        assertNull(client.parseChatReply("not json at all"))
    }
}
