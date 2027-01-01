package com.gregmking.modemade.search

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal class Link(val label: String, val address: String)

/**
 * Links that stand for a citation, up to [end]. [words] are what they say in the sentence, which stays. One that [isOpen]
 * goes on after what has arrived, and is sure to be a link once it [isHalf] one.
 */
internal class Citation(val links: List<Link>, val end: Int, val words: String = "", val isOpen: Boolean = false, val isHalf: Boolean = false)

/**
 * The citation that starts [at] a bracket: one Markdown link, or round brackets with nothing but the names of sites in them. Null if
 * there is none. It goes over the text once, whatever is in it: this is what a web page may have led someone to write.
 */
internal fun citationAt(text: String, at: Int): Citation? {
    if (text[at] == '[') {
        val (link, end) = linkAt(text, at) ?: return null
        if (link == null) return Citation(emptyList(), at, isOpen = true, isHalf = isHalf(text, at, end))
        // On words of the sentence it leaves them there. On a number, or the site's own name, it is only a citation.
        return Citation(listOf(link), end, if (link.isName) "" else link.label)
    }
    val links = mutableListOf<Link>()
    var last = at
    var i = at + 1
    while (true) {
        i = text.pastSpace(i)
        if (links.isNotEmpty() && i < text.length && text[i] in ",;") i = text.pastSpace(i + 1)
        when (text.getOrNull(i)) {
            null -> return Citation(links, last, isOpen = true, isHalf = true)
            ')' -> return if (links.isEmpty()) null else Citation(links, i + 1)
            '[' -> {
                val (link, end) = linkAt(text, i) ?: return null
                if (link == null) return Citation(links, last, isOpen = true, isHalf = isHalf(text, i, end))
                // Words in brackets, rather than where something is from.
                if (!link.isName) return null
                // Nobody means that many. Each is then read by itself.
                if (links.size == LINKS) return null
                links += link
                last = end
                i = end
            }
            else -> return null
        }
    }
}

/** Whether what opens [at] is sure to have become a link: its address has begun, or its label, up to [label], is a word so far. */
private fun isHalf(text: String, at: Int, label: Int) = label < text.length || (at until text.length).none { text[it].isWhitespace() }

/** The link whose label opens [at], and where it ends. Without a link, more has to come before it is one, and that is where its label ends. Null if it is none. */
private fun linkAt(text: String, at: Int): Pair<Link?, Int>? {
    var more: Pair<Link?, Int> = null to text.length
    var depth = 0
    var i = at
    while (true) {
        if (i - at > LABEL) return null
        when (text.getOrNull(i) ?: return more) {
            '\n' -> return null
            '[' -> depth++
            ']' -> depth--
        }
        i++
        if (depth == 0) break
    }
    val label = text.substring(at + 1, i - 1)
    if ((text.getOrNull(i) ?: return more) != '(') return null
    more = null to i
    val start = ++i
    // An address may have brackets in it, as Wikipedia's do.
    depth = 0
    while (true) {
        if (i - start > ADDRESS) return null
        val c = text.getOrNull(i)
        if (c == null) return more.takeIf { Schemes.any { text.startsWith(it, start) || it.startsWith(text.substring(start)) } }
        if (c.isWhitespace() || c == ')' && depth == 0) break
        if (c == '(') depth++ else if (c == ')') depth--
        i++
    }
    val address = text.substring(start, i)
    if (Schemes.none(address::startsWith) || label.isBlank()) return null
    // A title may follow.
    i = text.pastSpace(i)
    if (text.getOrNull(i) == '"') {
        val end = text.indexOf('"', i + 1)
        val title = text.substring(i, if (end < 0) text.length else end)
        if (title.length > LABEL || '\n' in title) return null
        if (end < 0) return more
        i = text.pastSpace(end + 1)
    }
    return when (text.getOrNull(i)) {
        null -> more
        ')' -> Link(label, address) to i + 1
        else -> null
    }
}

private val Link.isName: Boolean get() = Number.matches(label) || address.toHttpUrlOrNull()?.host?.removePrefix("www.").orEmpty().let { host -> label.removePrefix("www.").lowercase().let { it == host || '.' in it && host.endsWith(".$it") } }

private fun String.pastSpace(from: Int): Int {
    var i = from
    while (i < length && (this[i] == ' ' || this[i] == '\t')) i++
    return i
}

private val Number = Regex("""\[\d{1,3}]""")
private val Schemes = listOf("https://", "http://")
/** Longer than any that were meant as one. */
private const val LABEL = 300
private const val LINKS = 20
private const val ADDRESS = 2000
