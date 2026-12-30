package com.gregmking.modemade.search

import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketTimeoutException
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okio.Buffer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

internal fun recorded(name: String) = PerplexityTest::class.java.getResource("/$name.sse")!!.readText()

/** Against answers recorded from Perplexity, played back by a server on this machine. */
@RunWith(RobolectricTestRunner::class)
class PerplexityTest {
    private val server = MockWebServer()
    private val perplexity by lazy { Perplexity(server.url("").toString().trimEnd('/')) }

    @Before fun start() = server.start()
    @After fun stop() = server.close()

    private fun answer(body: String, code: Int = 200, vararg headers: Pair<String, String>) =
        server.enqueue(MockResponse.Builder().code(code).body(body).apply { headers.forEach { (name, value) -> addHeader(name, value) } }.build())

    private fun ask() = runBlocking { perplexity.ask("key", listOf(Said(true, "When?"), Said(false, "Soon."), Said(true, "How soon?")), "Be brief", Effort.First).toList() }

    private fun trouble(): Trouble = try { ask(); throw AssertionError("answered") } catch (e: IOException) { Trouble.of(e) }

    @Test fun aRecordedAnswerIsReadWhole() {
        answer(recorded("first"))
        val found = ask()
        val pages = found.filterIsInstance<Found.Pages>().flatMap { it.pages }
        assertEquals(10, pages.size)
        assertEquals("science.nasa.gov", pages[0].site)
        assertTrue(found.filterIsInstance<Found.Text>().joinToString("") { it.text }.startsWith("The Quadrantids are best viewed from midnight to dawn"))
    }

    @Test fun whatIsSentIsWhatPerplexityExpects() {
        answer(recorded("first"))
        ask()
        val request = server.takeRequest()
        val body = JSONObject(request.body!!.utf8())
        assertEquals("/v1/agent", request.url.encodedPath)
        assertEquals("Bearer key", request.headers["Authorization"])
        assertEquals("fast", body.getString("effort"))
        assertEquals("Be brief", body.getString("instructions"))
        assertFalse(body.getBoolean("store"))
        assertTrue(body.getBoolean("stream"))
        val talk = body.getJSONArray("input")
        assertEquals(listOf("user", "assistant", "user"), (0 until talk.length()).map { talk.getJSONObject(it).getString("role") })
    }

    @Test fun anAnswerThatBreaksOffIsNotTakenForAWholeOne() {
        answer(recorded("first").substringBefore("event: response.output_text.done"))
        assertEquals(Trouble.Offline, trouble())
    }

    @Test fun eachRefusalIsToldApart() {
        answer("""{"error":{"type":"invalid_api_key"}}""", 401)
        assertEquals(Trouble.Key, trouble())
        answer("""{"error":{"type":"insufficient_quota"}}""", 401)
        assertEquals(Trouble.Credit, trouble())
        answer("", 402)
        assertEquals(Trouble.Credit, trouble())
        answer("<html>", 500)
        assertEquals(Trouble.Service, trouble())
        answer("", 429, "Retry-After" to "30")
        assertEquals(Trouble.Busy, trouble())
        answer("data: {\"type\":\"response.failed\",\"response\":{\"error\":{\"code\":\"server_error\"}}}\n\n")
        assertEquals(Trouble.Service, trouble())
    }

    @Test fun aMomentTooSoonIsTriedOnceMore() {
        answer("", 429, "Retry-After" to "1")
        answer(recorded("first"))
        assertTrue(ask().isNotEmpty())
        answer("", 429, "Retry-After" to "1")
        answer("", 429, "Retry-After" to "1")
        assertEquals(Trouble.Busy, trouble())
    }

    @Test fun noConnectionIsOffline() {
        server.close()
        assertEquals(Trouble.Offline, trouble())
    }

    @Test fun whoStopsListeningEndsTheCall() = runBlocking {
        server.enqueue(MockResponse.Builder().body(recorded("first")).throttleBody(2000, 1, TimeUnit.SECONDS).build())
        val from = System.nanoTime()
        perplexity.ask("key", listOf(Said(true, "When?")), "", Effort.First).first()
        assertTrue(System.nanoTime() - from < 10_000_000_000)
    }

    @Test fun aKeyIsCheckedWithoutASearch() = runBlocking {
        answer("{}")
        assertTrue(perplexity.accepts("key"))
        assertEquals("/v1/models", server.takeRequest().url.encodedPath)
        answer("""{"error":{"type":"invalid_api_key"}}""", 401)
        assertFalse(perplexity.accepts("key"))
        answer("", 500)
        try { perplexity.accepts("key"); fail() } catch (_: PerplexityError) { }
    }

    @Test fun pagesThatCannotBeOpenedAreLeftOut() {
        val found = mutableListOf<Found>()
        val event = """{"type":"response.reasoning.search_results","results":[{"id":1,"title":"A","url":"javascript:alert(1)"},{"id":2,"title":null,"url":"https://www.example.com/a"},{"title":"No id","url":"https://example.com"}]}"""
        readEvents(Buffer().writeUtf8("data: $event\n\ndata: {\"type\":\"response.completed\"}\n\n")) { found += it }
        assertEquals(listOf(Found.Pages(listOf(Page("web:2", "example.com", "https://www.example.com/a")))), found)
    }

    @Test fun theInstructionsNameTheDayAndKeepTheRulesOverAnyWish() {
        val text = instructions(ZonedDateTime.parse("2026-12-30T07:50:00-05:00[America/New_York]"), "Use metric.")
        assertTrue("Today is Wednesday, December 30, 2026. The local time is 07:50, time zone America/New_York." in text)
        assertTrue(text.endsWith("Use metric."))
        assertFalse("own instructions" in instructions(ZonedDateTime.now(), " "))
    }

    @Test fun aPageThatWasOpenedIsCountedApart() {
        val found = mutableListOf<Found>()
        val event = """{"type":"response.reasoning.fetch_url_results","contents":[{"title":"A","url":"https://example.com/a"}]}"""
        readEvents(Buffer().writeUtf8("data: $event\n\ndata: $event\n\ndata: {\"type\":\"response.completed\"}\n\n")) { found += it }
        assertEquals(listOf("page:1", "page:2"), found.flatMap { (it as Found.Pages).pages }.map { it.id })
    }

    @Test fun aKeyThatCannotBeSentIsRefused() = runBlocking {
        for (key in listOf("a\nb", "a\u200bb", "a\u00a0b")) {
            assertFalse(perplexity.accepts(key))
            try { perplexity.ask(key, listOf(Said(true, "When?")), "", Effort.First).toList(); fail() } catch (e: IOException) { assertEquals(Trouble.Key, Trouble.of(e)) }
        }
        answer("{}")
        assertTrue(perplexity.accepts(" key\n"))
        assertEquals("Bearer key", server.takeRequest().headers["Authorization"])
    }

    @Test fun troubleInsideTheStreamIsToldApart() {
        answer("data: {\"type\":\"response.failed\",\"response\":{\"error\":{\"type\":\"token_rate_limit_exceeded\",\"code\":429}}}\n\n")
        assertEquals(Trouble.Busy, trouble())
        answer("data: upstream error\n\n")
        assertEquals(Trouble.Service, trouble())
    }

    @Test fun tooLongToConnectIsOfflineAndTooLongToAnswerIsNot() = runBlocking {
        val sockets = object : SocketFactory() {
            override fun createSocket() = object : Socket() {
                override fun connect(endpoint: SocketAddress?, timeout: Int) = throw SocketTimeoutException()
            }
            override fun createSocket(host: String?, port: Int) = createSocket()
            override fun createSocket(host: String?, port: Int, local: InetAddress?, localPort: Int) = createSocket()
            override fun createSocket(host: InetAddress?, port: Int) = createSocket()
            override fun createSocket(host: InetAddress?, port: Int, local: InetAddress?, localPort: Int) = createSocket()
        }
        val base = server.url("").toString().trimEnd('/')
        suspend fun trouble(client: OkHttpClient) = try { Perplexity(base, client).accepts("key"); throw AssertionError("answered") } catch (e: IOException) { Trouble.of(e) }
        assertEquals(Trouble.Offline, trouble(OkHttpClient.Builder().socketFactory(sockets).build()))
        // Nothing is queued, so the server takes the call and never answers.
        assertEquals(Trouble.Service, trouble(OkHttpClient.Builder().readTimeout(200, TimeUnit.MILLISECONDS).retryOnConnectionFailure(false).build()))
    }
}
