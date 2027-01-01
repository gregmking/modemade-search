package com.gregmking.modemade.search

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** A page that was read. [id] is what the text calls it: "web:1" for one that was found, "page:1" for one that was opened. */
data class Page(val id: String, val title: String, val url: String) {
    val site: String get() = (url.toHttpUrlOrNull() ?: return url).name

    internal companion object {
        /** Null unless it can be opened in a browser. */
        fun of(id: String, title: String?, url: String?): Page? =
            url?.toHttpUrlOrNull()?.let { Page(id, title?.trim()?.ifEmpty { null } ?: it.address, it.toString()) }
    }
}

private val HttpUrl.name get() = host.removePrefix("www.")

/** As people write it, for a page whose title isn't known. */
private val HttpUrl.address get() = name + pathSegments.filter { it.isNotEmpty() }.joinToString("") { "/$it" }

/** A piece of an answer on its way. */
sealed interface Found {
    data class Pages(val pages: List<Page>) : Found
    data class Text(val text: String) : Found
    /** Only this much of the text so far belongs to the answer. */
    data class Keep(val length: Int) : Found
    /** What has to stand under this answer wherever it is shared, as a string resource. */
    data class Credit(val words: Int) : Found
}
