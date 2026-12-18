package com.bydassistantng.gemini

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSearchToolTest {
    private val sample = """
        <!DOCTYPE html><html><body>
        <div  class="c-result result" data-log='{"mu":"https://example.com/a"}'>
          <article class="cosc-card">
            <h3 class="title"><span>北京天气<em>预报</em></span></h3>
            <div>今天晴，&amp; 气温 20℃<!--s-data:{"junk":"hidden"}--></div>
          </article>
        </div>
        <div class="c-result result" data-log='{"mu":"https://example.com/rec"}'>
          <article><h3>大家还在搜</h3><div>北京天气怎么穿衣服</div></article>
        </div>
        <div  class="c-result result" data-log='{"mu":"https:\/\/example.com\/b"}'>
          <article><h3>第二条结果</h3><p>内容 &#39;test&#39; &#x4E2D;文</p></article>
        </div>
        </body></html>
    """.trimIndent()

    @Test
    fun baiduResultsAreParsedWithTitlesUrlsAndSnippets() {
        val results = WebSearchTool.parseResults(sample)
        assertEquals(2, results.size)
        val first = results[0]
        assertEquals("北京天气预报", first.title)
        assertEquals("https://example.com/a", first.url)
        assertTrue(first.snippet, first.snippet.contains("今天晴，& 气温 20℃"))
        assertTrue("hidden data must not leak into the snippet", !first.snippet.contains("hidden"))
        val second = results[1]
        assertEquals("第二条结果", second.title)
        assertEquals("https://example.com/b", second.url)
        assertTrue(second.snippet, second.snippet.contains("内容 'test' 中文"))
        assertEquals(1, WebSearchTool.parseResults(sample, limit = 1).size)
    }

    @Test
    fun aQueryIsReadFromTheToolArguments() {
        val call = GeminiFunctionCall(WebSearchTool.FUNCTION_NAME, buildJsonObject { put("query", "  北京天气  ") })
        assertEquals("北京天气", WebSearchTool.query(call))
        assertNull(WebSearchTool.query(GeminiFunctionCall(WebSearchTool.FUNCTION_NAME, buildJsonObject { put("query", "   ") })))
        assertTrue(WebSearchTool.invalidQuery()["status"] is JsonPrimitive)
        assertEquals(WebSearchTool.FUNCTION_NAME, WebSearchTool.declaration.name)
        assertEquals(listOf("query"), WebSearchTool.declaration.parameters?.required)
    }
}
