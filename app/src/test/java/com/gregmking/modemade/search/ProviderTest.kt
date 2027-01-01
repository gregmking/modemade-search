package com.gregmking.modemade.search

import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

internal fun recorded(name: String) = ProviderTest::class.java.getResource("/$name.sse")!!.readText()

/** What every provider has to do, against answers played back by a server on this machine. */
@RunWith(RobolectricTestRunner::class)
abstract class ProviderTest {
    protected val server = MockWebServer()
    private val base by lazy { server.url("").toString().trimEnd('/') }
    private val provider by lazy { at(base, Connection.Client) }

    internal abstract fun at(base: String, client: OkHttpClient): Provider
    /** An answer from its start to its end. */
    protected abstract val whole: String
    /** Where a key is checked. */
    protected open val keyPath = "/v1/models"

    @Before fun start() = server.start()
    @After fun stop() = server.close()

    protected fun answer(body: String, code: Int = 200, vararg headers: Pair<String, String>) =
        server.enqueue(MockResponse.Builder().code(code).body(body).apply { headers.forEach { (name, value) -> addHeader(name, value) } }.build())

    internal fun ask(effort: Effort = Effort.First, key: String = "key", talk: List<Said> = listOf(Said(true, "When?"), Said(false, "Soon."), Said(true, "How soon?"))): List<Found> =
        runBlocking { provider.ask(key, talk, "Be brief", effort).toList() }

    internal val added get() = listOf(Said(true, "What is this?", listOf(Attachment("Photo", Kind.Photo, byteArrayOf(1, 2)), Attachment("a \"b\".pdf", Kind.Pdf, byteArrayOf(3, 4)), Attachment("c.txt", Kind.Text, "Milk".toByteArray()))))

    protected fun sent() = server.takeRequest().let { it to JSONObject(it.body!!.utf8()) }

    private fun failure(act: () -> Unit): Trouble = try { act(); throw AssertionError("it worked") } catch (e: IOException) { Trouble.of(e) }
    protected fun trouble() = failure { ask() }
    protected fun checking(key: String = "key") = failure { runBlocking { provider.check(key) } }

    @Test fun anAnswerThatBreaksOffIsNotTakenForAWholeOne() {
        answer(whole.dropLast(whole.length / 4))
        assertEquals(Trouble.Offline, trouble())
    }

    @Test fun whatCannotBeReadIsNotAnAnswer() {
        answer("data: upstream error\n\n")
        assertEquals(Trouble.Service, trouble())
        answer("<html>", 500)
        assertEquals(Trouble.Service, trouble())
    }

    @Test fun aMomentTooSoonIsTriedOnceMore() {
        answer("", 429, "Retry-After" to "1")
        answer(whole)
        assertTrue(ask().text.isNotEmpty())
        answer("", 429, "Retry-After" to "1")
        answer("", 429, "Retry-After" to "1")
        assertEquals(Trouble.Busy, trouble())
        val before = server.requestCount
        answer("", 429, "Retry-After" to "30")
        assertEquals(Trouble.Busy, trouble())
        assertEquals(before + 1, server.requestCount)
    }

    @Test fun theTimeForAnAnswerIsForAllOfIt() {
        val connection = Connection(base, OkHttpClient()) { _, _ -> Trouble.Service }
        repeat(9) { server.enqueue(MockResponse.Builder().body("data: {}\n\n").headersDelay(400, TimeUnit.MILLISECONDS).build()) }
        val from = System.nanoTime()
        assertEquals(Trouble.Service, failure { runBlocking { connection.listen(silence = 5, whole = 1) { while (true) send("/", "key", JSONObject()) { true } }.toList() } })
        assertTrue(System.nanoTime() - from < 3_000_000_000)
    }

    @Test fun noConnectionIsOffline() {
        server.close()
        assertEquals(Trouble.Offline, trouble())
    }

    @Test fun whoStopsListeningEndsTheCall() = runBlocking {
        server.enqueue(MockResponse.Builder().body(whole + " ".repeat(20_000)).throttleBody(whole.length / 2L, 1, TimeUnit.SECONDS).build())
        val from = System.nanoTime()
        provider.ask("key", listOf(Said(true, "When?")), "", Effort.First).first { it is Found.Text || it is Found.Pages }
        assertEquals(1, server.requestCount)
        assertTrue(System.nanoTime() - from < 10_000_000_000)
    }

    @Test fun aKeyIsCheckedWithoutASearch() = runBlocking {
        answer("{}")
        provider.check("key")
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals(keyPath, request.url.encodedPath)
        assertEquals("Bearer key", request.headers["Authorization"])
        answer("", 401)
        assertEquals(Trouble.Key, checking())
        answer("", 500)
        assertEquals(Trouble.Service, checking())
        answer("", 429)
        assertEquals(Trouble.Busy, checking())
    }

    @Test fun aKeyThatCannotBeSentIsRefused() = runBlocking {
        for (key in listOf("", "a\nb", "a\u200bb", "a\u00a0b")) {
            assertEquals(Trouble.Key, checking(key))
            assertEquals(Trouble.Key, failure { ask(key = key) })
        }
        answer("{}")
        provider.check(" key\n")
        assertEquals("Bearer key", server.takeRequest().headers["Authorization"])
    }

    @Test fun tooLongToConnectIsOfflineAndTooLongToAnswerIsNot() {
        val sockets = object : SocketFactory() {
            override fun createSocket() = object : Socket() {
                override fun connect(endpoint: SocketAddress?, timeout: Int) = throw SocketTimeoutException()
            }
            override fun createSocket(host: String?, port: Int) = createSocket()
            override fun createSocket(host: String?, port: Int, local: InetAddress?, localPort: Int) = createSocket()
            override fun createSocket(host: InetAddress?, port: Int) = createSocket()
            override fun createSocket(host: InetAddress?, port: Int, local: InetAddress?, localPort: Int) = createSocket()
        }
        fun checking(client: OkHttpClient) = failure { runBlocking { at(base, client).check("key") } }
        assertEquals(Trouble.Offline, checking(OkHttpClient.Builder().socketFactory(sockets).build()))
        // Nothing is queued, so the server takes the call and never answers.
        assertEquals(Trouble.Service, checking(OkHttpClient.Builder().readTimeout(200, TimeUnit.MILLISECONDS).retryOnConnectionFailure(false).build()))
    }
}

internal val List<Found>.pages get() = filterIsInstance<Found.Pages>().flatMap { it.pages }

/** As the panel puts it together. */
internal val List<Found>.text get() = fold("") { text, it -> if (it is Found.Text) text + it.text else if (it is Found.Keep) text.take(it.length) else text }
