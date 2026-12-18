package com.bydassistantng.gemini

import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DoubaoProtocolTest {
    @Test
    fun sessionCreateCarriesModelInstructionsPcmFormatsVoiceAndTopLevelExtension() {
        val event = DoubaoProtocol.sessionCreate(
            eventId = "event_1",
            model = "1.2.6.1",
            instructions = "你是张伟",
            voice = "zh_female_vv_jupiter_bigtts",
        )
        assertEquals("session.create", event["type"]?.jsonPrimitive?.content)
        assertEquals("event_1", event["event_id"]?.jsonPrimitive?.content)
        val session = event["session"]!!.jsonObject
        assertEquals("1.2.6.1", session["model"]?.jsonPrimitive?.content)
        assertEquals("你是张伟", session["instructions"]?.jsonPrimitive?.content)
        assertNull(session["id"])
        val audio = session["audio"]!!.jsonObject
        val inputFormat = audio["input"]!!.jsonObject["format"]!!.jsonObject
        assertEquals("pcm", inputFormat["type"]?.jsonPrimitive?.content)
        assertEquals("pcm", inputFormat["format"]?.jsonPrimitive?.content)
        assertEquals("16000", inputFormat["rate"]?.jsonPrimitive?.content)
        assertEquals("16", inputFormat["bits"]?.jsonPrimitive?.content)
        assertEquals("1", inputFormat["channel"]?.jsonPrimitive?.content)
        val output = audio["output"]!!.jsonObject
        val outputFormat = output["format"]!!.jsonObject
        assertEquals("pcm_s16le", outputFormat["type"]?.jsonPrimitive?.content)
        assertEquals("pcm_s16le", outputFormat["format"]?.jsonPrimitive?.content)
        assertEquals("24000", outputFormat["rate"]?.jsonPrimitive?.content)
        assertEquals("zh_female_vv_jupiter_bigtts", output["voice"]?.jsonPrimitive?.content)
        assertNull(session["extension"])
        val tts = event["extension"]!!.jsonObject["tts"]!!.jsonObject
        val audioConfig = tts["audio_config"]!!.jsonObject
        assertEquals("pcm", audioConfig["format"]?.jsonPrimitive?.content)
        assertEquals("24000", audioConfig["sample_rate"]?.jsonPrimitive?.content)
        assertEquals("16", audioConfig["bit_depth"]?.jsonPrimitive?.content)
    }

    @Test
    fun upstreamEventsHaveTheDocumentedShapes() {
        val append = DoubaoProtocol.audioAppend("e1", byteArrayOf(1, 2, 3, 0xFF.toByte()))
        assertEquals("input_audio_buffer.append", append["type"]?.jsonPrimitive?.content)
        assertEquals("AQID/w==", append["audio"]?.jsonPrimitive?.content)

        val speech = DoubaoProtocol.speechText("e2", "你好")
        assertEquals("speech_text_buffer.commit", speech["type"]?.jsonPrimitive?.content)
        assertEquals("你好", speech["text"]?.jsonPrimitive?.content)

        assertEquals("input_audio_mute.commit", DoubaoProtocol.mute("e3", true)["type"]?.jsonPrimitive?.content)
        assertEquals("input_audio_unmute.commit", DoubaoProtocol.mute("e3", false)["type"]?.jsonPrimitive?.content)
        assertEquals("session.close", DoubaoProtocol.close("e4")["type"]?.jsonPrimitive?.content)
    }

    @Test
    fun downstreamEventsAreDecoded() {
        assertEquals(
            DoubaoServerEvent.SessionCreated("dialog-1"),
            DoubaoProtocol.decode("""{"type":"session.created","session":{"id":"dialog-1"}}"""),
        )
        assertEquals(DoubaoServerEvent.SessionClosed, DoubaoProtocol.decode("""{"type":"session.closed"}"""))
        assertEquals(
            DoubaoServerEvent.AudioDelta("AAEC"),
            DoubaoProtocol.decode("""{"type":"response.output_audio.delta","delta":"AAEC"}"""),
        )
        assertEquals(DoubaoServerEvent.AudioDone, DoubaoProtocol.decode("""{"type":"response.output_audio.done"}"""))
        assertEquals(
            DoubaoServerEvent.InputSpeechStarted,
            DoubaoProtocol.decode("""{"type":"conversation.item.input_audio_transcription.started"}"""),
        )
        assertEquals(
            DoubaoServerEvent.InputTranscript("你到哪了"),
            DoubaoProtocol.decode("""{"type":"conversation.item.input_audio_transcription.completed","transcript":"你到哪了"}"""),
        )
        assertEquals(
            DoubaoServerEvent.InputTranscript("我快到了"),
            DoubaoProtocol.decode("""{"type":"conversation.item.input_audio_transcription.completed","text":"我快到了"}"""),
        )
        for (type in listOf("response.output_audio_transcript.delta", "response.audio_transcript.delta", "response.output_text.delta")) {
            assertEquals(
                DoubaoServerEvent.OutputTranscript("到楼下了"),
                DoubaoProtocol.decode("""{"type":"$type","delta":"到楼下了"}"""),
            )
        }
        assertEquals(DoubaoServerEvent.ResponseDone, DoubaoProtocol.decode("""{"type":"response.done"}"""))
        assertEquals(
            DoubaoServerEvent.ToolCalls(
                listOf(
                    DoubaoFunctionCall("call_weather_001", "get_weather", """{"city":"Beijing"}"""),
                    DoubaoFunctionCall("call_stock_002", "get_stock", """{"stock_code":"600036","market":"sh"}"""),
                ),
            ),
            DoubaoProtocol.decode(
                """
                {"event_id":"event_8899","type":"response.function_call_arguments.done","items":[
                  {"id":"item_001","type":"function_call","call_id":"call_weather_001","name":"get_weather","arguments":"{\"city\":\"Beijing\"}"},
                  {"id":"item_002","type":"function_call","call_id":"call_stock_002","name":"get_stock","arguments":"{\"stock_code\":\"600036\",\"market\":\"sh\"}"}
                ]}
                """.trimIndent(),
            ),
        )
        assertEquals(
            DoubaoServerEvent.Error(45000030, "not granted"),
            DoubaoProtocol.decode("""{"type":"error","error":{"code":"45000030","message":"not granted"}}"""),
        )
        assertEquals(
            DoubaoServerEvent.Error(50000000, "ServerError"),
            DoubaoProtocol.decode("""{"type":"error","error":{"code":50000000,"message":"ServerError"}}"""),
        )
        val other = DoubaoProtocol.decode("""{"type":"conversation.item.added"}""")
        assertTrue(other is DoubaoServerEvent.Other && other.type == "conversation.item.added")
        assertNull(DoubaoProtocol.decode("not json"))
        assertNull(DoubaoProtocol.decode("{}"))
    }

    @Test
    fun encodingACreateEventProducesJsonWithTopLevelExtension() {
        val text = DoubaoProtocol.encode(DoubaoProtocol.sessionCreate("e", "", "", ""))
        assertTrue(text.contains("\"type\":\"session.create\""))
        assertTrue(text.contains("\"extension\":{\"asr\":{}"))
        assertTrue(text.contains("\"tts\":{\"audio_config\""))
        assertTrue(text.contains("\"model\":\"1.2.6.1\""))
        assertTrue(text.contains("\"voice\":\"zh_female_vv_jupiter_bigtts\""))
    }

    @Test
    fun toolsAreFlatFunctionDefinitionsWithJsonSchemaParameters() {
        val tool = GeminiTool(
            functionDeclarations = listOf(
                GeminiFunctionDeclaration(
                    name = "window",
                    description = "Operate a window",
                    parameters = GeminiSchema(
                        type = "OBJECT",
                        properties = mapOf(
                            "setting" to GeminiSchema(type = "STRING", enum = listOf("driver", "passenger")),
                            "value" to GeminiSchema(type = "BOOLEAN", description = "true to open"),
                        ),
                        required = listOf("setting", "value"),
                    ),
                ),
            ),
        )
        val event = DoubaoProtocol.sessionCreate("e", "1.2.6.1", "inst", "voice", listOf(tool))
        val tools = event["session"]!!.jsonObject["tools"]!!.jsonArray
        assertEquals(1, tools.size)
        val fn = tools[0].jsonObject
        assertEquals("function", fn["type"]?.jsonPrimitive?.content)
        assertEquals("window", fn["name"]?.jsonPrimitive?.content)
        assertEquals("Operate a window", fn["description"]?.jsonPrimitive?.content)
        val params = fn["parameters"]!!.jsonObject
        assertEquals("object", params["type"]?.jsonPrimitive?.content)
        val props = params["properties"]!!.jsonObject
        assertEquals("string", props["setting"]!!.jsonObject["type"]?.jsonPrimitive?.content)
        assertEquals("boolean", props["value"]!!.jsonObject["type"]?.jsonPrimitive?.content)
        assertEquals("""["setting","value"]""", params["required"].toString())
    }

    @Test
    fun toolResultsAreSentAsConversationItemsWithCallIds() {
        val event = DoubaoProtocol.toolResult(
            eventId = "client_event_1234",
            results = listOf("call_weather_001" to "今天北京天气晴，气温22~30℃，微风"),
        )
        assertEquals("conversation.item.create", event["type"]?.jsonPrimitive?.content)
        assertEquals("client_event_1234", event["event_id"]?.jsonPrimitive?.content)
        val item = event["items"]!!.jsonArray[0].jsonObject
        assertEquals("call_weather_001", item["call_id"]?.jsonPrimitive?.content)
        assertEquals("tool", item["role"]?.jsonPrimitive?.content)
        val content = item["content"]!!.jsonArray[0].jsonObject
        assertEquals("input_text", content["type"]?.jsonPrimitive?.content)
        assertEquals("今天北京天气晴，气温22~30℃，微风", content["text"]?.jsonPrimitive?.content)
    }

    @Test
    fun toolArgumentsParseToAJsonObjectWithAnEmptyFallback() {
        assertEquals("Beijing", DoubaoProtocol.parseArguments("""{"city":"Beijing"}""")["city"]?.jsonPrimitive?.content)
        assertTrue(DoubaoProtocol.parseArguments("not json").isEmpty())
        assertTrue(DoubaoProtocol.parseArguments("").isEmpty())
    }
}
