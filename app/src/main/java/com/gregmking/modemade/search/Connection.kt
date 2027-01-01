package com.gregmking.modemade.search

import android.util.JsonWriter
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import okhttp3.Call
import okhttp3.Connection as Socket
import okhttp3.EventListener
import okhttp3.Headers
import okhttp3.Headers.Companion.headersOf
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okio.Buffer
import okio.BufferedSink
import okio.BufferedSource
import okio.ForwardingSink
import okio.blackholeSink
import okio.buffer
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * The way to a provider's servers, and back. [headers] go along with everything, and [trouble] says what a status and the
 * error that came with it mean.
 */
internal class Connection(
    private val base: String,
    client: OkHttpClient,
    private val headers: Headers = headersOf(),
    private val trouble: (status: Int, error: JSONObject) -> Trouble,
) {
    private val client = client.newBuilder().eventListener(Notice).build()

    /** One question, which may take more than one [send]. */
    interface Asking {
        /** Sends [body] and reads the events that come back, until [onEvent] says that was the last. */
        suspend fun send(path: String, key: String, body: JSONObject, onEvent: (JSONObject) -> Boolean)
        fun found(found: Found)
    }

    /** What [ask] finds. It gives up after [silence] seconds without a word, and after [whole] seconds in all, however often it has to [Asking.send]. It ends when nobody listens any more. */
    fun listen(silence: Long, whole: Long, ask: suspend Asking.() -> Unit): Flow<Found> = callbackFlow {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(whole)
        val current = AtomicReference<Call>()
        val asking = object : Asking {
            private suspend fun open(request: Request): Response {
                val left = TimeUnit.NANOSECONDS.toMillis(end - System.nanoTime())
                // To OkHttp, none left would mean no limit.
                if (left <= 0) throw InterruptedIOException()
                val call = client.newBuilder().readTimeout(silence, TimeUnit.SECONDS).callTimeout(left, TimeUnit.MILLISECONDS).build().newCall(request)
                current.set(call)
                // Whoever stopped listening in the meantime has only cancelled the call before.
                currentCoroutineContext().ensureActive()
                return call.answer()
            }

            override suspend fun send(path: String, key: String, body: JSONObject, onEvent: (JSONObject) -> Boolean) {
                val request = request(path, key).header("Accept", "text/event-stream").post(JsonBody(body)).build()
                val response = try {
                    open(request)
                } catch (e: TooSoon) {
                    delay(e.wait * 1000)
                    open(request)
                }
                response.use { it.body.source().readEvents(onEvent) }
            }

            override fun found(found: Found) { trySend(found) }
        }
        launch(Dispatchers.IO) {
            try {
                asking.ask()
                close()
            } catch (e: IOException) {
                close((e as? TooSoon)?.cause ?: e)
            }
        }
        awaitClose { current.get()?.cancel() }
    }.buffer(Channel.UNLIMITED)

    /** Whether [path] can be had with this [key], and [works] with what it says. If not, it fails. */
    suspend fun check(path: String, key: String, works: (JSONObject) -> Boolean = { true }): Unit = runInterruptible(Dispatchers.IO) {
        try {
            client.newCall(request(path, key).build()).answer().use { if (!works(it.json())) throw Refused(Trouble.Key) }
        } catch (e: TooSoon) {
            throw e.cause
        }
    }

    private fun request(path: String, key: String): Request.Builder {
        // Without one, or with something pasted along that can't be sent, there is nothing to ask.
        val sent = key.trim()
        if (sent.isEmpty() || !sent.all { it in '!'..'~' }) throw Refused(Trouble.Key)
        return Request.Builder().url(base + path).headers(headers).header("Authorization", "Bearer $sent").tag(Reached::class.java, Reached())
    }

    private fun Call.answer(): Response = try {
        execute().orThrow()
    } catch (e: InterruptedIOException) {
        // Too long to connect is no connection. Too long to answer is up to them.
        throw if (request().tag(Reached::class.java)?.yes == true) e else ConnectException().initCause(e)
    }

    private fun Response.orThrow(): Response {
        if (isSuccessful) return this
        use {
            val told = json()
            // For some, the error is only words, and the rest stands beside it.
            val refused = Refused(trouble(code, told.optJSONObject("error") ?: told))
            // One question a second is all some accounts get.
            val wait = header("Retry-After")?.toLongOrNull() ?: 1
            throw if (code in Passing && refused.trouble != Trouble.Credit && wait in 0..3) TooSoon(wait, refused) else refused
        }
    }

    private fun Response.json() = try { JSONObject(body.string()) } catch (_: JSONException) { JSONObject() }

    /** Worth one more try after [wait] seconds. */
    private class TooSoon(val wait: Long, override val cause: Refused) : IOException(cause)

    /** Whether a call got as far as the server. */
    private class Reached { @Volatile var yes = false }

    companion object {
        /** Too many questions, or too many people asking. */
        private val Passing = setOf(429, 529)
        private val Notice = object : EventListener() {
            override fun connectionAcquired(call: Call, connection: Socket) { call.request().tag(Reached::class.java)?.yes = true }
        }

        /** One for all, as OkHttp advises. */
        val Client by lazy { OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).callTimeout(90, TimeUnit.SECONDS).build() }
    }
}

/** Written as it is sent: with files in it, a copy of the whole would take more memory than some phones have. */
private class JsonBody(private val json: JSONObject) : RequestBody() {
    private val length by lazy {
        val counted = object : ForwardingSink(blackholeSink()) {
            var bytes = 0L
            override fun write(source: Buffer, byteCount: Long) {
                bytes += byteCount
                super.write(source, byteCount)
            }
        }
        counted.buffer().use(::writeTo)
        counted.bytes
    }

    override fun contentType() = Json
    override fun contentLength() = length

    override fun writeTo(sink: BufferedSink) {
        val out = JsonWriter(sink.outputStream().writer())
        out.write(json)
        out.flush()
    }

    private fun JsonWriter.write(value: Any?) {
        when (value) {
            is JSONObject -> {
                beginObject()
                for (name in value.keys()) name(name).write(value.get(name))
                endObject()
            }
            is JSONArray -> {
                beginArray()
                for (i in 0 until value.length()) write(value.get(i))
                endArray()
            }
            is Boolean -> value(value)
            is Number -> value(value)
            null, JSONObject.NULL -> nullValue()
            else -> value(value.toString())
        }
    }

    private companion object { val Json = "application/json".toMediaType() }
}

/** Reads server-sent events, until [onEvent] says that was the last. If they end before that, the answer broke off. */
private fun BufferedSource.readEvents(onEvent: (JSONObject) -> Boolean) {
    val data = StringBuilder()
    while (true) {
        val line = readUtf8Line() ?: throw IOException("The answer broke off")
        when {
            line.startsWith("data:") -> data.append(line, 5, line.length)
            line.isEmpty() && data.isNotEmpty() -> {
                val event = try { JSONObject(data.toString()) } catch (_: JSONException) { throw Refused(Trouble.Service) }
                data.clear()
                if (onEvent(event)) return
            }
        }
    }
}

/** A field that is there and is text: org.json gives the word "null" for one that is null. */
internal fun JSONObject.text(name: String): String? = if (isNull(name)) null else optString(name).ifEmpty { null }

internal fun JSONObject?.orEmpty() = this ?: JSONObject()

internal val org.json.JSONArray?.objects: List<JSONObject> get() = (0 until (this?.length() ?: 0)).mapNotNull { this?.optJSONObject(it) }
