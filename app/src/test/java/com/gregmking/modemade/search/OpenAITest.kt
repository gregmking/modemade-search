package com.gregmking.modemade.search

import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** With answers written after OpenAI's documentation. */
class OpenAITest : ProviderTest() {
    override fun at(base: String, client: OkHttpClient): Provider = OpenAI(base, client)
    private fun event(type: String, more: String = "") = "event: response.$type\ndata: {\"type\":\"response.$type\"$more}\n\n"
    private fun said(vararg pieces: String, phase: String = "final_answer", status: String = "completed") = event("output_item.added", ""","item":{"type":"message","phase":"$phase"}""") +
        pieces.joinToString("") { event("output_text.delta", ""","delta":${JSONObject.quote(it)}""") } + event("output_item.done", ""","item":{"type":"message","status":"$status"}""")
    private fun search(vararg urls: String) = event("output_item.added", ""","item":{"type":"web_search_call"}""") +
        event("output_item.done", ""","item":{"type":"web_search_call","action":{"type":"search","sources":${JSONArray(urls.map { JSONObject().put("type", "url").put("url", it) })}}}""")
    private val a = "https://www.a.example/x?utm_source=openai"
    private val end = event("completed")
    override val whole = event("created") + search("https://www.a.example/x") + said("Yes.\n\nIt is ([a.example]($a)).") + end

    private fun read(vararg pieces: String): String { answer(search() + said(*pieces) + end); return ask().text }

    @Test fun aNoteIsNotPartOfTheAnswer() {
        answer(said("I'll look it up.", phase = "commentary") + whole)
        assertEquals("Yes.\n\nIt is [web:1].", ask().text)
    }

    @Test fun aPageIsOneWithItsTitleOnceThatIsKnown() {
        answer(search("https://www.a.example/x") + said("It is ([a.example]($a)).") + event("output_text.annotation.added", ""","annotation":{"type":"url_citation","title":"All about A","url":"$a"}""") +
            event("output_text.annotation.added", ""","annotation":{"type":"url_citation","title":"$a","url":"$a"}""") + end)
        assertEquals(listOf(Page("web:1", "a.example/x", "https://www.a.example/x"), Page("web:1", "All about A", "https://www.a.example/x")), ask().pages)
    }

    @Test fun linksBecomeMarksHoweverTheyArrive() {
        val text = "One ([a.example]($a), [b.example](https://b.example/y_(z))). See [the guide](https://c.example \"C\") (or not) [x] and f(x)."
        val expected = "One [web:1][web:2]. See the guide[web:3] (or not) [x] and f(x)."
        assertEquals(expected, read(text))
        assertEquals(expected, read(*text.map { it.toString() }.toTypedArray()))
        for (size in 2..40) assertEquals(expected, read(*text.chunked(size).toTypedArray()))
    }

    /** What came at the end, and what only looks like a link. */
    private fun both(expected: String, text: String) {
        assertEquals(expected, read(text))
        assertEquals(expected, read(*text.map { it.toString() }.toTypedArray()))
    }

    @Test fun aLinkOnANumberOrWithBracketsInItIsOneToo() {
        both("So[web:1] it has 42[web:1] seats.", "So[[1]](https://a.example) it has [42](https://a.example) seats.")
        both("The World Health Organization (WHO[web:1]) says.", "The World Health Organization ([WHO](https://a.example/x)) says.")
        both("So[web:1] (or not).", "So[[1]](https://a.example)(or not).")
        both("So [web:1].", "So ([a.example](https://news.a.example/x)).")
        both("So [web:1] [web:2], yes[web:1].\n\n[web:1]", "So [[1]](https://a.example) [[1]](https://a.example) [[2]](https://b.example), yes[[1]](https://a.example).\n\n[[1]](https://a.example)")
        both("So [web:1], yes", "So [[1]](https://a.example) [[1]](https://a.example), yes")
        both("So [web:1]  \nNext", "So [[1]](https://a.example)  \nNext")
        "[it](https://a.example/x \"${"a".repeat(400)}\")".let { both(it, it) }
        both("(" + "[web:1]" + ")", "(" + "[a.example](https://a.example/x) ".repeat(25).trim() + ")")
        both("See the [PDF] guide[web:1].", "See [the [PDF] guide](https://a.example/x).")
        both("A (b) [c] [d](e) (", "A (b) [c] [d](e) (")
        both("[](int a, int b) sorts [web:1].", "[](int a, int b) sorts ([a.example](https://a.example/x)).")
    }

    @Test fun aLinkInCodeIsCode() {
        both("Write `[text](https://a.example)`, 5` long\nIt is [web:1]", "Write `[text](https://a.example)`, 5` long\nIt is ([a.example](https://a.example))")
        both("Type ``` to start.\n\nMore [web:1].", "Type ``` to start.\n\nMore ([b.example](https://b.example/y)).")
        both("```adb devices```\n\nA [web:1].\n\n```\ncode\n```\n\nB [web:1].", "```adb devices```\n\nA ([a.example](https://a.example/x)).\n\n```\ncode\n```\n\nB ([a.example](https://a.example/x)).")
        both("````\n[t](https://a.example)\n`````\nIt is [web:1]", "````\n[t](https://a.example)\n`````\nIt is [a.example](https://a.example)")
        both("```\n[t](https://a.example)\n```\nIt is [web:1]", "```\n[t](https://a.example)\n```\nIt is [a.example](https://a.example)")
    }

    @Test fun withoutASearchALinkIsNoSource() {
        answer(said("See [the guide](https://a.example).") + end)
        assertEquals(listOf(Found.Text("See [the guide](https://a.example).")), ask())
    }

    @Test(timeout = 20_000) fun whateverAPageLedItToWriteIsReadInNoTime() {
        for (text in listOf("(" + "[a](https://a.example)  ".repeat(200) + "and more", "[x](https://h/" + "(aaaaaaaaaa".repeat(500) + "))", "([".repeat(3000), "[x](https://a.example/" + "a".repeat(9000) + ")")) {
            read(text)
            read(*text.chunked(7).toTypedArray())
        }
    }

    @Test fun whatWasCitedStaysWhenItSearchesAgain() {
        answer(search() + said("It is ([a.example]($a)). Let me check.") + search() + said("And so on.") + end)
        assertEquals("It is [web:1]\n\nAnd so on.", ask().text)
    }

    @Test fun halfALinkIsLeftOutOfAnAnswerCutShort() {
        answer(search() + said("In [0, 1) and so on, it is ([a.example]($a), [b.exam", status = "incomplete") + event("incomplete"))
        assertEquals("In [0, 1) and so on, it is [web:1]", ask().text)
        answer(said("It is so [0, 1) and on", status = "incomplete") + event("incomplete"))
        assertEquals("It is so [0, 1) and on", ask().text)
        answer(search() + said("It is so ([a.exam", status = "incomplete") + event("incomplete", ""","response":{"incomplete_details":{"reason":"max_output_tokens"}}"""))
        assertEquals("It is so ", ask().text)
        answer(said("It is") + event("incomplete", ""","response":{"incomplete_details":{"reason":"content_filter"}}"""))
        assertEquals(Trouble.Declined, trouble())
    }

    @Test fun whatIsSentIsWhatItExpects() {
        answer(whole)
        ask()
        val (request, body) = sent()
        assertEquals("/v1/responses", request.url.encodedPath)
        assertEquals("medium" to 4, body.getJSONObject("reasoning").getString("effort") to body.getInt("max_tool_calls"))
        assertFalse(body.getBoolean("store"))
        assertEquals(listOf(null, "final_answer", null), body.getJSONArray("input").objects.map { it.text("phase") })
        answer(whole)
        ask(Effort.Deeper, talk = added)
        val deeper = sent().second
        assertEquals("high" to 12, deeper.getJSONObject("reasoning").getString("effort") to deeper.getInt("max_tool_calls"))
        val pdf = deeper.getJSONArray("input").objects.single().getJSONArray("content").objects[1]
        assertEquals("a \"b\".pdf" to "data:application/pdf;base64,AwQ=", pdf.getString("filename") to pdf.getString("file_data"))
    }

    @Test fun eachRefusalIsToldApart() {
        fun error(code: String) = """{"error":{"type":"t","code":"$code","message":"m"}}"""
        fun means(expected: Trouble, code: Int, body: String) { answer(body, code); assertEquals(body, expected, trouble()) }
        means(Trouble.Key, 401, error("invalid_api_key"))
        means(Trouble.Credit, 429, error("credit_balance_exhausted"))
        means(Trouble.Declined, 400, error("invalid_prompt"))
        answer(event("failed", ""","response":{"error":{"code":"invalid_image_format"}}"""))
        assertEquals(Trouble.Unread, trouble())
        means(Trouble.Unread, 400, error("context_length_exceeded"))
        means(Trouble.Service, 503, error("server_is_overloaded"))
        answer(event("failed", ""","response":{"error":{"code":"rate_limit_exceeded"}}"""))
        assertEquals(Trouble.Busy, trouble())
        answer("data: {\"error\":{\"code\":\"insufficient_quota\"}}\n\n")
        assertEquals(Trouble.Credit, trouble())
        answer("data: {\"type\":\"error\",\"code\":\"insufficient_quota\"}\n\n")
        assertEquals(Trouble.Credit, trouble())
    }
}
