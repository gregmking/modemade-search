package com.gregmking.modemade.search

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject

/**
 * Turns the events of the Responses API, which more than one provider offers, into pages and text. Citations come as
 * links in the text, and leave as marks. What is said before a search is a note about it and not part of the answer.
 */
internal class Responses(private val found: (Found) -> Unit, private val trouble: (status: Int, error: JSONObject) -> Trouble) {
    private val pages = mutableMapOf<String, Page>()
    private var isNote = false
    /** The end of what came, while it may still become a link. */
    private var held = ""
    /** How many marks opened the code that the text is in, if it is in any. */
    private var code = 0
    private var hasSearched = false
    /** How much was passed on, and how much of that is sure to stay. */
    private var length = 0
    private var kept = 0

    /** Whether that was the last. */
    fun read(event: JSONObject): Boolean {
        when (event.text("type")) {
            "response.output_item.added" -> start(event.optJSONObject("item").orEmpty())
            "response.output_text.delta" -> if (!isNote) say(event.text("delta").orEmpty())
            "response.output_text.annotation.added" -> cite(event.optJSONObject("annotation").orEmpty())
            "response.output_item.done" -> {
                val item = event.optJSONObject("item").orEmpty()
                if (item.text("type") == "message") say("", isEnd = true, isCut = item.text("status") == "incomplete")
                learn(item)
            }
            "response.refusal.delta" -> decline()
            "response.completed" -> return learnAll(event)
            "response.incomplete" -> {
                if (event.optJSONObject("response")?.optJSONObject("incomplete_details")?.text("reason") == "content_filter") decline()
                // Cut short by length, what there is still reads as an answer.
                return learnAll(event)
            }
            "response.failed", "error" -> throw Refused(trouble(0, event.optJSONObject("response")?.optJSONObject("error") ?: event.optJSONObject("error") ?: event))
        }
        return false
    }

    private fun start(item: JSONObject) {
        isNote = item.text("phase") == "commentary"
        code = 0
        when (item.text("type")) {
            "web_search_call" -> {
                keep(kept)
                hasSearched = true
            }
            "message" -> if (!isNote && length > 0) pass("\n\n")
        }
    }

    private fun decline(): Nothing {
        keep(0)
        throw Refused(Trouble.Declined)
    }

    private fun learnAll(event: JSONObject): Boolean {
        event.optJSONObject("response")?.optJSONArray("output").objects.forEach(::learn)
        return true
    }

    /** The pages that went into an [item] of the answer. Some come only with its end. */
    private fun learn(item: JSONObject) {
        item.optJSONObject("action")?.optJSONArray("sources").objects.forEach { idOf(it.text("url"), it.text("title")) }
        item.optJSONArray("content").objects.forEach { part -> part.optJSONArray("annotations").objects.forEach(::cite) }
    }

    private fun cite(annotation: JSONObject) {
        // For some, the title is only the number of the citation.
        if (annotation.text("type") == "url_citation") idOf(annotation.text("url"), annotation.text("title")?.takeUnless { title -> title.all(Char::isDigit) })
    }

    /** A page found twice keeps its id, and gets its title once that is known. Null if it can't be opened. */
    private fun idOf(address: String?, title: String?): String? {
        // Links may say who sent the reader, which would make two pages of one.
        val url = address?.toHttpUrlOrNull()?.newBuilder()?.removeAllQueryParameters("utm_source")?.build()?.toString() ?: return null
        val known = pages[url]
        if (known != null && title == null) return known.id
        val page = Page.of(known?.id ?: "web:${pages.size + 1}", title, url) ?: return null
        if (page != known) {
            pages[url] = page
            found(Found.Pages(listOf(page)))
        }
        return page.id
    }

    /** Passes on what came, with links turned into marks. What may still become a link waits, unless this [isEnd]. Half a link is left out of what [isCut]. */
    private fun say(text: String, isEnd: Boolean = false, isCut: Boolean = false) {
        val all = held + text
        held = ""
        var from = 0
        var at = 0
        while (at < all.length) {
            if (all[at] == '`') {
                var run = 1
                while (all.getOrNull(at + run) == '`') run++
                // More of them may follow.
                if (at + run == all.length && !isEnd) break
                code = if (code == 0) run else if (code == run) 0 else code
                at += run
                continue
            }
            // Only a fence goes over more than one line.
            if (all[at] == '\n' && code < 3) code = 0
            // Without a search there is nothing to cite, only links.
            val cited = if (code == 0 && hasSearched && (all[at] == '(' || all[at] == '[')) citationAt(all, at) else null
            if (cited == null) { at++; continue }
            if (cited.isOpen && !isEnd) break
            val ids = cited.links.mapNotNull { idOf(it.address, null) }.distinct()
            if (cited.isOpen && ids.isEmpty()) {
                if (isCut && cited.isHalf) { pass(all.substring(from, at)); return }
                at++
                continue
            }
            pass(all.substring(from, at) + cited.words)
            if (ids.isNotEmpty()) {
                pass(ids.joinToString("") { "[$it]" })
                kept = length
            }
            at = cited.end
            from = at
            if (cited.isOpen && isCut) return
        }
        pass(all.substring(from, at))
        held = all.substring(at)
    }

    private fun pass(text: String) {
        if (text.isEmpty()) return
        found(Found.Text(text))
        length += text.length
    }

    private fun keep(much: Int) {
        held = ""
        if (length > much) found(Found.Keep(much))
        length = much
    }
}
