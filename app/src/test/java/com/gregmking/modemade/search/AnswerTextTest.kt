package com.gregmking.modemade.search

import com.gregmking.modemade.design.api.AnswerBlock
import com.gregmking.modemade.design.api.AnswerSource
import com.gregmking.modemade.design.api.AnswerSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AnswerTextTest {
    private val sources = (1..9).associateWith { AnswerSource(it, "Title $it", "site$it", "https://example.com/$it") }
    private fun read(text: String, lead: Boolean = true) = answerBlocks(text, lead) { sources[it] }
    private fun words(text: String, strong: Boolean = false, code: Boolean = false) = AnswerSpan.Words(text, strong, code)
    private fun cite(id: Int) = AnswerSpan.Cite(sources.getValue(id))

    @Test fun anAnswerInItsUsualShape() {
        val blocks = read("The night of January 3.\n\nGo out after midnight. [1][3]\n\n- **Where to look:** northeast. [web:2]\n- **What to bring**: a *warm* coat.")
        assertEquals(AnswerBlock.Lead(listOf(words("The night of January 3."))), blocks[0])
        assertEquals(AnswerBlock.Paragraph(listOf(words("Go out after midnight. "), cite(1), cite(3))), blocks[1])
        val points = (blocks[2] as AnswerBlock.Points).points
        assertEquals(listOf("Where to look", "What to bring"), points.map { it.label })
        assertEquals(listOf(words("northeast. "), cite(2)), points[0].text)
        assertEquals(listOf(words("a warm coat.")), points[1].text)
        assertEquals("The night of January 3.\n\nGo out after midnight.\n\n• Where to look: northeast.\n• What to bring: a warm coat.", blocks.asText())
    }

    @Test fun theFirstLineIsTheAnswerEvenWithoutAnEmptyLineAfterIt() {
        assertEquals(2, read("Yes.\nIt does.").size)
        assertTrue(read("Yes.", lead = false)[0] is AnswerBlock.Paragraph)
        assertTrue(read("- **A:** b")[0] is AnswerBlock.Points)
    }

    @Test fun marksInsideWords() {
        assertEquals(AnswerBlock.Paragraph(listOf(words("Use "), words("a_b[1]", code = true), words(" for "), words("this", strong = true), words(", or 2 * 3 * 4."))),
            read("Use `a_b[1]` for **this**, or 2 * 3 * 4.", lead = false)[0])
        assertEquals("See the guide.", read("See [the guide](https://example.com).").asText())
    }

    @Test fun anUnknownSourceIsLeftOut() = assertEquals(AnswerBlock.Lead(listOf(words("Yes."))), read("Yes.[44]").single())

    @Test fun codeAndTablesKeepTheirColumns() {
        assertEquals(AnswerBlock.Plain("val a = 1\n  b"), read("```kotlin\nval a = 1\n  b\n```").single())
        assertEquals(AnswerBlock.Plain("Name   Size\nA   1"), read("| Name | Size |\n|---|:--|\n| A | 1 [2] |").single())
    }

    @Test fun headingsAndNumberedPoints() {
        val blocks = read("Yes.\n\n## Why\n\n1. One\n2. Two\n   more", lead = true)
        assertEquals(AnswerBlock.Heading("Why"), blocks[1])
        assertEquals("• One\n• Two more", blocks.drop(2).asText())
    }

    /** Whatever has arrived so far, no half of a mark may show. */
    @Test fun noMarkFlashesByWhileAnAnswerArrives() {
        val texts = listOf("first", "deeper").map { name ->
            val text = StringBuilder()
            readEvents(okio.Buffer().writeUtf8(recorded(name))) { if (it is Found.Text) text.append(it.text) }
            text.toString()
        } + "Yes.\n\nIt is. [1, 3]\n\n- **One:** two [web:4]\n- **Three:** four"
        for (text in texts) for (end in 0..text.length) {
            val shown = answerBlocks(text.substring(0, end), true) { sources[1] }.asText()
            assertFalse("“${shown.takeLast(30)}” at $end", shown.contains('*') || shown.contains('['))
        }
    }

    @Test fun idsInTheOrderOfTheText() = assertEquals(listOf(17, 18, 2), citedIds("a [17][18] b [web:2, 17]"))
}
