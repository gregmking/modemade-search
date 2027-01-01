package com.gregmking.modemade.search

import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** With answers written after SpaceXSI's documentation. */
class GrokTest : ProviderTest() {
    override fun at(base: String, client: OkHttpClient): Provider = Grok(base, client) { listOf(byteArrayOf(5), byteArrayOf(6)) }
    override val whole = recorded("grok").substringBefore("data: [DONE]")
    override val keyPath = "/v1/api-key"

    @Test fun linksBecomeMarksAndNotesBeforeASearchGo() {
        answer(recorded("grok"))
        val found = ask()
        assertEquals("Leaves stop making chlorophyll.\n\nThe green fades[web:1][web:3]. Cool nights help.", found.text)
        assertEquals(listOf("woodlandnotes.example/autumn/why-leaves-turn", "leafreport.example", "treejournal.example/red_(leaf)"), found.pages.map { it.title })
        assertEquals(Found.Credit(R.string.grok_credit), found.first())
    }

    @Test fun whatIsSentIsWhatItExpects() {
        answer(whole)
        ask(talk = added)
        val (request, body) = sent()
        assertEquals("/v1/responses", request.url.encodedPath)
        assertEquals("low", body.getJSONObject("reasoning").getString("effort"))
        assertEquals(3, body.getInt("max_turns"))
        assertFalse(body.getBoolean("store"))
        assertEquals(listOf("web_search"), body.getJSONArray("tools").objects.map { it.getString("type") })
        assertEquals(listOf("input_image", "input_text", "input_image", "input_image", "input_text", "input_text"), body.getJSONArray("input").objects.single().getJSONArray("content").objects.map { it.getString("type") })
        answer(whole)
        assertEquals(1, ask(Effort.Deeper).count { it is Found.Credit })
        sent().second.let { assertEquals("high" to 10, it.getJSONObject("reasoning").getString("effort") to it.getInt("max_turns")) }
    }

    @Test fun eachRefusalIsToldApart() {
        fun means(expected: Trouble, code: Int, body: String) { answer(body, code); assertEquals(body, expected, trouble()) }
        means(Trouble.Key, 400, """{"code":"invalid-argument","error":"Incorrect API key provided"}""")
        means(Trouble.Key, 401, "")
        means(Trouble.Credit, 403, """{"code":"permission-denied","error":"Your team has no credits left"}""")
        means(Trouble.Declined, 403, """{"code":"permission-denied","error":"Content violates usage guidelines."}""")
        means(Trouble.Declined, 400, """{"error":"Blocked by the content policy"}""")
        means(Trouble.Credit, 402, "")
        means(Trouble.Credit, 429, """{"error":"Your team reached its monthly spending limit"}""")
        means(Trouble.Unread, 422, """{"error":"Failed to deserialize"}""")
        means(Trouble.Service, 503, "")
        for (off in listOf("api_key_blocked", "api_key_disabled", "team_blocked")) {
            answer("""{"$off":true}""")
            assertEquals(Trouble.Key, checking())
        }
        val busy = """{"code":"resource-exhausted","error":"Too many requests for this API key"}"""
        answer(busy, 429, "Retry-After" to "1")
        answer(busy, 429, "Retry-After" to "1")
        assertEquals(Trouble.Busy, trouble())
        answer("data: {\"type\":\"error\",\"code\":\"resource-exhausted\",\"message\":\"Too many requests\"}\n\n")
        assertEquals(Trouble.Busy, trouble())
    }
}
