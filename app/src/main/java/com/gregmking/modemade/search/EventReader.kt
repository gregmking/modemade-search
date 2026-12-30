package com.gregmking.modemade.search

import java.io.IOException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okio.BufferedSource
import org.json.JSONException
import org.json.JSONObject

/** A page Perplexity read. [id] is what it calls the page in its text. */
data class Page(val id: Int, val title: String, val url: String) {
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
    while (true) {
        val line = source.readUtf8Line() ?: throw IOException("The answer broke off")
        when {
            line.startsWith("data:") -> data.append(line, 5, line.length)
            line.isEmpty() && data.isNotEmpty() -> {
                val event = try { JSONObject(data.toString()) } catch (e: JSONException) { throw IOException("Unreadable event", e) }
                data.clear()
                when (event.text("type")) {
                    "response.output_text.delta" -> event.text("delta")?.let { onFound(Found.Text(it)) }
                    "response.reasoning.search_results" -> pages(event).let { if (it.isNotEmpty()) onFound(Found.Pages(it)) }
                    "response.completed" -> return
                    // Cut short by length: what there is still reads as an answer.
                    "response.incomplete" -> return
                    "response.failed", "response.cancelled", "error" -> {
                        val error = event.optJSONObject("response")?.optJSONObject("error") ?: event.optJSONObject("error")
                        throw PerplexityError(500, error?.text("type") ?: error?.text("code"))
                    }
                }
            }
        }
    }
}

/** Only pages that can be opened in a browser. */
private fun pages(event: JSONObject): List<Page> {
    val results = event.optJSONArray("results") ?: return emptyList()
    return (0 until results.length()).mapNotNull { i ->
        val result = results.optJSONObject(i) ?: return@mapNotNull null
        val url = result.text("url")?.toHttpUrlOrNull() ?: return@mapNotNull null
        val id = result.optInt("id")
        if (id > 0) Page(id, result.text("title")?.trim()?.ifEmpty { null } ?: url.name, url.toString()) else null
    }
}
