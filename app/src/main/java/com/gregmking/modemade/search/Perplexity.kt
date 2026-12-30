package com.gregmking.modemade.search

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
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
enum class Effort(val id: String) { First("fast"), Deeper("medium") }

/** Perplexity answered, but not with an answer. */
internal class PerplexityError(val status: Int, val kind: String? = null, val retryAfter: Long? = null) : IOException("Perplexity status $status, $kind")

/** Perplexity's agent API. It holds no key and no question longer than a call takes, and logs neither. */
internal class Perplexity(private val base: String = "https://api.perplexity.ai", private val client: OkHttpClient = Client) {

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
        var call = client.newCall(request)
        launch(Dispatchers.IO) {
            try {
                val response = try {
                    call.execute().orThrow()
                } catch (e: PerplexityError) {
                    // One question a second is all some accounts get.
                    val wait = e.retryAfter ?: 1
                    if (e.status != 429 || wait > 3) throw e
                    delay(wait * 1000)
                    call = client.newCall(request)
                    call.execute().orThrow()
                }
                response.use { readEvents(it.body.source()) { found -> trySend(found) } }
                close()
            } catch (e: IOException) {
                close(e)
            }
        }
        awaitClose { call.cancel() }
    }.buffer(Channel.UNLIMITED)

    /** Whether Perplexity takes this key. It searches for nothing, so it costs nothing. */
    suspend fun accepts(key: String): Boolean = runInterruptible(Dispatchers.IO) {
        try {
            client.newCall(request("/v1/models", key).build()).execute().orThrow().close()
            true
        } catch (e: PerplexityError) {
            if (e.status != 401 || e.kind == NO_CREDIT) throw e
            false
        }
    }

    private fun request(path: String, key: String) = Request.Builder().url(base + path).header("Authorization", "Bearer $key")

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
    }
}

/** A field that is there and is text: org.json gives the word "null" for one that is null. */
internal fun JSONObject.text(name: String): String? = if (isNull(name)) null else optString(name).ifEmpty { null }
