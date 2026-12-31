package com.gregmking.modemade.search

import java.io.File
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What keeps one provider from finding its way into the rest of the app. */
@RunWith(RobolectricTestRunner::class)
class ProvidersTest {
    private val providers = SearchApp().providers

    @Test fun theyAreListedByNameAndKeptApart() {
        assertEquals(providers.sortedBy { it.name }, providers)
        assertEquals(providers.size, providers.map { it.id }.distinct().size)
        // Keys on phones are kept under these.
        assertEquals(listOf("claude", "perplexity"), providers.map { it.id })
    }

    /** One that adds citations by itself would be told two things at once. */
    @Test fun onlyAProviderSaysHowToCite() = assertFalse("citation" in instructions(ZonedDateTime.now(), "", "").substringAfter("Layout"))

    @Test fun nothingElseKnowsTheirNames() {
        val names = providers.flatMap { listOf(it.name, it.company) }.distinct()
        fun naming(text: String) = names.filter { it.lowercase() in text.lowercase() }
        val code = File("src").listFiles()!!.filter { it.name != "test" }.flatMap { it.walk() }.filter { it.extension == "kt" }
        assertTrue(code.size > 15)
        for (file in code) {
            if (file.nameWithoutExtension in providers.map { it.name }) continue
            val shared = file.readLines().filterNot { "val providers: List<Provider> by lazy" in it }.joinToString("\n")
            assertEquals(file.name, emptyList<String>(), naming(shared))
        }
        // Each has lines of its own, which start with its id.
        val words = File("src/main/res/values/strings.xml").readLines().filterNot { line -> providers.any { "name=\"${it.id}_" in line } }
        assertEquals(emptyList<String>(), naming(words.joinToString("\n")))
    }

    /** Two rules about when to search would leave it to chance which one wins. */
    @Test fun oneRuleSaysWhenNotToSearch() {
        val text = instructions(ZonedDateTime.now(), "", "")
        assertEquals(1, Regex("without searching").findAll(text).count())
        assertFalse("Skip searching" in text || "before answering anything" in text)
        assertTrue("a photo or file the person added, already holds everything you need" in text)
    }

    @Test fun theInstructionsNameTheDayAndKeepTheRulesOverAnyWish() {
        val text = instructions(ZonedDateTime.parse("2026-12-30T07:50:00-05:00[America/New_York]"), "- Cite well.", "Use metric.")
        assertTrue("Today is Wednesday, December 30, 2026. The local time is 07:50, time zone America/New_York." in text)
        assertTrue("Citing\n- Cite well.\n- Never write web addresses" in text)
        assertTrue(text.endsWith("Use metric."))
        assertFalse("own instructions" in instructions(ZonedDateTime.now(), "", " "))
    }
}
