package com.gregmking.modemade.search

import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import okhttp3.Call
import okhttp3.Connection
import okhttp3.EventListener
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Something was said, by the person or by Perplexity. */
data class Said(val byPerson: Boolean, val text: String)

/** How hard Perplexity looks, in its own words. */
enum class Effort(val id: String, internal val silence: Long, internal val whole: Long) {
    First("fast", silence = 30, whole = 90),
    /** It searches several times, and says nothing while it thinks. */
    Deeper("medium", silence = 60, whole = 150),
}

/** Perplexity answered, but not with an answer. */
internal class PerplexityError(val status: Int, val kind: String? = null, val retryAfter: Long? = null) : IOException("Perplexity status $status, $kind")

/** Perplexity's agent API. It holds no key and no question longer than a call takes, and logs neither. */
internal class Perplexity(private val base: String = "https://api.perplexity.ai", client: OkHttpClient = Client) {
    private val client = client.newBuilder().eventListener(Notice).build()

    /** What comes back, as it comes. Fails with an [IOException], also when the answer breaks off. To stop looking, stop collecting. */
    fun ask(key: String, talk: List<Said>, instructions: String, effort: Effort): Flow<Found> = callbackFlow {
        val body = JSONObject()
            .put("effort", effort.id)
            .put("instructions", instructions)
            .put("input", JSONArray(talk.map { JSONObject().put("type", "message").put("role", if (it.byPerson) "user" else "assistant").put("content", it.text) }))
            .put("stream", true)
            // Only keeps it from being fetched again: Perplexity may still hold on to it.
            .put("store", false)
        val request = request("/v1/agent", key).header("Accept", "text/event-stream").post(body.toString().toRequestBody(Json)).build()
        val patient = client.newBuilder().readTimeout(effort.silence, TimeUnit.SECONDS).callTimeout(effort.whole, TimeUnit.SECONDS).build()
        val call = AtomicReference(patient.newCall(request))
        launch(Dispatchers.IO) {
            try {
                val response = try {
                    call.get().answer()
                } catch (e: PerplexityError) {
                    // One question a second is all some accounts get.
                    val wait = e.retryAfter ?: 1
                    if (e.status != 429 || wait > 3) throw e
                    delay(wait * 1000)
                    call.set(patient.newCall(request))
                    // Whoever stopped listening in the meantime has only cancelled the first call.
                    this@callbackFlow.ensureActive()
                    call.get().answer()
                }
                response.use { readEvents(it.body.source()) { found -> trySend(found) } }
                close()
            } catch (e: IOException) {
                close(e)
            }
        }
        awaitClose { call.get().cancel() }
    }.buffer(Channel.UNLIMITED)

    /** Whether Perplexity takes this key. It searches for nothing, so it costs nothing. */
    suspend fun accepts(key: String): Boolean = runInterruptible(Dispatchers.IO) {
        try {
            client.newCall(request("/v1/models", key).build()).answer().close()
            true
        } catch (e: PerplexityError) {
            if (e.status != 401 || e.kind == NO_CREDIT) throw e
            false
        }
    }

    private fun request(path: String, key: String): Request.Builder {
        // Without one, or with something pasted along that can't be sent, there is nothing to ask.
        val sent = key.trim()
        if (sent.isEmpty() || !sent.all { it in '!'..'~' }) throw PerplexityError(401)
        return Request.Builder().url(base + path).header("Authorization", "Bearer $sent").tag(Reached::class.java, Reached())
    }

    private fun Call.answer(): Response = try {
        execute().orThrow()
    } catch (e: InterruptedIOException) {
        // Too long to connect is no connection. Too long to answer is up to Perplexity.
        throw if (request().tag(Reached::class.java)?.yes == true) e else ConnectException().initCause(e)
    }

    private fun Response.orThrow(): Response {
        if (isSuccessful) return this
        use {
            val error = try { JSONObject(body.string()).optJSONObject("error") } catch (_: JSONException) { null }
            throw PerplexityError(code, error?.text("type") ?: error?.text("code"), header("Retry-After")?.toLongOrNull())
        }
    }

    companion object {
        const val NO_CREDIT = "insufficient_quota"
        private val Json = "application/json".toMediaType()
        private val Client by lazy {
            OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).callTimeout(90, TimeUnit.SECONDS).build()
        }

        /** Whether a call got as far as Perplexity. */
        private class Reached { @Volatile var yes = false }
        private val Notice = object : EventListener() {
            override fun connectionAcquired(call: Call, connection: Connection) { call.request().tag(Reached::class.java)?.yes = true }
        }
    }
}

/** A field that is there and is text: org.json gives the word "null" for one that is null. */
internal fun JSONObject.text(name: String): String? = if (isNull(name)) null else optString(name).ifEmpty { null }
