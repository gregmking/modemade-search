package com.gregmking.modemade.search

import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** With answers recorded from Perplexity. */
class PerplexityTest : ProviderTest() {
    override fun at(base: String, client: OkHttpClient): Provider = Perplexity(base, client) { if (it.size == 2) listOf(byteArrayOf(5), byteArrayOf(6)) else throw IllegalStateException() }
    override val whole = recorded("first")
    private val end = "data: {\"type\":\"response.completed\"}\n\n"

    @Test fun aRecordedAnswerIsReadWhole() {
        answer(whole)
        val found = ask()
        assertEquals(10, found.pages.size)
        assertEquals("science.nasa.gov", found.pages[0].site)
        assertTrue(found.text.startsWith("The Quadrantids are best viewed from midnight to dawn"))
    }

    @Test fun whatIsSentIsWhatPerplexityExpects() {
        answer(whole)
        ask()
        val (request, body) = sent()
        assertEquals("/v1/agent", request.url.encodedPath)
        assertEquals("Bearer key", request.headers["Authorization"])
        assertEquals("fast", body.getString("effort"))
        assertEquals("Be brief", body.getString("instructions"))
        assertFalse(body.getBoolean("store"))
        assertTrue(body.getBoolean("stream"))
        assertEquals(listOf("user", "assistant", "user"), body.optJSONArray("input").objects.map { it.getString("role") })
        answer(whole)
        ask(Effort.Deeper)
        assertEquals("medium", sent().second.getString("effort"))
    }

    @Test fun eachRefusalIsToldApart() {
        answer("""{"error":{"type":"invalid_api_key"}}""", 401)
        assertEquals(Trouble.Key, trouble())
        answer("""{"error":{"type":"insufficient_quota"}}""", 401)
        assertEquals(Trouble.Credit, trouble())
        answer("""{"error":{"type":"insufficient_quota"}}""", 401)
        assertEquals(Trouble.Credit, checking())
        answer("", 402)
        assertEquals(Trouble.Credit, trouble())
        answer("data: {\"type\":\"response.failed\",\"response\":{\"error\":{\"code\":\"server_error\"}}}\n\n")
        assertEquals(Trouble.Service, trouble())
        answer("data: {\"type\":\"response.failed\",\"response\":{\"error\":{\"type\":\"token_rate_limit_exceeded\",\"code\":429}}}\n\n")
        assertEquals(Trouble.Busy, trouble())
        answer("data: {\"type\":\"response.failed\",\"response\":{\"error\":{\"code\":\"invalid_request\",\"message\":\"invalid request\"}}}\n\n")
        assertEquals(Trouble.Unread, trouble())
    }

    @Test fun pagesThatCannotBeOpenedAreLeftOut() {
        answer("""data: {"type":"response.reasoning.search_results","results":[{"id":1,"title":"A","url":"javascript:alert(1)"},{"id":2,"title":null,"url":"https://www.example.com/a"},{"title":"No id","url":"https://example.com"}]}""" + "\n\n" + end)
        assertEquals(listOf(Found.Pages(listOf(Page("web:2", "example.com/a", "https://www.example.com/a")))), ask())
    }

    @Test fun aPageThatWasOpenedIsCountedApart() {
        val event = """data: {"type":"response.reasoning.fetch_url_results","contents":[{"title":"A","url":"https://example.com/a"}]}""" + "\n\n"
        answer(event + event + end)
        assertEquals(listOf("page:1", "page:2"), ask().pages.map { it.id })
    }

    @Test fun whatWasAddedGoesAlongThePerplexityWay() {
        answer(whole)
        ask(talk = added)
        val content = sent().second.getJSONArray("input").objects.single().getJSONArray("content").objects
        assertEquals("data:image/jpeg;base64,AQI=", content[0].getString("image_url"))
        // A PDF as pictures of its pages.
        assertTrue(content[1].getString("text").startsWith("a \"b\".pdf, a PDF. Its 2 pages"))
        assertEquals(listOf("BQ==", "Bg=="), content.subList(2, 4).map { it.getString("image_url").substringAfter("base64,") })
        assertEquals("c.txt:\n\nMilk", content[4].getString("text"))
        assertEquals(listOf("input_image", "input_text", "input_image", "input_image", "input_text", "input_text"), content.map { it.getString("type") })
        assertEquals("What is this?", content[5].getString("text"))
    }

    @Test fun aPdfThatCannotBeDrawnSaysSo() {
        val torn = listOf(Said(true, "What is this?", listOf(Attachment("a.pdf", Kind.Pdf, byteArrayOf(1)))))
        assertEquals(Trouble.Unread, try { ask(talk = torn); null } catch (e: Refused) { e.trouble })
    }
}
