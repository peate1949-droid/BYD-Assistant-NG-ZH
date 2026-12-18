package com.bydassistantng.gemini

import com.bydassistantng.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

private const val TAG = "WebSearchTool"
private const val MAX_RESULTS = 6
private const val MAX_SNIPPET_CHARS = 500
private const val MOBILE_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"

data class WebSearchResult(val title: String, val url: String, val snippet: String)

/**
 * Baidu web search as a model tool. The assistant calls `web_search` with a query; this fetches Baidu's mobile
 * result page (`https://www.baidu.com/s?wd=…`) and returns the top results (title, link, snippet) for the model to
 * answer from. Nothing here talks to Google.
 */
object WebSearchTool {
    const val FUNCTION_NAME = "web_search"

    val declaration = GeminiFunctionDeclaration(
        name = FUNCTION_NAME,
        description = "Search Baidu (百度搜索) on the web for current information: news, weather, sports results, prices, " +
            "opening hours, or facts you are not sure of. Returns the top Baidu results with titles, links and snippets.",
        parameters = GeminiSchema(
            type = "OBJECT",
            properties = mapOf(
                "query" to GeminiSchema(
                    type = "STRING",
                    description = "What to search Baidu for, as concise keywords or a question.",
                ),
            ),
            required = listOf("query"),
        ),
    )

    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val COMMENT = Regex("""<!--.*?-->""", RegexOption.DOT_MATCHES_ALL)
    private val CARD_SPLIT = Regex("""(?=<div\s+class="(?:c-result result|result)\b[^"]*")""")
    private val ARTICLE = Regex("""<article\b[^>]*>(.*?)</article>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val TITLE = Regex("""<h3\b[^>]*>(.*?)</h3>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val MU = Regex(""""mu":"([^"]*)"""")
    private val SCRIPT_OR_STYLE = Regex("""<(script|style)\b[^>]*>.*?</\1>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val BLOCK_TAG = Regex("""</?(?:div|p|br|li|ul|ol|h[1-6]|section|article|tr|td|th)\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val TAG_REGEX = Regex("""<[^>]+>""")
    private val WHITESPACE = Regex("""\s+""")
    private val NUMERIC_ENTITY = Regex("""&#(x?)([0-9a-fA-F]+);""")

    fun query(call: GeminiFunctionCall): String? =
        (call.args["query"] as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() }

    fun invalidQuery(): JsonObject = buildJsonObject {
        put("status", "error")
        put("error", "A non-empty query is required.")
    }

    suspend fun search(query: String): JsonObject = withContext(Dispatchers.IO) {
        val url = "https://www.baidu.com/s".toHttpUrl().newBuilder()
            .addQueryParameter("wd", query)
            .addQueryParameter("ie", "utf-8")
            .addQueryParameter("rn", "10")
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", MOBILE_USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .build()
        AppLogger.log(TAG, "-> GET Baidu search (${query.length} chars)")
        try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    AppLogger.logError(TAG, "<- HTTP ${response.code} from Baidu search")
                    return@withContext buildJsonObject {
                        put("status", "error")
                        put("error", "Baidu search failed (HTTP ${response.code}).")
                    }
                }
                val html = response.body?.string().orEmpty()
                val results = parseResults(html)
                AppLogger.log(TAG, "<- Baidu search returned ${results.size} result(s) from ${html.length} chars")
                if (results.isEmpty()) {
                    return@withContext buildJsonObject {
                        put("status", "error")
                        put("error", "No results were found on Baidu for this query.")
                    }
                }
                buildJsonObject {
                    put("query", query)
                    put("source", "Baidu")
                    put(
                        "results",
                        JsonArray(
                            results.map { result ->
                                buildJsonObject {
                                    put("title", result.title)
                                    put("url", result.url)
                                    put("snippet", result.snippet)
                                }
                            },
                        ),
                    )
                }
            }
        } catch (e: IOException) {
            AppLogger.logError(TAG, "Baidu search network error", e)
            buildJsonObject {
                put("status", "error")
                put("error", "Could not reach Baidu search: ${e.message ?: "network error"}")
            }
        } catch (e: Exception) {
            AppLogger.logError(TAG, "Baidu search failed", e)
            buildJsonObject {
                put("status", "error")
                put("error", "Baidu search failed: ${e.message ?: "unknown error"}")
            }
        }
    }

    /** Extracts the visible results from Baidu's mobile search HTML. Kept internal so it can be tested without the network. */
    internal fun parseResults(html: String, limit: Int = MAX_RESULTS): List<WebSearchResult> {
        val cleaned = COMMENT.replace(html, "")
        val results = mutableListOf<WebSearchResult>()
        for (chunk in CARD_SPLIT.split(cleaned).drop(1)) {
            val article = ARTICLE.find(chunk)?.groupValues?.get(1) ?: continue
            val titleHtml = TITLE.find(article)?.groupValues?.get(1).orEmpty()
            val title = plainText(titleHtml)
            val body = plainText(article)
            if (title.isEmpty() || body.isEmpty()) continue
            // Baidu's "people also search for" card is not a search result.
            if (title.contains("大家还在搜") || body.contains("大家还在搜")) continue
            if (results.any { it.title == title }) continue
            val snippet = body.removePrefix(title).trim().take(MAX_SNIPPET_CHARS)
            val url = MU.find(chunk)?.groupValues?.get(1)?.replace("\\/", "/")?.let(::decodeEntities).orEmpty()
            results += WebSearchResult(title, url, snippet)
            if (results.size >= limit) break
        }
        return results
    }

    private fun plainText(html: String): String {
        val withoutScripts = SCRIPT_OR_STYLE.replace(html, " ")
        val spaced = BLOCK_TAG.replace(withoutScripts, " ")
        val withoutTags = TAG_REGEX.replace(spaced, "")
        return WHITESPACE.replace(decodeEntities(withoutTags), " ").trim()
    }

    private fun decodeEntities(text: String): String {
        val numeric = NUMERIC_ENTITY.replace(text) { match ->
            val hex = match.groupValues[1].isNotEmpty()
            val code = match.groupValues[2].toIntOrNull(if (hex) 16 else 10)
            if (code != null && Character.isValidCodePoint(code)) String(Character.toChars(code)) else match.value
        }
        return numeric
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
    }
}
