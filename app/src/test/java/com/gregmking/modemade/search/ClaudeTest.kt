package com.gregmking.modemade.search

import com.gregmking.modemade.design.api.AnswerBlock
import okhttp3.OkHttpClient
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** With events written after Anthropic's documentation. None of them was recorded. */
class ClaudeTest : ProviderTest() {
    override fun at(base: String, client: OkHttpClient): Provider = Claude(base, client)

    private var index = 0
    private fun event(json: String) = "event: ${JSONObject(json).getString("type")}\ndata: $json\n\n"
    private fun block(start: String, vararg deltas: String) = event("""{"type":"content_block_start","index":$index,"content_block":$start}""") +
        deltas.joinToString("") { event("""{"type":"content_block_delta","index":$index,"delta":$it}""") } +
        event("""{"type":"content_block_stop","index":${index++}}""")
    private fun cite(site: String) = """{"type":"citations_delta","citation":{"type":"web_search_result_location","url":"https://$site.example/","title":"$site","cited_text":"…","encrypted_index":"i"}}"""
    private fun text(vararg pieces: String, cited: List<String> = emptyList()) =
        block("""{"type":"text","text":""}""", *cited.map(::cite).toTypedArray(), *pieces.map { """{"type":"text_delta","text":${JSONObject.quote(it)}}""" }.toTypedArray())
    private fun search(vararg sites: String): String {
        val id = "s$index"
        return block("""{"type":"server_tool_use","id":"$id","name":"web_search","input":{}}""", """{"type":"input_json_delta","partial_json":""}""", """{"type":"input_json_delta","partial_json":"{\"query\":"}""", """{"type":"input_json_delta","partial_json":"\"when\"}"}""") +
            block("""{"type":"web_search_tool_result","tool_use_id":"$id","content":[${sites.joinToString { """{"type":"web_search_result","url":"https://$it.example/","title":"$it","encrypted_content":"c"}""" }}]}""")
    }
    private val thinking get() = block("""{"type":"thinking","thinking":"","signature":""}""", """{"type":"signature_delta","signature":"sig"}""")
    private fun message(vararg blocks: String, stop: String = "end_turn") = event("""{"type":"message_start","message":{"id":"m","content":[]}}""") + event("""{"type":"ping"}""") + blocks.joinToString("") +
        event("""{"type":"message_delta","delta":{"stop_reason":"$stop","stop_sequence":null},"usage":{"output_tokens":9}}""") + event("""{"type":"message_stop"}""")

    override val whole = message(thinking, text("I'll look that up."), search("a", "b"), text("Soon.\n\nIt is "), text("near", cited = listOf("b")), text("."))

    @Test fun marksComeAfterWhatIsCitedAndNotesBeforeASearchGo() {
        answer(whole)
        val found = ask()
        assertEquals(listOf(Page("web:1", "a", "https://a.example/"), Page("web:2", "b", "https://b.example/")), found.pages)
        assertEquals("Soon.\n\nIt is near[web:2].", found.text)
    }

    @Test fun aMarkGoesBeforeTheSpaceAtTheEnd() {
        answer(message(search("a", "b"), text("- One.\n", cited = listOf("a", "b", "a")), text("- Two.", cited = listOf("b")), text("\n")))
        assertEquals("- One.[web:1][web:2]\n- Two.[web:2]", ask().text)
    }

    @Test fun aMarkStaysInItsTable() {
        answer(message(search("a"), text("Yes.\n\n| A | B |\n|---|---|\n"), text("| 1 | 2 |", cited = listOf("a")), text("\n| 3 | 4 |")))
        val text = ask().text
        assertTrue(text, "| 1 | 2[web:1] |\n| 3 | 4" in text)
        assertEquals("A   B\n1   2\n3   4", (answerBlocks(text, lead = true) { null }.last() as AnswerBlock.Plain).text)
    }

    @Test fun whatWasCitedStaysWhenItSearchesAgain() {
        answer(message(search("a"), text("Soon.\n\n"), text("It is near.", cited = listOf("a")), text(" Let me check."), search("a", "c"), text("And far.", cited = listOf("c"))))
        val found = ask()
        assertEquals("Soon.\n\nIt is near.[web:1]\n\nAnd far.[web:2]", found.text)
        assertEquals(listOf("web:1", "web:2"), found.pages.map { it.id })
    }

    @Test fun whatIsSentIsWhatAnthropicExpects() {
        answer(whole)
        ask()
        val (request, body) = sent()
        assertEquals("/v1/messages", request.url.encodedPath)
        assertEquals("Bearer key", request.headers["Authorization"])
        assertEquals("2026-10-21", request.headers["anthropic-version"])
        assertEquals("server-side-fallback-2026-07-01", request.headers["anthropic-beta"])
        assertEquals("claude-sonnet-5-6", body.getString("model"))
        assertEquals("Be brief", body.getString("system"))
        assertEquals("default", body.getString("fallbacks"))
        assertTrue(body.getBoolean("stream"))
        assertEquals(listOf("user" to "When?", "assistant" to "Soon.", "user" to "How soon?"), body.optJSONArray("messages").objects.map { it.getString("role") to it.getString("content") })
        fun JSONObject.look() = getJSONObject("output_config").getString("effort") to optJSONArray("tools").objects.single().getInt("max_uses")
        assertEquals("medium" to 3, body.look())
        answer(whole)
        ask(Effort.Deeper)
        assertEquals("high" to 8, sent().second.look())
    }

    @Test fun aPausedSearchGoesOnWithEverythingItHad() {
        answer(message(thinking, search("a"), text("Soon.", cited = listOf("a")), stop = "pause_turn"))
        answer(message(search("b"), text("Or later.", cited = listOf("b"))))
        val found = ask()
        assertEquals("Soon.[web:1]\n\nOr later.[web:2]", found.text)
        assertEquals(listOf("web:1", "web:2"), found.pages.map { it.id })
        sent()
        val messages = sent().second.optJSONArray("messages").objects
        assertEquals(4, messages.size)
        val (thought, searched, results, said) = messages.last().optJSONArray("content").objects
        assertEquals("assistant", messages.last().getString("role"))
        assertEquals("sig", thought.getString("signature"))
        assertEquals("when", searched.getJSONObject("input").getString("query"))
        assertEquals("c", results.optJSONArray("content").objects.single().getString("encrypted_content"))
        assertEquals("Soon.", said.getString("text"))
        assertEquals("https://a.example/", said.optJSONArray("citations").objects.single().getString("url"))
    }

    @Test fun aSearchThatKeepsPausingEnds() {
        repeat(3) { answer(message(search("a"), stop = "pause_turn")) }
        assertEquals(Trouble.Service, trouble())
        assertEquals(3, server.requestCount)
    }

    @Test fun anotherModelGoesOnFromWhatThereIs() {
        answer(message(text("It is "), block("""{"type":"fallback","from":{"model":"claude-sonnet-5-6"},"to":{"model":"claude-sonnet-5"}}"""), text("near.")))
        assertEquals("It is near.", ask().text)
        answer(message(text("It is near."), block("""{"type":"fallback"}"""), search("a"), text("Very.")))
        assertEquals("It is near.\n\nVery.", ask().text)
    }

    @Test fun afterAnotherModelTookOverOnlyWhatItMayReadIsSentBack() {
        answer(message(thinking, search("a"), block("""{"type":"server_tool_use","id":"open","name":"web_search","input":{}}"""), block("""{"type":"fallback"}"""), thinking, text("Soon."), stop = "pause_turn"))
        answer(message(text(" Very.")))
        assertEquals("Soon. Very.", ask().text)
        sent()
        assertEquals(listOf("server_tool_use", "web_search_tool_result", "fallback", "thinking", "text"),
            sent().second.optJSONArray("messages").objects.last().optJSONArray("content").objects.map { it.getString("type") })
    }

    @Test fun anAnswerCutShortByLengthIsStillOne() {
        answer(message(text("It is near"), stop = "max_tokens"))
        assertEquals("It is near", ask().text)
    }

    @Test fun aSearchThatFailsIsNotTheEnd() {
        answer(message(block("""{"type":"web_search_tool_result","tool_use_id":"s","content":{"type":"web_search_tool_result_error","error_code":"max_uses_exceeded"}}"""), text("It is near.")))
        assertEquals(listOf(Found.Text("It is near.")), ask())
    }

    private fun error(type: String, message: String = "", more: String = "") = """{"type":"error","error":{"type":"$type","message":"$message"$more},"request_id":"r"}"""

    @Test fun eachRefusalIsToldApart() {
        fun means(expected: Trouble, code: Int, body: String) {
            answer(body, code)
            assertEquals(body, expected, trouble())
        }
        means(Trouble.Key, 401, error("authentication_error"))
        means(Trouble.Key, 403, error("permission_error"))
        means(Trouble.Credit, 402, error("billing_error"))
        means(Trouble.Credit, 400, error("invalid_request_error", "Your credit balance is too low to access the Anthropic API."))
        means(Trouble.Credit, 400, error("invalid_request_error", "You have reached your specified workspace API usage limits."))
        // Waiting a second wouldn't help, so it isn't tried again.
        means(Trouble.Credit, 429, error("rate_limit_error", "You have reached your API usage limits", ""","details":{"error_code":"enforced_spend_limit_reached"}"""))
        assertEquals(6, server.requestCount)
        means(Trouble.NoSearch, 400, error("invalid_request_error", "Web search is not enabled for this organization."))
        means(Trouble.Unread, 400, error("invalid_request_error", "Could not process image"))
        means(Trouble.Unread, 413, error("request_too_large"))
        means(Trouble.Service, 200, event(error("overloaded_error")))
        means(Trouble.Busy, 200, event(error("rate_limit_error")))
        means(Trouble.Declined, 200, message(text("It is"), stop = "refusal"))
    }

    @Test fun aServerThatIsOverloadedIsAskedOnceMore() {
        answer(error("overloaded_error"), 529)
        answer(whole)
        assertFalse(ask().isEmpty())
    }

    @Test fun whatWasAddedGoesAlongTheClaudeWay() {
        answer(whole)
        ask(talk = added)
        val content = sent().second.getJSONArray("messages").objects.single().getJSONArray("content").objects
        assertEquals(listOf("image", "document", "document", "text"), content.map { it.getString("type") })
        val sources = content.dropLast(1).map { it.getJSONObject("source") }
        assertEquals(listOf("base64 image/jpeg AQI=", "base64 application/pdf AwQ=", "text text/plain Milk"), sources.map { "${it.getString("type")} ${it.getString("media_type")} ${it.getString("data")}" })
        assertEquals("a \"b\".pdf", content[1].getString("title"))
        assertEquals("What is this?", content[3].getString("text"))
    }
}
