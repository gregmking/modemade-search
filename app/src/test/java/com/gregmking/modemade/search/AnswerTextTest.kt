package com.gregmking.modemade.search

import com.gregmking.modemade.design.api.AnswerBlock
import com.gregmking.modemade.design.api.AnswerSource
import com.gregmking.modemade.design.api.AnswerSpan
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AnswerTextTest {
    private val sources = (1..9).associateWith { AnswerSource(it, "Title $it", "site$it", "https://example.com/$it") }
    private fun read(text: String, lead: Boolean = true) = answerBlocks(text, lead) { sources[it.removePrefix("web:").toIntOrNull()] }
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
        assertEquals(AnswerBlock.Plain("Name   Size\nA      1"), read("| Name | Size |\n|---|:--|\n| A | 1 [2] |").single())
    }

    @Test fun readAloudThereAreNoMarksAndNoSources() {
        assertEquals(listOf("The night of January 3.", "Where to look: northeast.", "Name, Size", "A, 1"),
            read("The night of **January 3**. [1]\n\n- **Where to look:** northeast. [2]\n\n---\n\n| Name | Size |\n|---|:--|\n| A | 1 [2] |").aloud())
        val long = read("It is so. ".repeat(250)).aloud()
        assertEquals("It is so. ".repeat(250).trim(), long.joinToString(" "))
        assertTrue(long.all { it.length <= 1000 && it.endsWith(".") })
        assertEquals(2500, read("a".repeat(2500)).aloud().sumOf { it.length })
    }

    @Test fun headingsAndNumberedPoints() {
        val blocks = read("Yes.\n\n## Why\n\n1. One\n2. Two\n   more", lead = true)
        assertEquals(AnswerBlock.Heading("Why"), blocks[1])
        assertEquals("• One\n• Two more", blocks.drop(2).asText())
    }

    /** Whatever has arrived so far, no half of a mark may show. */
    @Test fun noMarkFlashesByWhileAnAnswerArrives() {
        val texts = listOf("first", "deeper").map { name ->
            recorded(name).lines().filter { it.startsWith("data:") }.map { JSONObject(it.removePrefix("data:")) }
                .filter { it.text("type") == "response.output_text.delta" }.joinToString("") { it.text("delta").orEmpty() }.also { assertTrue(it.length > 100) }
        } + "Yes.\n\nIt is. [1, 3]\n\n- **One:** two [web:4]\n- **Three:** four" + "- See [the guide](https://example.com/a_(b)) for `git stash`. [web:1, web:2]\n\n> Quoted\n\n---\n\n```npm install```\nDone."
        for (text in texts) for (end in 0..text.length) {
            val shown = answerBlocks(text.substring(0, end), true, whole = false) { sources[1] }.asText()
            assertFalse("“${shown.takeLast(30)}” at $end", shown.any { it in "*[`>" } || shown.lines().any { it == "-" || it == "--" })
        }
    }

    @Test fun idsInTheOrderOfTheText() = assertEquals(listOf("web:17", "web:18", "web:2", "page:1"), citedIds("a [17][18] b [web:2, 17] `items[3]` [page:1]\n```\nitems[4]\n```"))

    private fun copied(text: String) = read(text).asText()

    @Test fun aNumberAtTheStartOfASentenceStays() {
        assertEquals(AnswerBlock.Lead(listOf(words("3. Januar 2027 ist der Höhepunkt."))), read("3. Januar 2027 ist der Höhepunkt.").single())
        assertTrue(read("1. Januar 2027.")[0] is AnswerBlock.Lead)
        assertEquals(2, (read("1. One\n2. Two").single() as AnswerBlock.Points).points.size)
        assertEquals("The total is:\n\n42", copied("The total is:\n\n42"))
        assertTrue(read("#1 on the chart is Song X. [1]").single() is AnswerBlock.Lead)
    }

    @Test fun signsThatAreNoMarksStay() {
        for (text in listOf("2*(3+4) = 14", "(3+4)*2 = 14", "2**10 = 1024 and 3**2 = 9", "All *.txt and *.md files", "snake_case__name")) assertEquals(text, copied(text))
        assertEquals("bold and slanted, both.", copied("**bold** and *slanted*, ***both***."))
    }

    @Test fun spacesBetweenWordsStayAndThoseOfACitationGo() {
        assertEquals("Use git status", copied("Use `git` `status`"))
        assertEquals("Paris France", copied("**Paris** **France**"))
        assertEquals("Edit the .env file and install .NET 10", copied("Edit the .env file and install .NET 10"))
        assertEquals("Go out after midnight. Stay until dawn.", copied("Go out after midnight. [1] Stay until dawn. [2]"))
        assertEquals("It is so.", copied("It is so [1]."))
        assertEquals("One two.", copied("One [44] two [45]."))
    }

    @Test fun linksAndTheirAddresses() {
        assertEquals("Mercury is the closest planet.", copied("[Mercury](https://en.wikipedia.org/wiki/Mercury_(planet)) is the closest planet."))
        assertEquals(listOf(words("On January 3 "), cite(1), words(".")), (read("On January 3 [1](https://example.com).").single() as AnswerBlock.Lead).text)
        assertEquals("In 1999", copied("In [1999](https://example.com)"))
    }

    @Test fun aLabelIsWordsOnly() {
        val points = (read("- **Use `git stash`:** keeps your changes\n- **Peak [1]:** January 3").single() as AnswerBlock.Points).points
        assertEquals(listOf("Use git stash", "Peak"), points.map { it.label })
        assertEquals(listOf(cite(1), words("January 3")), points[1].text)
    }

    @Test fun fencesDividersAndQuotes() {
        val blocks = read("Run this:\n```npm install```\nThen restart. [1]\n\n---\n\n> It is brief.")
        assertEquals(AnswerBlock.Plain("npm install"), blocks[1])
        assertEquals("Run this:\n\nnpm install\n\nThen restart.\n\nIt is brief.", blocks.asText())
    }

    @Test fun aTableKeepsItsEmptyCells() = assertEquals(AnswerBlock.Plain("A      B   C\nlong       3\n-      -   -"), read("| A | B | C |\n|---|---|---|\n| long | | 3 |\n| - | - | - |").single())
}
