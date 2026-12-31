package com.gregmking.modemade.search

import android.speech.SpeechRecognizer
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = TestApp::class)
class ListeningTest {
    private val app = RuntimeEnvironment.getApplication() as TestApp
    private val ears = FakeEars()
    private val listening = Listening(ears, app.settings)
    private var words = ""
    private var ends = 0

    private fun start(before: String = "") {
        words = before
        listening.start(before) { words = it }
    }
    private fun pass(millis: Long) = shadowOf(app.mainLooper).idleFor(Duration.ofMillis(millis))
    /** The pipe has threads of its own. */
    private fun until(isSo: () -> Boolean) {
        val end = System.nanoTime() + 5_000_000_000
        while (!isSo()) {
            assertTrue("in time", System.nanoTime() < end)
            Thread.sleep(5)
            pass(0)
        }
    }

    @Test fun `a pause ends nothing, whatever the recognizer thinks`() {
        start("Tell me ")
        ears.last.partly("which")
        assertEquals("Tell me which", words)
        ears.last.result("which night")
        pass(300)
        assertEquals(2, ears.started.size)
        ears.last.error(SpeechRecognizer.ERROR_NO_MATCH)
        pass(300)
        ears.last.error(SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
        pass(300)
        // A minute of thinking.
        pass(60_000)
        assertTrue(listening.isActive)
        assertEquals("Tell me which night", words)
        ears.last.partly("is best")
        assertEquals("Tell me which night is best", words)
        // The microphone stayed on all the while.
        assertEquals(1, ears.microphones)
        assertTrue(ears.isOn && ears.isQuiet)
    }

    @Test fun `a recognizer that goes on by itself is left to it`() {
        start()
        ears.last.partly("Which")
        ears.last.segment("Which night")
        ears.last.partly("")
        ears.last.partly("is")
        ears.last.segment("is best?")
        assertEquals("Which night is best?", words)
        assertEquals(1, ears.started.size)
        assertEquals(true, ears.last.onDevice)
    }

    @Test fun `nothing that is said while it starts again gets lost or out of order`() {
        start()
        for (i in 1..5) ears.sound(fill = i.toByte())
        val first = ears.last
        until { first.heard.size() == 5 * TENTH }
        first.result("one")
        for (i in 6..9) ears.sound(fill = i.toByte())
        pass(300)
        until { ears.started.size == 2 && ears.last.heard.size() == 4 * TENTH }
        ears.sound(fill = 10)
        listening.end(3000) { ends++ }
        until { ears.last.isDone }
        assertEquals((1..10).toList(), (first.heard.toByteArray() + ears.last.heard.toByteArray()).toList().chunked(TENTH).map { it.distinct().single().toInt() })
        assertEquals(0, ends)
        ears.last.result("two")
        assertEquals("one two", words)
        assertEquals(1, ends)
        assertFalse(listening.isActive || ears.isQuiet)
    }

    @Test fun `the last words are waited for, but not for ever`() {
        start()
        ears.last.partly("Which")
        listening.end(3000) { ends++ }
        assertTrue(listening.isEnding && !ears.isOn)
        ears.last.partly("Which night")
        pass(2900)
        assertEquals(0, ends)
        pass(200)
        assertEquals(1, ends)
        assertEquals("Which night", words)
        // Too late.
        ears.last.partly("Which nightmare")
        assertEquals("Which night", words)
    }

    @Test fun `who stopped talking a while ago doesn't wait at all`() {
        start()
        ears.last.partly("Which night")
        pass(5000)
        listening.end(3000) { ends++ }
        assertEquals(1, ends)
        assertEquals("Which night", words)
    }

    @Test fun `a slow recognizer gets time for its first words, even long after they were said`() {
        start()
        ears.sound()
        pass(5000)
        listening.end(3000) { ends++ }
        assertEquals(0, ends)
        ears.last.result("Which night")
        until { ends == 1 || ears.last.isDone }
        pass(3000)
        assertEquals("Which night", words)
        assertEquals(1, ends)
        // There is nothing to wait for where nothing was said.
        start()
        ears.sound(loudness = 0f)
        pass(5000)
        listening.end(3000) { ends++ }
        assertEquals(2, ends)
    }

    @Test fun `stopping between two goes doesn't turn the microphone on again`() {
        app.settings.deafWays = setOf(Way.Private)
        start()
        assertNull(ears.last.sound)
        ears.last.result("Which night")
        val goes = ears.started.size
        listening.end(3000) { ends++ }
        assertEquals(1, ends)
        pass(1000)
        assertEquals(goes, ears.started.size)
    }

    @Test fun `stopping while it is about to be sent only stops`() {
        start()
        ears.last.partly("Which")
        listening.end(3000) { ends++ }
        listening.end(1000)
        assertFalse(listening.isActive)
        pass(5000)
        assertEquals(0, ends)
    }

    @Test fun `a recognizer that doesn't take sound listens by itself, from then on`() {
        ears.takesSound = false
        start()
        repeat(80) { ears.sound(); Thread.sleep(1) }
        pass(0)
        assertNull(ears.last.sound)
        assertFalse(ears.isOn)
        ears.last.ready()
        assertTrue(listening.isOn)
        // A call would have looked the same.
        assertEquals(emptySet<Way>(), app.settings.deafWays)
        ears.last.result("Which night")
        assertEquals(setOf(Way.Private), app.settings.deafWays)
        pass(300)
        assertEquals(3, ears.started.size)
        ears.last.partly("is best")
        listening.end(3000) { ends++ }
        assertTrue(ears.last.isFinished)
        ears.last.result("is best?")
        assertEquals("Which night is best?", words)
        start()
        assertNull(ears.last.sound)
    }

    @Test fun `one that is done before it has heard anything doesn't take sound either`() {
        ears.takesSound = false
        start()
        repeat(3) {
            ears.last.error(SpeechRecognizer.ERROR_NO_MATCH)
            pass(300)
        }
        assertNull(ears.last.sound)
    }

    @Test fun `without the language on the phone, the standard one takes over`() {
        start()
        ears.sound(fill = 7)
        ears.last.error(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)
        assertEquals(false, ears.last.onDevice)
        assertTrue(listening.isActive)
        assertEquals(emptySet<Way>(), app.settings.deafWays)
    }

    @Test fun `it says why nobody is listening, and keeps the words`() {
        ears.isAllowed = false
        start()
        assertEquals(Deaf.NotAllowed, listening.trouble)
        ears.isAllowed = true
        ears.isBusy = true
        start()
        assertEquals(Deaf.Busy, listening.trouble)
        ears.isBusy = false
        start("Which")
        ears.last.partly("night")
        repeat(3) {
            ears.last.error(SpeechRecognizer.ERROR_NETWORK)
            pass(1000)
        }
        assertEquals(Deaf.Offline, listening.trouble)
        assertEquals("Which night", words)
        assertFalse(listening.isActive || ears.isOn)
        ears.kinds = emptySet()
        start()
        assertEquals(Deaf.Failed, listening.trouble)
    }

    @Test fun `a call takes the microphone`() {
        start()
        repeat(40) { ears.sound() }
        until { ears.last.heard.size() == 40 * TENTH }
        ears.last.partly("Which")
        ears.lose()
        pass(0)
        assertEquals(Deaf.Busy, listening.trouble)
        assertEquals("Which", words)
    }

    @Test fun `after two minutes without a word the microphone goes off`() {
        start()
        pass(100_000)
        ears.last.partly("Which")
        pass(100_000)
        assertTrue(ears.isOn)
        pass(25_000)
        assertFalse(ears.isOn || listening.isActive)
        assertNull(listening.trouble)
        assertEquals("Which", words)
    }

    private fun startVoice(before: String = "") {
        app.settings.usesVoice = true
        ears.hasVoice = true
        start(before)
        assertNull(ears.last.onDevice)
    }

    @Test fun `Modemade Voice writes only for whoever turned it on, and gets time for its last words`() {
        ears.hasVoice = true
        start()
        assertEquals(true, ears.last.onDevice)
        listening.cancel()
        startVoice()
        repeat(3) { ears.sound() }
        pass(0)
        ears.last.partly("um which night")
        pass(5000)
        listening.end(1000) { ends++ }
        pass(5000)
        assertEquals(0, ends)
        ears.last.result("Which night?")
        assertEquals("Which night?", words)
        assertEquals(1, ends)
    }

    @Test fun `the phone's own recognizer hears everything that Voice couldn't write down`() {
        startVoice()
        for (i in 1..5) ears.sound(fill = i.toByte())
        val voice = ears.last
        until { voice.heard.size() == 5 * TENTH }
        ears.sound(fill = 6)
        voice.error(SpeechRecognizer.ERROR_SERVER)
        ears.sound(fill = 7)
        assertEquals(true, ears.last.onDevice)
        until { ears.last.heard.size() == 7 * TENTH }
        assertEquals((1..7).toList(), ears.last.heard.toByteArray().toList().chunked(TENTH).map { it.distinct().single().toInt() })
        assertNull(listening.trouble)
        assertEquals(emptySet<Way>(), app.settings.deafWays)
        // It was taken away since.
        listening.cancel()
        ears.hasVoice = false
        start()
        assertEquals(true, ears.last.onDevice)
    }

    @Test fun `if Voice fails halfway, the words stay and it says so`() {
        startVoice()
        ears.last.partly("Which")
        ears.last.error(SpeechRecognizer.ERROR_NETWORK)
        assertEquals(Deaf.Voice, listening.trouble)
        assertEquals("Which", words)
        assertFalse(listening.isActive || ears.isOn)
        // The same if nothing comes back at all, also after something that was typed.
        startVoice("Tell me")
        ears.sound()
        pass(0)
        listening.end(3000) { ends++ }
        pass(7000)
        assertEquals(Deaf.Voice, listening.trouble)
        assertEquals(0, ends)
    }

    @Test fun `spaces, only where a language has them`() {
        assertEquals("one two", join("one", "two"))
        assertEquals("two", join("", "two"))
        assertEquals("今日は天気", join("今日は", "天気"))
    }

    @Test fun `a constant offset is no sound`() {
        assertEquals(0f, loudness(ByteArray(TENTH) { if (it % 2 == 0) 0 else 20 }), 0.0001f)
        assertEquals(0.5f, loudness(ByteArray(TENTH) { if (it % 2 == 0) 0 else if (it % 4 == 1) 64 else -64 }), 0.01f)
    }
}
