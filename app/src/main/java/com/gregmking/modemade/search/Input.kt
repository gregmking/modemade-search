package com.gregmking.modemade.search

import android.util.Base64
import java.io.IOException
import org.json.JSONArray
import org.json.JSONObject

/** What was said so far, as the input of an API that takes it as a list of messages. [pdf] is how a PDF goes along. */
internal fun input(talk: List<Said>, pdf: (Attachment) -> List<JSONObject>) = JSONArray(talk.map {
    JSONObject().put("type", "message").put("role", if (it.byPerson) "user" else "assistant").put("content", if (it.attachments.isEmpty()) it.text else content(it, pdf))
})

private fun content(said: Said, pdf: (Attachment) -> List<JSONObject>) = JSONArray(said.attachments.flatMap {
    when (it.kind) {
        Kind.Photo -> listOf(image(it.data))
        Kind.Pdf -> pdf(it)
        Kind.Text -> listOf(text("${it.name}:\n\n${it.text}"))
    }
}).put(text(said.text))

/** Slow. For a provider that can't read a PDF: a picture of each page, drawn by [pictures]. */
internal fun asPictures(pdf: Attachment, pictures: (ByteArray) -> List<ByteArray>): List<JSONObject> {
    val pages = try {
        pictures(pdf.data)
    } catch (_: IOException) {
        throw Refused(Trouble.Unread)
    } catch (_: RuntimeException) {
        // Its first page could be drawn, but not all of them.
        throw Refused(Trouble.Unread)
    } catch (_: OutOfMemoryError) {
        throw Refused(Trouble.Unread)
    }
    return listOf(text("${pdf.name}, a PDF. Its ${pages.size} pages follow as pictures, in order:")) + pages.map(::image)
}

private fun text(text: String) = JSONObject().put("type", "input_text").put("text", text)
private fun image(jpeg: ByteArray) = JSONObject().put("type", "input_image").put("image_url", "data:image/jpeg;base64,${Base64.encodeToString(jpeg, Base64.NO_WRAP)}")
