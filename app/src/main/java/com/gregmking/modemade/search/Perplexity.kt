package com.gregmking.modemade.search

import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject

/** Perplexity's agent API. */
internal class Perplexity(base: String = "https://api.perplexity.ai", client: OkHttpClient = Connection.Client) : Provider {
    override val id = "perplexity"
    override val name = "Perplexity"
    override val company = "Perplexity"
    override val about = R.string.perplexity_about
    override val hint = null
    override val keys = "https://console.perplexity.ai"
    override val citing = """- After each sentence or point that rests on a search result, cite it with the source's id in square brackets, exactly as the tool gives it, such as [1] or [web:1]. Put several side by side: [1][3]. Only the first line has none."""

    private val connection = Connection(base, client, trouble = ::trouble)

    override suspend fun check(key: String) = connection.check("/v1/models", key)

    /** [Effort.Deeper] searches several times, and says nothing while it thinks. */
    override fun ask(key: String, talk: List<Said>, instructions: String, effort: Effort) = when (effort) {
        Effort.First -> ask(key, talk, instructions, "fast", silence = 30, whole = 90)
        Effort.Deeper -> ask(key, talk, instructions, "medium", silence = 60, whole = 150)
    }

    private fun ask(key: String, talk: List<Said>, instructions: String, effort: String, silence: Long, whole: Long) = connection.listen(silence, whole) {
        val body = JSONObject()
            .put("effort", effort)
            .put("instructions", instructions)
            .put("input", JSONArray(talk.map { JSONObject().put("type", "message").put("role", if (it.byPerson) "user" else "assistant").put("content", if (it.attachments.isEmpty()) it.text else content(it)) }))
            .put("stream", true)
            // Only keeps it from being fetched again: Perplexity may still hold on to it.
            .put("store", false)
        var opened = 0
        fun found(pages: List<Page>) { if (pages.isNotEmpty()) found(Found.Pages(pages)) }
        send("/v1/agent", key, body) { event ->
            when (event.text("type")) {
                "response.output_text.delta" -> event.text("delta")?.let { found(Found.Text(it)) }
                "response.reasoning.search_results" -> found(event.optJSONArray("results").objects.mapNotNull { page -> page.optInt("id").takeIf { it > 0 }?.let { page.toPage("web:$it") } })
                // These have no ids of their own: they count from 1, in the order they were opened.
                "response.reasoning.fetch_url_results" -> found(event.optJSONArray("contents").objects.mapNotNull { it.toPage("page:${++opened}") })
                // Cut short by length, what there is still reads as an answer.
                "response.completed", "response.incomplete" -> return@send true
                "response.failed", "response.cancelled", "error" -> {
                    val error = (event.optJSONObject("response")?.optJSONObject("error") ?: event.optJSONObject("error")).orEmpty()
                    throw Refused(trouble(error.optInt("code"), error))
                }
            }
            false
        }
    }

    private fun content(said: Said) = JSONArray(said.attachments.map {
        when (it.kind) {
            Kind.Photo -> JSONObject().put("type", "input_image").put("image_url", "data:${it.type};base64,${it.base64()}")
            // Its name has to end the way its kind does.
            Kind.Pdf -> JSONObject().put("type", "input_file").put("filename", it.name.removeSuffix(".pdf").take(60) + ".pdf").put("file_data", it.base64())
            Kind.Text -> JSONObject().put("type", "input_text").put("text", "${it.name}:\n\n${it.text}")
        }
    }).put(JSONObject().put("type", "input_text").put("text", said.text))

    private fun JSONObject.toPage(id: String) = Page.of(id, text("title"), text("url"))

    private fun trouble(status: Int, error: JSONObject): Trouble {
        val kind = error.text("type") ?: error.text("code")
        return when {
            status == 402 || kind == "insufficient_quota" -> Trouble.Credit
            status == 401 || status == 403 -> Trouble.Key
            status == 429 || "rate_limit" in kind.orEmpty() -> Trouble.Busy
            else -> Trouble.Service
        }
    }
}
