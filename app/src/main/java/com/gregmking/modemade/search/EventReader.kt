package com.gregmking.modemade.search

import java.io.IOException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okio.BufferedSource
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** A page Perplexity read. [id] is what it calls the page in its text: "web:1" for one it found, "page:1" for one it opened. */
data class Page(val id: String, val title: String, val url: String) {
    val site: String get() = (url.toHttpUrlOrNull() ?: return url).name
}

private val HttpUrl.name get() = host.removePrefix("www.")

/** A piece of an answer on its way. */
sealed interface Found {
    data class Pages(val pages: List<Page>) : Found
    data class Text(val text: String) : Found
}

/** Reads an answer to its end. One that breaks off, or that Perplexity gives up on, is an [IOException]; what it doesn't know is left out. */
internal fun readEvents(source: BufferedSource, onFound: (Found) -> Unit) {
    val data = StringBuilder()
    var opened = 0
    while (true) {
        val line = source.readUtf8Line() ?: throw IOException("The answer broke off")
        when {
            line.startsWith("data:") -> data.append(line, 5, line.length)
            line.isEmpty() && data.isNotEmpty() -> {
                val event = try { JSONObject(data.toString()) } catch (_: JSONException) { throw PerplexityError(500, "unreadable_event") }
                data.clear()
                when (event.text("type")) {
                    "response.output_text.delta" -> event.text("delta")?.let { onFound(Found.Text(it)) }
                    "response.reasoning.search_results" -> pages(event.optJSONArray("results")) { _, page -> page.optInt("id").takeIf { it > 0 }?.let { "web:$it" } }.let { if (it.isNotEmpty()) onFound(Found.Pages(it)) }
                    // These have no ids of their own: they count from 1, in the order they were opened.
                    "response.reasoning.fetch_url_results" -> event.optJSONArray("contents")?.let { contents ->
                        val before = opened
                        opened += contents.length()
                        pages(contents) { i, _ -> "page:${before + i + 1}" }.let { if (it.isNotEmpty()) onFound(Found.Pages(it)) }
                    }
                    "response.completed" -> return
                    // Cut short by length: what there is still reads as an answer.
                    "response.incomplete" -> return
                    "response.failed", "response.cancelled", "error" -> {
                        val error = event.optJSONObject("response")?.optJSONObject("error") ?: event.optJSONObject("error")
                        throw PerplexityError(error?.optInt("code")?.takeIf { it in 400..599 } ?: 500, error?.text("type") ?: error?.text("code"))
                    }
                }
            }
        }
    }
}

/** Only pages that can be opened in a browser. */
private fun pages(results: JSONArray?, id: (Int, JSONObject) -> String?): List<Page> = (0 until (results?.length() ?: 0)).mapNotNull { i ->
    val result = results?.optJSONObject(i) ?: return@mapNotNull null
    val url = result.text("url")?.toHttpUrlOrNull() ?: return@mapNotNull null
    id(i, result)?.let { Page(it, result.text("title")?.trim()?.ifEmpty { null } ?: url.name, url.toString()) }
}
