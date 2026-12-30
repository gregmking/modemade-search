package com.gregmking.modemade.search

import com.gregmking.modemade.design.api.AnswerBlock
import com.gregmking.modemade.design.api.AnswerPoint
import com.gregmking.modemade.design.api.AnswerSource
import com.gregmking.modemade.design.api.AnswerSpan

/**
 * An answer's text as blocks to show, at any moment of its arrival. [cited] gives the source for an id in the text;
 * one it doesn't know is left out. The [lead] is the first line, if it is a sentence. A text that isn't [whole] may
 * end in half a mark, which is kept out of sight.
 */
internal fun answerBlocks(text: String, lead: Boolean, whole: Boolean = true, cited: (String) -> AnswerSource?): List<AnswerBlock> {
    val blocks = mutableListOf<AnswerBlock>()
    val paragraph = StringBuilder()
    val points = mutableListOf<String>()
    val rows = mutableListOf<List<String>>()
    val code = mutableListOf<String>()
    fun flush(open: Boolean = false) {
        if (paragraph.isNotEmpty()) {
            val spans = spans(paragraph.toString(), open, cited)
            if (spans.isNotEmpty()) blocks += if (lead && blocks.isEmpty()) AnswerBlock.Lead(spans) else AnswerBlock.Paragraph(spans)
            paragraph.clear()
        }
        val made = points.mapIndexedNotNull { i, it -> point(it, open && i == points.lastIndex, cited) }
        if (made.isNotEmpty()) blocks += AnswerBlock.Points(made)
        points.clear()
        if (rows.isNotEmpty()) blocks += AnswerBlock.Plain(table(rows))
        rows.clear()
        if (code.isNotEmpty()) blocks += AnswerBlock.Plain(code.joinToString("\n"))
        code.clear()
    }
    val lines = (if (whole) text else withoutHalfMarks(text)).lines()
    var fenced = false
    var number = 0
    /** Whether the line at [i] is a point with a number. A sentence can start with one too: "3. Januar 2027 ist …". */
    fun counts(i: Int, n: Int) = when (n) {
        1 -> lines.drop(i + 1).any { numberOf(it) == 2 } || !whole && !(lead && blocks.isEmpty() && paragraph.isEmpty())
        else -> n == number + 1
    }
    for ((i, full) in lines.withIndex()) {
        val line = if (fenced) full else full.replace(Quote, "")
        val words = line.trim()
        val fence = OneLineFence.matchEntire(words)
        val n = numberOf(line)
        val point = if (n == null) Bullet.find(line) else if (counts(i, n)) Number.find(line) else null
        when {
            !fenced && fence != null -> { flush(); blocks += AnswerBlock.Plain(fence.groupValues[1].trim()) }
            words.startsWith("```") -> { flush(); fenced = !fenced }
            fenced -> code += line
            words.startsWith("|") -> {
                if (rows.isEmpty()) flush()
                // The second row only draws a line.
                if (rows.size != 1 || !words.all { it in "|-: " }) rows += words.removePrefix("|").removeSuffix("|").split('|').map(::plain)
            }
            words.isEmpty() -> if (points.isEmpty()) flush()
            Divider.matches(words) -> flush()
            Hashes.containsMatchIn(words) -> { flush(); plain(words.replace(Hashes, "")).let { if (it.isNotEmpty()) blocks += AnswerBlock.Heading(it) } }
            point != null -> {
                if (points.isEmpty()) flush()
                points += line.substring(point.range.last + 1)
                if (n != null) number = n
            }
            // The rest of a point stands under it, further in.
            points.isNotEmpty() && line[0].isWhitespace() -> points[points.lastIndex] += " $words"
            else -> {
                if (points.isNotEmpty() || rows.isNotEmpty()) flush()
                if (paragraph.isNotEmpty()) paragraph.append(' ')
                paragraph.append(words)
                // The first line stands alone, whether or not an empty one follows.
                if (lead && blocks.isEmpty() && '\n' in text.trimStart()) flush(open = !whole && i == lines.lastIndex)
            }
        }
    }
    flush(open = !whole)
    return blocks
}

/** The ids that an answer cites, in the order they first come up. A number in code is not one. */
internal fun citedIds(text: String): List<String> = buildList { answerBlocks(text, lead = false) { add(it); null } }.distinct()

/** An answer to paste somewhere else: its words, without marks or citations. */
internal fun List<AnswerBlock>.asText(): String = joinToString("\n\n") { block ->
    when (block) {
        is AnswerBlock.Lead -> words(block.text)
        is AnswerBlock.Paragraph -> words(block.text)
        is AnswerBlock.Heading -> block.text
        is AnswerBlock.Plain -> block.text
        is AnswerBlock.Points -> block.points.joinToString("\n") { "• " + (it.label?.let { label -> "$label: " } ?: "") + words(it.text) }
    }
}

/** An answer to be read aloud, in pieces with a pause between them: no marks, and nobody names a source in the middle of a sentence. */
internal fun List<AnswerBlock>.aloud(): List<String> = flatMap { block ->
    when (block) {
        is AnswerBlock.Lead -> listOf(words(block.text))
        is AnswerBlock.Paragraph -> listOf(words(block.text))
        is AnswerBlock.Heading -> listOf(block.text)
        // The cells of a table.
        is AnswerBlock.Plain -> block.text.lines().map { it.trim().replace(Columns, ", ") }
        is AnswerBlock.Points -> block.points.map { (it.label?.let { label -> "$label: " } ?: "") + words(it.text) }
    }
}.flatMap(::bites).filter { piece -> piece.any(Char::isLetterOrDigit) }

/** No longer than a phone's voice takes at once, and not cut within a sentence if that can be helped. */
private fun bites(text: String): List<String> {
    val bites = mutableListOf<String>()
    var left = text
    while (left.length > BITE) {
        val end = SentenceEnd.findAll(left.take(BITE)).lastOrNull()?.range?.last ?: left.lastIndexOf(' ', BITE - 1).takeIf { it > 0 } ?: (BITE - 1)
        bites += left.take(end + 1).trim()
        left = left.substring(end + 1)
    }
    return bites + left.trim()
}

private const val BITE = 1000
private val Columns = Regex(" {3,}")
private val SentenceEnd = Regex("""[.!?]\s|[。！？]""")

private val Quote = Regex("""^\s*(?:>\s?)+""")
private val OneLineFence = Regex("""```([^`]+)```""")
private val Divider = Regex("""([-*_])(?:\s*\1){2,}""")
private val Hashes = Regex("""^#{1,6}\s+""")
private val Bullet = Regex("""^\s*[-*•]\s+""")
private val Number = Regex("""^\s*(\d{1,2})[.)]\s+""")
private val Label = Regex("""^\*\*([^*]{1,60}?)(?::\*\*|\*\*:)\s*""")

private const val Id = """(?:web:|page:)?\d{1,3}"""
private const val Ids = """$Id(?:\s*,\s*$Id)*"""
/** An address may have a pair of brackets in it, as Wikipedia's do. */
private const val Address = """(?:[^()\s]|\([^()\s]*\))*"""

/** What the marks around words look like. With [end], the last pair may still miss its second half. */
private fun marks(end: String) = Regex(
    """`([^`]+)(?:`$end)""" +
        """|\[(\[$Ids]|[^\[\]]+)]\($Address(?:\s+"[^"]*")?\)""" +
        """|\[($Ids)]""" +
        """|(?<![0-9)*])\*\*(\*?(?=\S).+?)(?:(?<=\S)\*\*(?!\*)$end)""" +
        """|(?<![\w_])__((?=\S).+?)(?:(?<=\S)__(?!\w)$end)""" +
        """|(?<![\w*)])\*((?=\S)[^*]+?)(?:(?<=\S)\*(?![\w*])$end)""",
)
private val Marks = marks("")
private val OpenMarks = marks("|$")

/** Half of a mark, at the end of what has arrived: it would show for a moment and then turn into something else. */
private val HalfMark = Regex(
    """(?:\[?\[[^\[\]\n]*""" +
        """|\[[^\[\]\n]*]\($Address(?:\([^()\s]*)?""" +
        """|\[(?!$Ids])[^\[\]\n]*]""" +
        """|\*{1,3}|_{1,2}|(?<!`)`{1,2}""" +
        """|(?:^|\n)\s*(?:[-*•#>]+|\d{1,2}[.)]?)\s*)$""",
)

private fun withoutHalfMarks(text: String): String {
    var left = text.trimEnd('\n')
    while (true) left = left.replace(HalfMark, "").also { if (it == left) return it }
}

private fun numberOf(line: String) = Number.find(line)?.groupValues?.get(1)?.toInt()

private fun ids(text: String) = Regex(Id).findAll(text).map { if (':' in it.value) it.value else "web:${it.value}" }

private fun point(text: String, open: Boolean, cited: (String) -> AnswerSource?): AnswerPoint? {
    val match = Label.find(text) ?: return spans(text, open, cited).let { if (it.isEmpty()) null else AnswerPoint(null, it) }
    val label = spans(match.groupValues[1], false, cited)
    return AnswerPoint(words(label), label.filterIsInstance<AnswerSpan.Cite>() + spans(text.substring(match.range.last + 1), open, cited))
}

/** Every column as wide as its widest cell. */
private fun table(rows: List<List<String>>): String {
    val widths = List(rows.maxOf { it.size }) { column -> rows.maxOf { it.getOrElse(column) { "" }.length } }
    return rows.joinToString("\n") { row -> row.mapIndexed { column, cell -> cell.padEnd(widths[column]) }.joinToString("   ").trimEnd() }
}

private fun spans(text: String, open: Boolean, cited: (String) -> AnswerSource?): List<AnswerSpan> {
    val spans = mutableListOf<AnswerSpan>()
    // A citation was left out just before.
    var gap = false
    fun words(part: String, strong: Boolean, code: Boolean = false) {
        if (part.isEmpty()) return
        val last = spans.lastOrNull()
        if (last is AnswerSpan.Words && last.strong == strong && last.code == code) spans[spans.lastIndex] = last.copy(text = if (gap) closed(last.text, part) else last.text + part)
        else spans += AnswerSpan.Words(part, strong, code)
        gap = false
    }
    fun cite(ids: String): Boolean {
        val sources = ids(ids).mapNotNull(cited).toList()
        // The same page twice in a row says nothing new.
        for (source in sources) if ((spans.lastOrNull() as? AnswerSpan.Cite)?.source != source) spans += AnswerSpan.Cite(source)
        return sources.isNotEmpty()
    }
    fun read(line: String, strong: Boolean) {
        var at = 0
        for (mark in (if (open) OpenMarks else Marks).findAll(line)) {
            words(line.substring(at, mark.range.first), strong)
            at = mark.range.last + 1
            val (code, link, ids, bold, bold2, slanted) = mark.destructured
            when {
                code.isNotEmpty() -> words(code, strong, code = true)
                link.isNotEmpty() -> if (!IdsOnly.matches(link) || !cite(link)) words(link.trim('[', ']'), strong)
                ids.isNotEmpty() -> if (!cite(ids)) gap = true
                bold.isNotEmpty() || bold2.isNotEmpty() -> read(bold + bold2, true)
                else -> read(slanted, strong)
            }
        }
        words(line.substring(at), strong)
    }
    read(text.trim(), false)
    // A space matters between two pieces of text, but not beside a citation.
    return spans.filterIndexed { i, span -> span !is AnswerSpan.Words || span.text.isNotBlank() || spans.getOrNull(i - 1) is AnswerSpan.Words && spans.getOrNull(i + 1) is AnswerSpan.Words }
}

private val IdsOnly = Regex("""\[?$Ids]?""")
private val Stop = Regex("""^[.,;:!?]+(?=\s|$)""")

/** Two pieces of text without the citation that stood between them, and without the space it had to itself. */
private fun closed(before: String, after: String) = when {
    before.isNotEmpty() && !before.last().isWhitespace() -> before + after
    Stop.containsMatchIn(after) -> before.trimEnd() + after
    else -> before + after.trimStart()
}

private fun words(spans: List<AnswerSpan>): String {
    var text = ""
    var gap = false
    for (span in spans) when (span) {
        is AnswerSpan.Cite -> gap = true
        is AnswerSpan.Words -> { text = if (gap) closed(text, span.text) else text + span.text; gap = false }
    }
    return text.trim()
}

private fun plain(text: String) = words(spans(text, false) { null })
