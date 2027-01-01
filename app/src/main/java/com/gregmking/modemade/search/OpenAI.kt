package com.gregmking.modemade.search

import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject

/** OpenAI's Responses API, with its web search. */
internal class OpenAI(base: String = "https://api.openai.com", client: OkHttpClient = Connection.Client) : Provider {
    override val id = "openai"
    override val name = "OpenAI"
    override val company = "OpenAI"
    override val about = R.string.openai_about
    override val hint = R.string.openai_hint
    override val keys = "https://platform.openai.com/api-keys"
    override val citing = """- Cite each sentence or point that rests on a search result, right after it, with the link the search gives you for that page. Put several side by side. The first line and the labels have none. Never write source numbers yourself.
- The link in a citation is the only address you may write."""

    private val connection = Connection(base, client, trouble = ::trouble)

    override suspend fun check(key: String) = connection.check("/v1/models", key)

    override fun ask(key: String, talk: List<Said>, instructions: String, effort: Effort) = when (effort) {
        Effort.First -> ask(key, talk, instructions, "medium", calls = 4)
        Effort.Deeper -> ask(key, talk, instructions, "high", calls = 12)
    }

    private fun ask(key: String, talk: List<Said>, instructions: String, effort: String, calls: Int) = connection.listen(SILENCE, WHOLE) {
        val input = input(talk) { listOf(JSONObject().put("type", "input_file").put("filename", it.name).put("file_data", "data:${it.type};base64,${it.base64()}")) }
        // Without this it may take an earlier answer for a note.
        for (said in input.objects) if (said.text("role") == "assistant") said.put("phase", "final_answer")
        val body = JSONObject()
            .put("model", "gpt-6.2-sol")
            .put("reasoning", JSONObject().put("effort", effort))
            .put("instructions", instructions)
            .put("input", input)
            .put("tools", JSONArray().put(JSONObject().put("type", "web_search")))
            .put("max_tool_calls", calls)
            .put("include", JSONArray().put("web_search_call.action.sources"))
            // Thinking counts too.
            .put("max_output_tokens", 25_000)
            .put("store", false)
            .put("stream", true)
        send("/v1/responses", key, body, Responses(::found, ::trouble)::read)
    }

    private companion object {
        /** In seconds. It has to be done before Android stops a search that was left. */
        const val SILENCE = 90L
        const val WHOLE = 165L
        val Spent = setOf("insufficient_quota", "billing_not_active", "credit_balance_exhausted", "organization_spend_limit_exceeded", "project_spend_limit_exceeded", "api_key_spend_limit_exceeded", "organization_usage_limit_exceeded")

        fun trouble(status: Int, error: JSONObject): Trouble {
            val code = error.text("code").orEmpty()
            return when {
                code in Spent || error.text("type") in Spent -> Trouble.Credit
                code == "invalid_prompt" || "content_policy" in code -> Trouble.Declined
                code == "unsupported_country_region_territory" -> Trouble.Service
                status == 401 || status == 403 -> Trouble.Key
                status == 429 || code == "rate_limit_exceeded" || code == "slow_down" -> Trouble.Busy
                status == 400 || status == 413 || code == "context_length_exceeded" || "image" in code -> Trouble.Unread
                else -> Trouble.Service
            }
        }
    }
}
