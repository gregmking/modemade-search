package com.gregmking.modemade.search

import okhttp3.Headers.Companion.headersOf
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Anthropic's Messages API, with its web search. */
internal class Claude(base: String = "https://api.anthropic.com", client: OkHttpClient = Connection.Client) : Provider {
    override val id = "claude"
    override val name = "Claude"
    override val company = "Anthropic"
    override val about = R.string.claude_about
    override val hint = R.string.claude_hint
    override val keys = "https://platform.claude.com/keys/api-keys"
    override val citing = """- Rest each sentence or point that states a fact on a search result, so that it is cited, in every layout. The citations are added for you: never write source numbers yourself.
- Run only a few searches at a time, and answer once each part of the question has a good source."""

    // Fallbacks let another Claude model take a question that this one declines.
    private val connection = Connection(base, client, headersOf("anthropic-version", "2026-10-21", "anthropic-beta", "server-side-fallback-2026-07-01"), ::trouble)

    override suspend fun check(key: String) = connection.check("/v1/models", key)

    override fun ask(key: String, talk: List<Said>, instructions: String, effort: Effort) = when (effort) {
        Effort.First -> ask(key, talk, instructions, "medium", searches = 3)
        Effort.Deeper -> ask(key, talk, instructions, "high", searches = 8)
    }

    private fun ask(key: String, talk: List<Said>, instructions: String, effort: String, searches: Int) = connection.listen(SILENCE, WHOLE) {
        val messages = JSONArray(talk.map { JSONObject().put("role", if (it.byPerson) "user" else "assistant").put("content", if (it.attachments.isEmpty()) it.text else content(it)) })
        val body = JSONObject()
            .put("model", "claude-sonnet-5-6")
            // Thinking counts too.
            .put("max_tokens", 16_000)
            .put("output_config", JSONObject().put("effort", effort))
            .put("system", instructions)
            .put("messages", messages)
            .put("tools", JSONArray().put(JSONObject().put("type", "web_search_20250305").put("name", "web_search").put("max_uses", searches)))
            .put("fallbacks", "default")
            .put("stream", true)
        val answer = Answer(::found)
        // A long search can pause. It goes on once what there is so far is sent back.
        repeat(1 + PAUSES) {
            send("/v1/messages", key, body, answer::read)
            if (!answer.isPaused) return@listen
            messages.put(JSONObject().put("role", "assistant").put("content", answer.blocks))
        }
        throw Refused(Trouble.Service)
    }

    private fun content(said: Said) = JSONArray(said.attachments.map {
        val source = JSONObject().put("type", if (it.kind == Kind.Text) "text" else "base64").put("media_type", it.type).put("data", if (it.kind == Kind.Text) it.text else it.base64())
        if (it.kind == Kind.Photo) JSONObject().put("type", "image").put("source", source) else JSONObject().put("type", "document").put("title", it.name.take(200)).put("source", source)
    }).put(JSONObject().put("type", "text").put("text", said.text))

    /**
     * Turns events into pages and text. Claude sends its citations beside the text, so their marks are added here. It may
     * also note what it is about to do before it searches, and that isn't part of the answer.
     */
    private class Answer(private val found: (Found) -> Unit) {
        /** Everything Claude said since it was last asked, as it has to be sent back. */
        var blocks = JSONArray()
            private set
        var isPaused = false
            private set

        private val ids = mutableMapOf<String, String>()
        private var block = JSONObject()
        /** What came of the block, in pieces. */
        private val written = StringBuilder()
        private val cited = linkedSetOf<String>()

        /** How much was passed on, and how much of that is sure to stay. */
        private var length = 0
        private var kept = 0
        /** Space at the end waits, and so does the edge of a table: a mark goes before them. */
        private var space = ""

        /** Whether that was the last. */
        fun read(event: JSONObject): Boolean {
            when (event.text("type")) {
                "message_start" -> { blocks = JSONArray(); isPaused = false }
                "content_block_start" -> start(event.optJSONObject("content_block").orEmpty())
                "content_block_delta" -> add(event.optJSONObject("delta").orEmpty())
                "content_block_stop" -> end()
                "message_delta" -> when (event.optJSONObject("delta")?.text("stop_reason")) {
                    "pause_turn" -> isPaused = true
                    "refusal" -> {
                        found(Found.Keep(0))
                        throw Refused(Trouble.Declined)
                    }
                    // Cut short by length, what there is still reads as an answer.
                }
                "message_stop" -> return true
                "error" -> throw Refused(trouble(0, event.optJSONObject("error").orEmpty()))
            }
            return false
        }

        private fun start(started: JSONObject) {
            block = started
            written.clear()
            cited.clear()
            when (started.text("type")) {
                "text" -> started.text("text")?.let { written.append(it); say(it) }
                "server_tool_use" -> dropNotes()
                // An error, such as one search too many, is not a list. Claude goes on without.
                "web_search_tool_result" -> started.optJSONArray("content").objects.forEach { idOf(it) }
                // The next model goes on from the text there is.
                "fallback" -> {
                    kept = length
                    dropUnfinished()
                }
            }
        }

        private fun add(delta: JSONObject) {
            when (delta.text("type")) {
                "text_delta" -> delta.text("text")?.let { written.append(it); if (block.text("type") == "text") say(it) }
                "thinking_delta" -> delta.text("thinking")?.let(written::append)
                "input_json_delta" -> delta.text("partial_json")?.let(written::append)
                "signature_delta" -> block.put("signature", delta.text("signature"))
                "citations_delta" -> delta.optJSONObject("citation")?.let {
                    block.put("citations", (block.optJSONArray("citations") ?: JSONArray()).put(it))
                    idOf(it)?.let(cited::add)
                }
            }
        }

        private fun end() {
            when (block.text("type")) {
                "text", "connector_text" -> block.put("text", written.toString())
                "thinking" -> block.put("thinking", written.toString())
                "server_tool_use" -> if (written.isNotEmpty()) try { block.put("input", JSONObject(written.toString())) } catch (_: JSONException) { throw Refused(Trouble.Service) }
            }
            blocks.put(block)
            if (cited.isEmpty()) return
            pass(cited.joinToString("") { "[$it]" })
            kept = length
        }

        /** What the model before was thinking, or still about to search for, can't be sent back once another has taken over. */
        private fun dropUnfinished() {
            val before = blocks.objects
            val answered = before.mapNotNull { it.text("tool_use_id") }
            blocks = JSONArray(before.filter { it.text("type") !in Thoughts && (it.text("type") != "server_tool_use" || it.text("id") in answered) })
        }

        /** A page found twice keeps its id. Null if it can't be opened. */
        private fun idOf(result: JSONObject): String? {
            val url = result.text("url") ?: return null
            ids[url]?.let { return it }
            val page = Page.of("web:${ids.size + 1}", result.text("title"), url) ?: return null
            ids[url] = page.id
            found(Found.Pages(listOf(page)))
            return page.id
        }

        private fun say(text: String) {
            val all = space + text
            val words = all.trimEnd { it.isWhitespace() || it == '|' }
            space = all.substring(words.length)
            if (words.isNotEmpty()) pass(words)
        }

        private fun pass(text: String) {
            found(Found.Text(text))
            length += text.length
        }

        private fun dropNotes() {
            if (length > kept) found(Found.Keep(kept))
            length = kept
            space = if (kept > 0) "\n\n" else ""
        }
    }

    private companion object {
        /** In seconds. It thinks and searches without a word, but has to be done before Android stops a search that was left. */
        const val SILENCE = 90L
        const val WHOLE = 165L
        const val PAUSES = 2
        val Thoughts = setOf("thinking", "redacted_thinking", "connector_text")

        fun trouble(status: Int, error: JSONObject): Trouble {
            val message = error.text("message").orEmpty()
            return when (error.text("type")) {
                "billing_error" -> Trouble.Credit
                "authentication_error", "permission_error" -> Trouble.Key
                "rate_limit_error" -> if (error.optJSONObject("details")?.text("error_code") == "enforced_spend_limit_reached") Trouble.Credit else Trouble.Busy
                // These have no code of their own, only words.
                "invalid_request_error" -> when {
                    message.startsWith("Your credit balance is too low") || message.startsWith("You have reached your specified") -> Trouble.Credit
                    message.lowercase().let { "web search" in it && "enabled" in it } -> Trouble.NoSearch
                    else -> Trouble.Unread
                }
                "request_too_large" -> Trouble.Unread
                else -> when (status) {
                    401, 403 -> Trouble.Key
                    402 -> Trouble.Credit
                    429 -> Trouble.Busy
                    else -> Trouble.Service
                }
            }
        }
    }
}
