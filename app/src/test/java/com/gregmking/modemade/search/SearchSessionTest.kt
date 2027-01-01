package com.gregmking.modemade.search

import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchSessionTest {
    private val scope = TestScope()
    private var wire = Channel<Found>(Channel.UNLIMITED)
    private var said = emptyList<Said>()
    private var effort: Effort? = null
    private var returned: String? = null
    private var room = true
    private val session = SearchSession(scope) { talk, how ->
        said = talk
        effort = how
        wire = Channel(Channel.UNLIMITED)
        wire.consumeAsFlow()
    }

    private fun page(id: Int, name: String) = Page("web:$id", name, "https://$name.example/")
    private fun ask(question: String = "When?") { session.ask(question) { returned = it.question; room }; scope.runCurrent() }
    private fun comes(vararg found: Found) { found.forEach { wire.trySend(it) }; scope.runCurrent() }
    private fun ends(why: IOException? = null) { wire.close(why); scope.runCurrent() }

    @Test fun anAnswerArrives() {
        ask(" When? ")
        assertTrue(session.isWorking)
        comes(Found.Pages(listOf(page(1, "a"), page(2, "b"), page(3, "c"))), Found.Text("Soon. [3]"), Found.Text(" Or later. [1]"))
        ends()
        val turn = session.turns.single()
        assertEquals("When?", turn.question)
        assertFalse(session.isWorking || turn.first.isWorking)
        // Quoted ones first, by when they are quoted.
        assertEquals(listOf("c", "a", "b"), turn.sources.map { it.title })
        assertEquals(listOf(1, 2, 3), turn.sources.map { it.number })
        assertEquals(listOf("c", "a"), turn.first.cited.map { it.title })
    }

    @Test fun aTitleThatComesLateIsPutWhereThePageIs() {
        ask()
        comes(Found.Pages(listOf(page(1, "a"), page(2, "b"))), Found.Text("Soon. [2] Or later. [1]"))
        comes(Found.Pages(listOf(page(1, "a").copy(title = "All about A"))))
        ends()
        assertEquals(listOf(1 to "b", 2 to "All about A"), session.turns.single().sources.map { it.number to it.title })
        assertEquals(listOf("All about A", "b"), session.turns.single().first.pages.map { it.title })
    }

    @Test fun aCloserLookCountsOnAndKeepsTheNumbersOfPagesSeenBefore() {
        ask()
        comes(Found.Pages(listOf(page(1, "a"), page(2, "b"))), Found.Text("Soon. [1]"))
        ends()
        session.lookDeeper()
        scope.runCurrent()
        assertEquals(Effort.Deeper, effort)
        assertEquals(listOf("When?", "Soon.", DEEPER), said.map { it.text })
        comes(Found.Pages(listOf(page(1, "b"), page(2, "new"))), Found.Text("- **More:** yes. [2][1]"))
        ends()
        val turn = session.turns.single()
        assertEquals(listOf("new" to 3), turn.closer!!.sources.map { it.title to it.number })
        assertEquals(listOf(3, 2), turn.closer!!.cited.map { it.number })
        assertEquals(listOf(1, 2, 3), turn.sources.map { it.number })
        // Once is enough.
        session.lookDeeper()
        assertFalse(session.isWorking)
    }

    @Test fun aQuestionWithoutAnAnswerGoesBackToTheField() {
        ask()
        comes(Found.Pages(listOf(page(1, "a"))))
        ends(java.net.UnknownHostException())
        assertTrue(session.turns.isEmpty())
        assertEquals("When?", returned)
        assertEquals(Trouble.Offline, session.trouble)
        ask()
        assertNull(session.trouble)
        ends()
        assertEquals(Trouble.Service, session.trouble)
    }

    @Test fun anAnswerThatBreaksOffKeepsWhatCame() {
        ask()
        comes(Found.Text("Soon"))
        ends(IOException())
        assertEquals("Soon", session.turns.single().first.text)
        assertEquals(Trouble.Offline, session.turns.single().first.trouble)
        assertNull(returned)
    }

    @Test fun stoppingKeepsWhatCameAndSaysNothingOfTrouble() {
        ask()
        comes(Found.Text("Soon"))
        session.stop()
        scope.runCurrent()
        assertFalse(session.isWorking || session.turns.single().first.isWorking)
        assertNull(session.turns.single().first.trouble)
        ask("And then?")
        assertEquals(listOf("When?", "Soon", "And then?"), said.map { it.text })
        session.stop()
        scope.runCurrent()
        assertEquals(1, session.turns.size)
        assertEquals("And then?", returned)
        assertNull(session.trouble)
    }

    @Test fun aCloserLookThatFailsLeavesTheFirstAnswer() {
        ask()
        comes(Found.Text("Soon"))
        ends()
        session.lookDeeper()
        scope.runCurrent()
        ends(Refused(Trouble.Busy))
        val turn = session.turns.single()
        assertNull(turn.closer)
        assertEquals(Trouble.Busy, turn.deeperTrouble)
        assertEquals("Soon", turn.first.text)
        session.lookDeeper()
        assertNull(turn.deeperTrouble)
    }

    @Test fun oneAtATime() {
        ask()
        ask("Another?")
        assertEquals("When?", session.turns.single().question)
    }

    @Test fun clearingLeavesNothingAndNothingArrivesLater() {
        ask()
        comes(Found.Text("Soon"))
        session.clear()
        val old = wire
        old.trySend(Found.Text("er"))
        scope.runCurrent()
        assertTrue(session.turns.isEmpty())
        assertFalse(session.isWorking)
        assertNull(returned)
    }

    @Test fun anErrorThatComesInAfterClearingOrStoppingChangesNothing() {
        ask()
        wire.close(IOException())
        session.clear()
        scope.runCurrent()
        assertNull(returned)
        assertNull(session.trouble)
        var times = 0
        session.ask("When?") { times++; true }
        scope.runCurrent()
        wire.close(IOException())
        session.stop()
        scope.runCurrent()
        assertEquals(1, times)
        assertNull(session.trouble)
    }

    @Test fun aCloserLookThatWasCutShortCanBeTakenAgain() {
        ask()
        comes(Found.Text("Soon"))
        ends()
        session.lookDeeper()
        scope.runCurrent()
        comes(Found.Text("-"))
        session.stop()
        scope.runCurrent()
        assertNull(session.turns.single().closer)
        session.lookDeeper()
        scope.runCurrent()
        comes(Found.Text("- **More:** yes"))
        ends(IOException())
        val cut = session.turns.single().closer
        assertEquals(Trouble.Offline, cut!!.trouble)
        session.lookDeeper()
        scope.runCurrent()
        assertTrue(session.isWorking)
        ends(IOException())
        // The second try came to nothing, so the first stays.
        assertEquals(cut, session.turns.single().closer)
    }

    @Test fun lookingDeeperIntoAFollowUpHearsWhatCameBefore() {
        ask()
        comes(Found.Text("Soon"))
        ends()
        ask("And in Rome?")
        comes(Found.Text("Later"))
        ends()
        session.lookDeeper()
        scope.runCurrent()
        assertEquals(listOf("When?", "Soon", "And in Rome?", "Later", DEEPER), said.map { it.text })
        comes(Found.Text("- **More:** yes"))
        ends(IOException())
        // One that broke off isn't part of it.
        session.lookDeeper()
        scope.runCurrent()
        assertEquals(listOf("When?", "Soon", "And in Rome?", "Later", DEEPER), said.map { it.text })
    }

    @Test fun aFollowUpHearsEarlierAnswersWithoutTheirCitations() {
        ask()
        comes(Found.Pages(listOf(page(1, "a"))), Found.Text("Soon. [1]\n\nIt is **near**. [1]"))
        ends()
        ask("How soon?")
        assertEquals("Soon.\n\nIt is near.", said[1].text)
    }

    @Test fun aQuestionWithNoPlaceToGoBackToWaits() {
        room = false
        ask()
        ends(IOException())
        assertEquals("When?", session.waiting?.question)
        ask(session.waiting!!.question)
        assertNull(session.waiting)
        // Stopped by someone who is writing the next one.
        session.stop()
        assertNull(session.waiting)
    }

    @Test fun askingAgainNeverLeavesLessThanThereWas() {
        ask()
        comes(Found.Text("Three long paragraphs"))
        ends(IOException())
        val old = session.turns.single()
        session.again()
        scope.runCurrent()
        assertEquals(listOf("When?"), said.map { it.text })
        comes(Found.Text("The"))
        ends(Refused(Trouble.Credit))
        assertEquals(old, session.turns.single())
        assertEquals(Trouble.Credit, old.first.trouble)
        session.providerChanged()
        assertEquals(Trouble.Service, old.first.trouble)
        session.again()
        scope.runCurrent()
        comes(Found.Text("The"))
        session.stop()
        assertEquals(old, session.turns.single())
        session.again()
        scope.runCurrent()
        comes(Found.Text("Soon"))
        ends()
        assertEquals("Soon", session.turns.single().first.text)
        assertNull(session.turns.single().first.trouble)
    }

    @Test fun onlyWhatBelongsToTheAnswerStays() {
        ask()
        comes(Found.Text("Let me look."), Found.Keep(0), Found.Text("Soon. "), Found.Text("Let me check."), Found.Keep(5))
        assertEquals("Soon.", session.turns.single().first.text)
        ends()
        assertTrue(session.turns.single().first.isWhole)
    }

    @Test fun aQuestionThatIsDeclinedGoesBackToTheField() {
        ask()
        comes(Found.Text("It is"), Found.Keep(0))
        ends(Refused(Trouble.Declined))
        assertEquals("When?", returned)
        assertEquals(Trouble.Declined, session.trouble)
        // Another provider may see it differently.
        session.providerChanged()
        assertNull(session.trouble)
    }

    @Test fun whatCannotBeReadIsOnlyBlamedWhereSomethingWasAdded() {
        ask()
        ends(Refused(Trouble.Unread))
        assertEquals(Trouble.Service, session.trouble)
        session.ask("What is this?", listOf(Attachment("a.pdf", Kind.Pdf, byteArrayOf(1)))) { true }
        scope.runCurrent()
        ends(Refused(Trouble.Unread))
        assertEquals(Trouble.Unread, session.trouble)
    }

    @Test fun anotherKeyClearsWhatWasSaidOfTheLast() {
        ask()
        ends(Refused(Trouble.Key))
        assertEquals(Trouble.Key, session.trouble)
        session.providerChanged()
        assertNull(session.trouble)
    }
}
