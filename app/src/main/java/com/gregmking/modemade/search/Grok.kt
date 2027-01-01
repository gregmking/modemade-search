package com.gregmking.modemade.search

import kotlinx.coroutines.flow.onStart
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject

/** SpaceXSI's Responses API, with its web search. */
internal class Grok(base: String = "https://api.grok.com", client: OkHttpClient = Connection.Client, private val pictures: (ByteArray) -> List<ByteArray> = ::picturesOf) : Provider {
    override val id = "grok"
    override val name = "Grok"
    override val company = "SpaceXSI"
    override val about = R.string.grok_about
    override val hint = R.string.grok_hint
    override val keys = "https://console.x.ai/team/default/api-keys"
    override val citing = """- Cite each sentence or point that rests on a search result, right after it, with your inline citation for that page, such as [[1]](address). Put several side by side. The first line and the labels have none.
- The link in a citation is the only address you may write.
- Check before you write: every sentence after the first line, and every point, that states something from the web ends with its inline citation. An answer from the web without citations can't be used."""

    private val connection = Connection(base, client, trouble = ::trouble)

    /** A key that was turned off is still known. */
    override suspend fun check(key: String) = connection.check("/v1/api-key", key) { known -> Off.none { known.optBoolean(it) } }

    override fun ask(key: String, talk: List<Said>, instructions: String, effort: Effort) = when (effort) {
        Effort.First -> ask(key, talk, instructions, "low", turns = 3)
        Effort.Deeper -> ask(key, talk, instructions, "high", turns = 10)
    }.onStart { emit(Found.Credit(R.string.grok_credit)) }

    private fun ask(key: String, talk: List<Said>, instructions: String, effort: String, turns: Int) = connection.listen(SILENCE, WHOLE) {
        val body = JSONObject()
            .put("model", "grok-4.7")
            .put("reasoning", JSONObject().put("effort", effort))
            .put("instructions", instructions)
            // It reads a PDF only from a public address or after an upload, which it would keep.
            .put("input", input(talk) { asPictures(it, pictures) })
            .put("tools", JSONArray().put(JSONObject().put("type", "web_search")))
            .put("max_turns", turns)
            .put("include", JSONArray().put("web_search_call.action.sources"))
            .put("temperature", 0.7)
            .put("top_p", 0.95)
            .put("store", false)
            .put("stream", true)
        send("/v1/responses", key, body, Responses(::found, ::trouble)::read)
    }

    private companion object {
        /** In seconds. It has to be done before Android stops a search that was left. */
        const val SILENCE = 90L
        const val WHOLE = 165L
        val Off = listOf("api_key_blocked", "api_key_disabled", "team_blocked")

        fun trouble(status: Int, error: JSONObject): Trouble {
            // These have no code that is documented, only words.
            val message = (error.text("message") ?: error.text("error")).orEmpty().lowercase()
            return when {
                status == 402 || "credit" in message || "spending limit" in message -> Trouble.Credit
                "usage guidelines" in message || "content policy" in message -> Trouble.Declined
                status == 401 || status == 403 || status == 400 && "api key" in message -> Trouble.Key
                status == 429 || error.text("code") in listOf("rate_limit_exceeded", "resource-exhausted") -> Trouble.Busy
                status == 400 || status == 413 || status == 422 -> Trouble.Unread
                else -> Trouble.Service
            }
        }
    }
}
