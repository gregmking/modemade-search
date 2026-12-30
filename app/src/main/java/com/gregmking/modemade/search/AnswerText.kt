package com.gregmking.modemade.search

import com.gregmking.modemade.design.api.AnswerBlock
import com.gregmking.modemade.design.api.AnswerPoint
import com.gregmking.modemade.design.api.AnswerSource
import com.gregmking.modemade.design.api.AnswerSpan

/**
 * An answer's text as blocks to show, at any moment of its arrival. [cited] gives the source for an id in the text;
 * one it doesn't know is left out. The [lead] is the first line, if it is a sentence.
 */
internal fun answerBlocks(text: String, lead: Boolean, cited: (Int) -> AnswerSource?): List<AnswerBlock> {
    val blocks = mutableListOf<AnswerBlock>()
    val paragraph = StringBuilder()
    val points = mutableListOf<String>()
    val plain = mutableListOf<String>()
    fun flush() {
        if (paragraph.isNotEmpty()) {
            val spans = spans(paragraph.toString(), cited)
            if (spans.isNotEmpty()) blocks += if (lead && blocks.isEmpty()) AnswerBlock.Lead(spans) else AnswerBlock.Paragraph(spans)
            paragraph.clear()
        }
        val made = points.mapNotNull { point(it, cited) }
        if (made.isNotEmpty()) blocks += AnswerBlock.Points(made)
        points.clear()
        if (plain.isNotEmpty()) blocks += AnswerBlock.Plain(plain.joinToString("\n"))
        plain.clear()
    }
    var fenced = false
    for (line in withoutLoneEnd(text).lines()) {
        val words = line.trim()
        val point = Point.find(line)
        when {
            words.startsWith("```") -> { flush(); fenced = !fenced }
            fenced -> plain += line
            words.startsWith("|") -> {
                if (plain.isEmpty()) flush()
                if (!words.all { it in "|-: " }) plain += words.trim('|').split('|').joinToString("   ") { cell -> words(spans(cell, { null })) }
            }
            words.isEmpty() -> if (points.isEmpty()) flush()
            words.startsWith("#") -> { flush(); words(spans(words.trimStart('#'), cited)).let { if (it.isNotEmpty()) blocks += AnswerBlock.Heading(it) } }
            point != null -> { if (points.isEmpty()) flush(); points += line.substring(point.range.last + 1) }
            // The rest of a point stands under it, further in.
            points.isNotEmpty() && line[0].isWhitespace() -> points[points.lastIndex] += " $words"
            else -> {
                if (points.isNotEmpty() || plain.isNotEmpty()) flush()
                if (paragraph.isNotEmpty()) paragraph.append(' ')
                paragraph.append(words)
                // The first line stands alone, whether or not an empty one follows.
                if (lead && blocks.isEmpty() && '\n' in text.trimStart()) flush()
            }
        }
    }
    flush()
    return blocks
}

/** The ids in a text, in the order they first come up. */
internal fun citedIds(text: String): List<Int> = Cite.findAll(text).flatMap { ids(it) }.distinct().toList()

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

private val Point = Regex("""^\s*(?:[-*•]|\d{1,2}[.)])\s+""")
private val Label = Regex("""^\*\*([^*]{1,60}?)(?::\*\*|\*\*:)\s*""")
private val Cite = Regex("""\[(?:web:)?\d{1,3}(?:\s*,\s*(?:web:)?\d{1,3})*]""")
private val Marks = Regex("""`([^`]+)`|\*\*|__|(?<![\w*])\*(?=\S)|(?<=\S)\*(?![\w*])|\[([^\[\]]+)]\([^()\s]*\)|""" + Cite.pattern)
/** Half of a mark, at the end of what has arrived: it would show for a moment and then turn into something else. */
private val LoneEnd = Regex("""(?:\[(?:web:|web|we|w)?[\d,\s]{0,8}|\*{1,2}|\n\s*(?:[-*•#]+|\d{1,2}[.)]?)\s*)$""")

private fun withoutLoneEnd(text: String) = text.trimEnd('\n').replace(LoneEnd, "")

private fun ids(cite: MatchResult) = Regex("""\d+""").findAll(cite.value).map { it.value.toInt() }

private fun point(text: String, cited: (Int) -> AnswerSource?): AnswerPoint? {
    val label = Label.find(text)
    val spans = spans(if (label == null) text else text.substring(label.range.last + 1), cited)
    return if (label == null && spans.isEmpty()) null else AnswerPoint(label?.groupValues?.get(1)?.trim(), spans)
}

private fun spans(text: String, cited: (Int) -> AnswerSource?): List<AnswerSpan> {
    val spans = mutableListOf<AnswerSpan>()
    var strong = false
    fun words(part: String, code: Boolean = false) {
        if (part.isEmpty()) return
        val last = spans.lastOrNull()
        if (last is AnswerSpan.Words && last.strong == strong && last.code == code) spans[spans.lastIndex] = last.copy(text = last.text + part)
        else spans += AnswerSpan.Words(part, strong, code)
    }
    var at = 0
    val line = text.trim()
    for (mark in Marks.findAll(line)) {
        words(line.substring(at, mark.range.first))
        at = mark.range.last + 1
        val (code, link) = mark.destructured
        when {
            code.isNotEmpty() -> words(code, code = true)
            link.isNotEmpty() -> words(link)
            mark.value == "**" || mark.value == "__" -> strong = !strong
            mark.value[0] == '[' -> for (source in ids(mark).mapNotNull(cited)) {
                // The same page twice in a row says nothing new.
                if ((spans.lastOrNull() as? AnswerSpan.Cite)?.source != source) spans += AnswerSpan.Cite(source)
            }
        }
    }
    words(line.substring(at))
    return spans.filterNot { it is AnswerSpan.Words && it.text.isBlank() }
}

private fun words(spans: List<AnswerSpan>) = spans.filterIsInstance<AnswerSpan.Words>().joinToString("") { it.text }.replace(Regex(" +(?=[.,;:!?]|$)"), "").trim()
