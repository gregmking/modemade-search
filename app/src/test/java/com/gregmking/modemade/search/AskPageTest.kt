package com.gregmking.modemade.search

import android.app.Activity
import android.app.Notification
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.time.Duration
import java.util.concurrent.TimeUnit
import mockwebserver3.MockResponse
import mockwebserver3.SocketEffect
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowPowerManager
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.util.ReflectionHelpers

private const val QUESTION = "When is the best night to see the Quadrantids?"

/** The whole way from the field to an answer, against a server that plays back a recording. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = TestApp::class, qualifiers = "w411dp-h914dp-420dpi")
class AskPageTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val app get() = RuntimeEnvironment.getApplication() as TestApp
    private var opened: ActivityScenario<out ComponentActivity>? = null

    @Before fun start() = app.server.start()
    @After fun stop() {
        opened?.close()
        app.server.close()
    }

    private fun text(id: Int, vararg with: Any) = app.getString(id, *with)
    private fun sites(count: Int) = app.resources.getQuantityString(R.plurals.sites, count, count)
    private fun node(id: Int) = rule.onNodeWithText(text(id))
    private fun button(id: Int) = rule.onNodeWithContentDescription(text(id))
    private val field: SemanticsNodeInteraction get() = rule.onNode(hasSetTextAction())
    /** Also lets the main thread go on. */
    private fun until(isSo: () -> Boolean) = rule.waitUntil(10_000) { rule.waitForIdle(); isSo() }
    private fun waitFor(words: String) = until { rule.onAllNodesWithText(words, substring = true).fetchSemanticsNodes().isNotEmpty() }
    /** One look has a word for it, the other a picture. */
    private val copy get() = rule.onNode((hasText(text(R.string.copy)) or hasContentDescription(text(R.string.copy))) and hasClickAction())
    private fun waitForAnswer() = until { app.session.turns.isNotEmpty() && !app.session.isWorking }.also { rule.waitForIdle(); copy.assertExists() }
    private fun keep(name: String) { rule.waitForIdle(); rule.onRoot().captureToImage().asAndroidBitmap().keep(name) }

    private fun open(withKey: Boolean = true) {
        if (withKey) app.connect()
        opened = ActivityScenario.launch(SearchActivity::class.java)
    }
    private fun answers(body: String = recorded("first"), code: Int = 200, change: MockResponse.Builder.() -> Unit = {}) =
        app.server.enqueue(MockResponse.Builder().code(code).body(body).apply(change).build())
    private fun ask(question: String = QUESTION) {
        field.performTextInput(question)
        button(R.string.ask_send).performClick()
    }

    private fun wholeWay(look: String) {
        open()
        button(R.string.ask_hint).assertExists()
        keep("ask-$look")
        answers { headersDelay(1500, TimeUnit.MILLISECONDS) }
        ask()
        waitFor(text(R.string.searching))
        keep("searching-$look")
        waitForAnswer()
        rule.onNodeWithText(QUESTION).assertExists()
        keep("answer-$look")
        rule.onAllNodesWithText(sites(10))[0].performScrollTo().performClick()
        waitFor(text(R.string.in_answer))
        node(R.string.also_read).assertExists()
        keep("sources-$look")
        opened!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitForAnswer()
        answers(recorded("deeper")) { headersDelay(1500, TimeUnit.MILLISECONDS) }
        node(R.string.deeper).performScrollTo().performClick()
        waitFor(text(R.string.deeper_working))
        keep("deeper-$look")
        waitForAnswer()
        node(R.string.closer).assertExists()
        node(R.string.deeper).assertDoesNotExist()
        keep("closer-$look")
    }
    @Test fun `a question gets its answer, in light`() = wholeWay("light")
    @Test @Config(qualifiers = "+night") fun `a question gets its answer, in the dark`() = wholeWay("dark")

    @Test fun `someone's own instructions go along`() {
        app.settings.saveWishes("Answer in Dutch")
        open()
        answers()
        ask()
        waitForAnswer()
        assertTrue("Answer in Dutch" in app.server.takeRequest().body!!.utf8())
    }

    @Test fun `offline, the question goes back to the field and can be sent again`() {
        open()
        app.server.enqueue(MockResponse.Builder().onRequestStart(SocketEffect.CloseSocket()).build())
        ask()
        waitFor(text(R.string.offline))
        rule.onNode(hasSetTextAction() and hasText(QUESTION)).assertExists()
        keep("offline")
        answers()
        node(R.string.try_again).performClick()
        waitForAnswer()
        node(R.string.offline).assertDoesNotExist()
    }

    @Test fun `a key that is refused leads to the page for it`() {
        open()
        answers("""{"error":{"type":"invalid_api_key"}}""", 401)
        ask()
        waitFor(text(R.string.refused, "Perplexity"))
        node(R.string.check_key).performClick()
        rule.waitForIdle()
        opened!!.onActivity { assertEquals(SettingsActivity::class.java.name, shadowOf(it).nextStartedActivityForResult.intent.component!!.className) }
        // With a new key nothing is wrong any more.
        opened!!.onActivity { app.session.providerChanged() }
        rule.waitForIdle()
        rule.onNodeWithText(text(R.string.refused, "Perplexity")).assertDoesNotExist()
    }

    @Test fun `taking the key away erases what was asked`() {
        open()
        answers()
        ask()
        waitForAnswer()
        app.settings.removeKey(app.perplexity)
        opened!!.onActivity {
            (it as SearchActivity).openSettings(Place.Key)
            shadowOf(it).receiveResult(shadowOf(it).nextStartedActivityForResult.intent, SettingsActivity.LEFT, Intent())
            assertTrue(it.isFinishing)
        }
        assertTrue(app.session.turns.isEmpty())
    }

    @Test fun `a question waits while the next one is being written`() {
        open()
        answers("", 500) { headersDelay(3, TimeUnit.SECONDS) }
        ask()
        waitFor(text(R.string.searching))
        field.performTextInput("and in")
        waitFor(text(R.string.service, "Perplexity"))
        rule.onNode(hasSetTextAction() and hasText("and in")).assertExists()
        // Nothing else on the page says which question that was.
        rule.onNodeWithText(text(R.string.waiting, QUESTION, text(R.string.service_detail))).assertExists()
        keep("waiting")
        answers()
        node(R.string.try_again).performClick()
        waitForAnswer()
        assertEquals(QUESTION, app.session.turns.single().question)
        rule.onNode(hasSetTextAction() and hasText("and in")).assertExists()
    }

    @Test fun `leaving while it closes erases too`() {
        open()
        answers()
        ask()
        waitForAnswer()
        opened!!.onActivity { app.ask.close() }
        opened!!.moveToState(Lifecycle.State.CREATED)
        assertTrue(app.session.turns.isEmpty())
        assertTrue(app.ask.isOpen)
    }

    @Test fun `once it has closed, nothing comes in again until the next time`() {
        open()
        rule.waitForIdle()
        assertEquals(1f, app.ask.entrance)
        opened!!.onActivity { app.ask.close() }
        until { app.ask.isOpen }
        rule.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        assertEquals(0f, app.ask.entrance)
    }

    @Test fun `something kept comes in like something new`() {
        answered()
        opened!!.onActivity { (it as SearchActivity).onUserLeaveHint() }
        opened!!.close()
        assertEquals(1f, app.ask.entrance)
        rule.mainClock.autoAdvance = false
        opened = ActivityScenario.launch(SearchActivity::class.java)
        assertTrue(app.ask.entrance < 1f)
        rule.mainClock.autoAdvance = true
        until { app.ask.entrance == 1f }
        rule.onNodeWithText(QUESTION).assertExists()
    }

    @Test fun `a page that stayed comes in anew when it is asked for, but not while it can be seen`() {
        answered()
        opened!!.onActivity { InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, SearchActivity.intent(app)) }
        assertEquals(1f, app.ask.entrance)
        opened!!.moveToState(Lifecycle.State.CREATED)
        rule.mainClock.autoAdvance = false
        opened!!.onActivity { InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, SearchActivity.intent(app)) }
        assertTrue(app.ask.entrance < 1f)
        opened!!.moveToState(Lifecycle.State.RESUMED)
        rule.mainClock.autoAdvance = true
        until { app.ask.entrance == 1f }
        rule.onNodeWithText(QUESTION).assertExists()
    }

    @Test fun `an answer that breaks off stays, and can be asked for again`() {
        open()
        answers(recorded("first").substringBefore("event: response.output_text.done"))
        ask()
        waitFor(text(R.string.unfinished))
        keep("unfinished")
        answers()
        node(R.string.try_again).performClick()
        until { !app.session.isWorking }
        rule.waitForIdle()
        node(R.string.unfinished).assertDoesNotExist()
        assertEquals(1, app.session.turns.size)
    }

    @Test fun `stop gives the question back`() {
        open()
        answers { headersDelay(20, TimeUnit.SECONDS) }
        ask()
        waitFor(text(R.string.searching))
        button(R.string.ask_stop).performClick()
        rule.waitForIdle()
        rule.onNode(hasSetTextAction() and hasText(QUESTION)).assertExists()
        node(R.string.offline).assertDoesNotExist()
    }

    @Test fun `a follow-up stands below, and Perplexity hears what came before`() {
        open()
        answers()
        ask()
        waitForAnswer()
        app.server.takeRequest()
        answers()
        ask("And from the city?")
        until { !app.session.isWorking }
        rule.waitForIdle()
        rule.onNodeWithText("And from the city?").assertIsDisplayed()
        keep("follow-up")
        assertEquals(3, JSONObject(app.server.takeRequest().body!!.utf8()).getJSONArray("input").length())
    }

    /** Ten pages came back from the search. */
    private fun plainly(words: String) = recorded("first").lineSequence().filterNot { "output_text" in it || "content_part" in it }.joinToString("\n")
        .replaceFirst("event: response.completed", "event: response.output_text.delta\ndata: {\"type\": \"response.output_text.delta\", \"delta\": \"$words\"}\n\nevent: response.completed")
    private val photo = Attachment("Photo", Kind.Photo, byteArrayOf(1, 2))
    private fun askAbout(words: String, attachments: List<Attachment>) {
        answers(plainly(words))
        rule.runOnUiThread { app.session.ask("What does it say?", attachments) { false } }
        until { app.session.turns.isNotEmpty() && !app.session.isWorking }
        rule.waitForIdle()
        assertEquals(10, app.session.turns.last().first.sources.size)
    }

    @Test fun `an answer from a photo shows no pages it does not cite, nor does a follow-up`() {
        open()
        askAbout("It says DOCK 47.", listOf(photo))
        rule.onNodeWithText("It says DOCK 47.").assertExists()
        rule.onNodeWithText(sites(10)).assertDoesNotExist()
        node(R.string.no_sources).assertDoesNotExist()
        keep("photo-answer")
        askAbout("White on blue.", emptyList())
        rule.onNodeWithText("White on blue.").assertExists()
        rule.onNodeWithText(sites(10)).assertDoesNotExist()
        node(R.string.no_sources).assertDoesNotExist()
    }

    @Test fun `an answer about a photo that cites a page shows them all`() {
        open()
        askAbout("It says DOCK 47.\\n\\nThat is a pier. [web:1]", listOf(photo))
        rule.onNodeWithText(sites(10)).assertExists()
    }

    @Test fun `without a photo, pages show even when none is cited`() {
        open()
        askAbout("It says DOCK 47.", emptyList())
        rule.onNodeWithText(sites(10)).assertExists()
    }

    @Test fun `what has to stand under an answer is shared with it, also once someone else answers, and not copied`() {
        app.connect(app.grok)
        open(withKey = false)
        answers(recorded("grok"))
        ask()
        waitForAnswer()
        app.connect(app.claude)
        copy.performScrollTo().performClick()
        assertFalse("Grok" in app.getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text)
        rule.onNode(hasText(text(R.string.share)) or hasContentDescription(text(R.string.share))).performScrollTo().performClick()
        val sent = shadowOf(app).nextStartedActivity.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertTrue(sent.getStringExtra(Intent.EXTRA_TEXT)!!.endsWith("\n\nCreated with Grok"))
    }

    @Test fun `it is shared too when only the closer look is theirs`() {
        open()
        answers()
        ask()
        waitForAnswer()
        app.connect(app.grok)
        answers(recorded("grok"))
        node(R.string.deeper).performScrollTo().performClick()
        until { app.session.turns.last().closer?.isWhole == true }
        rule.waitForIdle()
        rule.onNode(hasText(text(R.string.share)) or hasContentDescription(text(R.string.share))).performScrollTo().performClick()
        val sent = shadowOf(app).nextStartedActivity.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertTrue(sent.getStringExtra(Intent.EXTRA_TEXT)!!.endsWith("\n\nCreated with Grok"))
    }

    @Test fun `copied text is marked as private`() {
        open()
        answers()
        ask()
        waitForAnswer()
        copy.performScrollTo().performClick()
        val clip = app.getSystemService(ClipboardManager::class.java).primaryClip!!
        assertTrue(clip.getItemAt(0).text.startsWith("The Quadrantids are best viewed"))
        assertTrue(clip.description.extras.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE))
    }

    @Test fun `turning the phone keeps everything, and closing keeps nothing`() {
        open()
        answers()
        ask()
        waitForAnswer()
        field.performTextInput("half a")
        opened!!.recreate()
        waitForAnswer()
        rule.onNode(hasSetTextAction() and hasText("half a")).assertExists()
        opened!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        until { app.session.turns.isEmpty() }
        assertEquals("", app.ask.field.text.toString())
        opened!!.onActivity { assertTrue(it.isFinishing) }
    }

    @Test fun `without a key it starts with the page for one, and leaves with it`() {
        open(withKey = false)
        opened!!.onActivity {
            val page = shadowOf(it).nextStartedActivityForResult
            assertEquals(SettingsActivity::class.java.name, page.intent.component!!.className)
            // The icon was tapped: back to the page.
            shadowOf(it).receiveResult(page.intent, Activity.RESULT_CANCELED, Intent())
            assertFalse(it.isFinishing)
            val next = shadowOf(it).nextStartedActivityForResult
            shadowOf(it).receiveResult(next.intent, SettingsActivity.LEFT, Intent())
            assertTrue(it.isFinishing)
        }
    }

    @Test fun `a key can be taken away`() {
        app.connect()
        opened = ActivityScenario.launch(SettingsActivity.intent(app, Place.Key))
        node(R.string.key_remove).performClick()
        rule.waitForIdle()
        assertFalse(app.settings.hasKey(app.perplexity))
        assertEquals("", app.settings.key(app.perplexity))
        node(R.string.key_remove).assertDoesNotExist()
    }

    @Test fun `nothing that was asked or answered is written down`() {
        open()
        answers()
        ask()
        waitForAnswer()
        opened!!.recreate()
        val kept = app.dataDir.walk().filter { it.isFile }.filter { file -> file.readBytes().decodeToString().let { "Quadrantids" in it } }.toList()
        assertEquals(emptyList<Any>(), kept)
        assertNull(org.robolectric.shadows.ShadowLog.getLogs().find { "Quadrantids" in it.msg.orEmpty() })
    }

    @Test fun `a closer look that fails leaves the answer, and can be tried again`() {
        open()
        answers()
        ask()
        waitForAnswer()
        answers("", 500)
        node(R.string.deeper).performScrollTo().performClick()
        waitFor(text(R.string.not_deeper))
        node(R.string.deeper).assertDoesNotExist()
        keep("not-deeper")
        answers(recorded("deeper"))
        node(R.string.try_again).performClick()
        waitForAnswer()
        node(R.string.closer).assertExists()
        node(R.string.not_deeper).assertDoesNotExist()
    }

    /** Leaves for so many seconds, with the time passing only by the clock or also for the app. */
    private fun away(seconds: Long, isPaused: Boolean = false, back: Boolean = true) {
        opened!!.moveToState(Lifecycle.State.CREATED)
        if (isPaused) ShadowSystemClock.simulateDeepSleep(Duration.ofSeconds(seconds)) else shadowOf(app.mainLooper).idleFor(Duration.ofSeconds(seconds))
        if (back) opened!!.moveToState(Lifecycle.State.RESUMED)
    }
    private fun answered() {
        open()
        answers()
        ask()
        waitForAnswer()
    }

    @Test fun `an answer is still there just before two minutes`() {
        answered()
        away(119)
        assertEquals(1, app.session.turns.size)
        // The time starts over.
        away(119)
        waitForAnswer()
    }

    @Test fun `and erased after them, without anyone coming back`() {
        answered()
        away(121, back = false)
        assertTrue(app.isEmpty)
        opened!!.moveToState(Lifecycle.State.RESUMED)
        rule.waitForIdle()
        rule.onNodeWithText(QUESTION).assertDoesNotExist()
        button(R.string.ask_hint).assertExists()
    }

    @Test fun `an app that was paused shows nothing old either`() {
        answered()
        away(121, isPaused = true)
        assertTrue(app.isEmpty)
        rule.waitForIdle()
        rule.onNodeWithText(QUESTION).assertDoesNotExist()
    }

    @Test fun `the alarm erases what a paused app could not`() {
        answered()
        away(121, isPaused = true, back = false)
        assertFalse(app.isEmpty)
        EraseReceiver().onReceive(app, Intent())
        assertTrue(app.isEmpty)
    }

    @Test fun `a source can be read for ten minutes, once`() {
        answered()
        rule.onAllNodesWithText(sites(10))[0].performScrollTo().performClick()
        waitFor(text(R.string.in_answer))
        shadowOf(app).checkActivities(false)
        rule.onNodeWithText("Quadrantids Meteor Shower").performClick()
        away(599)
        assertFalse(app.isEmpty)
        away(121, back = false)
        assertTrue(app.isEmpty)
    }

    @Test fun `a citation opens its page, and the answer is there for as long as after any source`() {
        answered()
        val cited = app.session.turns.last().first.cited.first()
        shadowOf(app).checkActivities(false)
        rule.onAllNodes(SemanticsMatcher("opens a page") { it.config.getOrNull(SemanticsActions.OnClick)?.label == text(R.string.open) })[0].performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(cited.url, shadowOf(app).nextStartedActivity.dataString)
        node(R.string.in_answer).assertDoesNotExist()
        away(599)
        assertFalse(app.isEmpty)
    }

    @Test fun `half a question is kept and erased the same way`() {
        open()
        field.performTextInput("half a")
        away(60)
        rule.onNode(hasSetTextAction() and hasText("half a")).assertExists()
        away(121)
        rule.waitForIdle()
        rule.onNode(hasSetTextAction() and hasText("half a")).assertDoesNotExist()
    }

    @Test fun `a search that is left finishes, and Android is told only that`() {
        open()
        answers { headersDelay(2, TimeUnit.SECONDS) }
        ask()
        waitFor(text(R.string.searching))
        opened!!.moveToState(Lifecycle.State.CREATED)
        val started = shadowOf(app).nextStartedService
        assertEquals(FinishService::class.java.name, started.component!!.className)
        val service = Robolectric.buildService(FinishService::class.java, started).create().startCommand(0, 1)
        assertEquals(text(R.string.finishing), shadowOf(service.get()).lastForegroundNotification.extras.getString(Notification.EXTRA_TITLE))
        assertTrue(ShadowPowerManager.getLatestWakeLock().isHeld)
        for (i in 0 until 100) {
            if (!app.session.isWorking) break
            Thread.sleep(100)
            shadowOf(app.mainLooper).idle()
        }
        assertTrue(app.session.turns.single().first.isWhole)
        assertEquals(FinishService::class.java.name, shadowOf(app).nextStoppedService.component!!.className)
        service.destroy()
        assertFalse(ShadowPowerManager.getLatestWakeLock().isHeld)
        opened!!.moveToState(Lifecycle.State.RESUMED)
        waitForAnswer()
    }

    @Test fun `nothing runs on after an answer is complete`() {
        answered()
        opened!!.moveToState(Lifecycle.State.CREATED)
        assertNull(shadowOf(app).nextStartedService)
    }

    @Test fun `a source opened beside the panel doesn't count for the next time`() {
        answered()
        app.leaving.isReading = true
        opened!!.moveToState(Lifecycle.State.STARTED)
        opened!!.moveToState(Lifecycle.State.RESUMED)
        away(121, back = false)
        assertTrue(app.isEmpty)
    }

    @Test fun `ten minutes are the most, for a source too`() {
        answered()
        app.leaving.isReading = true
        away(601, back = false)
        assertTrue(app.isEmpty)
    }

    @Test fun `a closer look that fails again says why it did now`() {
        answered()
        val turn = app.session.turns.single()
        answers(recorded("deeper").lines().let { it.take(it.size / 2) }.joinToString("\n"))
        node(R.string.deeper).performScrollTo().performClick()
        waitFor(text(R.string.unfinished))
        assertTrue(turn.closer!!.blocks.isNotEmpty())
        // It is tried twice before it counts.
        repeat(2) { answers("", 429) }
        node(R.string.try_again).performClick()
        waitFor(text(R.string.not_deeper))
        node(R.string.busy_detail).assertExists()
        assertTrue(turn.closer!!.blocks.isNotEmpty())
    }

    @Test fun `going elsewhere puts the page away, and coming back finds the same place`() {
        answered()
        rule.onAllNodesWithText(sites(10))[0].performScrollTo().performClick()
        waitFor(text(R.string.in_answer))
        opened!!.onActivity { app.reading.list.dispatchRawDelta(200f) }
        rule.waitForIdle()
        val place = app.reading.list.value
        assertTrue(place > 0)
        opened!!.onActivity { (it as SearchActivity).onUserLeaveHint() }
        opened!!.close()
        opened = ActivityScenario.launch(SearchActivity::class.java)
        waitFor(text(R.string.in_answer))
        assertEquals(place, app.reading.list.value)
    }

    @Test fun `a second panel takes the place of the first, with everything in it`() {
        answered()
        val first = app.panel!!
        // What shows that it listens never stands still.
        rule.mainClock.autoAdvance = false
        app.settings.listensFirst = true
        shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        ActivityScenario.launch<SearchActivity>(Intent(app, SearchActivity::class.java).setAction(Intent.ACTION_ASSIST)).use { second ->
            // It was in sight, so nothing comes in again.
            assertEquals(1f, app.ask.entrance)
            rule.mainClock.advanceTimeBy(1500)
            rule.waitForIdle()
            assertTrue(first.isFinishing)
            opened!!.close()
            second.onActivity { assertFalse(it.isFinishing); assertTrue(app.panel === it) }
            rule.onNodeWithText(QUESTION).assertExists()
            assertEquals(1, app.session.turns.size)
            // The first one going doesn't stop what was started in the second.
            assertTrue(app.listening.isActive)
        }
        assertNull(app.panel)
    }

    @Test fun `a panel under the photo picker stays there, though it can still be seen`() {
        answered()
        val first = app.panel!!
        button(R.string.add_something).performClick()
        rule.waitForIdle()
        node(R.string.photos).performClick()
        rule.waitForIdle()
        opened!!.moveToState(Lifecycle.State.STARTED)
        app.settings.listensFirst = true
        rule.runOnUiThread { assertFalse(first.heldAgain()) }
        assertFalse(app.listening.isActive)
        repeat(2) {
            ActivityScenario.launch(SearchActivity::class.java).use { over ->
                var second: SearchActivity? = null
                over.onActivity { second = it }
                rule.waitForIdle()
                // Android starts it again too, when someone comes back to the one over it.
                rule.runOnUiThread { for (step in listOf("onStop", "onStart")) ReflectionHelpers.callInstanceMethod<Unit>(first, step) }
                rule.waitForIdle()
                assertTrue(app.panel === second)
                assertFalse(second!!.isFinishing)
                rule.runOnUiThread { app.ask.close() }
                // Closed by the one that shows it, and only that one.
                until { second!!.isFinishing }
                assertFalse(first.isFinishing)
                assertTrue(app.session.turns.isEmpty())
            }
        }
        opened!!.moveToState(Lifecycle.State.RESUMED)
        assertTrue(app.panel === first)
        button(R.string.ask_hint).assertExists()
        rule.runOnUiThread { app.ask.close() }
        until { first.isFinishing }
    }

    @Test fun `asked for again while it closes, it stays and is empty`() {
        answered()
        rule.mainClock.autoAdvance = false
        opened!!.onActivity {
            app.ask.close()
            assertFalse((it as SearchActivity).heldAgain())
            InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, SearchActivity.intent(app))
        }
        rule.mainClock.autoAdvance = true
        until { app.ask.entrance == 1f }
        assertTrue(app.session.turns.isEmpty())
        opened!!.onActivity { assertFalse(it.isFinishing) }
        button(R.string.ask_hint).assertExists()
    }

    @Test fun `a panel under a source stays there, and is the one again afterwards`() {
        answered()
        val first = app.panel!!
        app.settings.listensFirst = false
        opened!!.moveToState(Lifecycle.State.CREATED)
        ActivityScenario.launch<SearchActivity>(Intent(app, SearchActivity::class.java).setAction(Intent.ACTION_ASSIST)).use {
            rule.waitForIdle()
            assertFalse(first.isFinishing)
            assertTrue(app.panel !== first)
        }
        opened!!.moveToState(Lifecycle.State.RESUMED)
        assertTrue(app.panel === first)
        rule.onNodeWithText(QUESTION).assertExists()
        opened!!.onActivity { app.ask.close() }
        until { first.isFinishing }
        assertTrue(app.session.turns.isEmpty())
    }

    @Test fun `a page left by choice goes, and one under a source or a dark screen stays`() {
        answered()
        away(5)
        opened!!.onActivity { assertFalse(it.isFinishing) }
        opened!!.onActivity { (it as SearchActivity).onUserLeaveHint() }
        opened!!.moveToState(Lifecycle.State.CREATED)
        assertEquals(1, app.session.turns.size)
        opened!!.onActivity { assertTrue(it.isFinishing) }
    }

    @Test @Config(qualifiers = "w411dp-h480dp-420dpi") fun `a follow-up that is stopped leaves what was being read in place`() {
        answered()
        opened!!.onActivity { app.reading.scroll.dispatchRawDelta(40f) }
        rule.waitForIdle()
        val place = app.reading.scroll.value
        assertTrue(place in 1..<app.reading.scroll.maxValue)
        answers { headersDelay(20, TimeUnit.SECONDS) }
        ask("And from the city?")
        waitFor(text(R.string.searching))
        button(R.string.ask_stop).performClick()
        rule.waitForIdle()
        assertEquals(1, app.session.turns.size)
        assertEquals(place, app.reading.scroll.value)
    }

    private fun openByPower() {
        app.connect()
        shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        opened = ActivityScenario.launch(Intent(app, SearchActivity::class.java).setAction(Intent.ACTION_ASSIST))
    }
    private fun said(words: String) { rule.runOnUiThread { app.ears.last.partly(words) }; rule.waitForIdle(); rule.mainClock.advanceTimeBy(500); rule.waitForIdle() }

    /** Its line follows a voice and never rests. */
    private fun listening(run: () -> Unit) {
        rule.mainClock.autoAdvance = false
        openByPower()
        rule.mainClock.advanceTimeBy(1500)
        rule.waitForIdle()
        run()
    }

    @Test fun `the power button opens it listening, and Search sends what was said`() = listening {
        repeat(5) { rule.runOnUiThread { app.ears.sound() } }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(500)
        node(R.string.start_talking).assertIsDisplayed()
        said(QUESTION)
        keep("listening")
        rule.onNodeWithText(QUESTION).assertIsDisplayed()
        assertEquals(0, app.server.requestCount)
        answers()
        rule.runOnUiThread { app.ears.last.segment(QUESTION) }
        rule.onNode((hasText(text(R.string.ask_send)) or hasContentDescription(text(R.string.ask_send))) and hasClickAction()).performClick()
        rule.runOnUiThread { app.ears.last.segmentsEnd() }
        rule.mainClock.autoAdvance = true
        waitForAnswer()
        assertEquals(QUESTION, app.session.turns.single().question)
        assertFalse(app.ears.isOn)
    }

    /** What the widget's microphone sends. */
    private fun tapped(): Intent { SearchActivity.pendingTalk(app).send(); return shadowOf(app).nextStartedActivity }

    @Test fun `the microphone on the widget always means talking, and turning the phone doesn't start it again`() {
        app.settings.listensFirst = false
        app.connect()
        shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        rule.mainClock.autoAdvance = false
        opened = ActivityScenario.launch(tapped())
        pass()
        assertTrue(app.listening.isActive)
        assertFalse(app.settings.listensFirst)
        rule.runOnUiThread { app.listening.end(0) }
        opened!!.recreate()
        pass()
        assertFalse(app.listening.isOn)
    }

    @Test fun `over an answer that is still there, the widget's microphone listens for a follow-up`() {
        app.settings.listensFirst = false
        answered()
        shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        rule.mainClock.autoAdvance = false
        val tap = tapped()
        opened!!.moveToState(Lifecycle.State.STARTED)
        opened!!.onActivity { InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, tap) }
        opened!!.moveToState(Lifecycle.State.RESUMED)
        pass()
        assertTrue(app.listening.isActive)
        assertEquals(1, app.session.turns.size)
    }

    @Test fun `refusing the microphone from the widget leaves the power button as it was`() {
        firstAsked(isAllowed = false, tapped())
        assertTrue(app.settings.listensFirst)
    }

    @Test fun `stop leaves the words to be edited, and leaving turns the microphone off`() = listening {
        said("Which night")
        rule.onNode(hasText(text(R.string.ask_stop)) and hasClickAction()).performClick()
        rule.runOnUiThread { app.ears.last.result("Which night") }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals("Which night", app.ask.field.text.toString())
        assertEquals(0, app.server.requestCount)
        rule.mainClock.autoAdvance = false
        button(R.string.talk).performClick()
        rule.mainClock.advanceTimeBy(500)
        assertTrue(app.listening.isActive)
        said("is best")
        opened!!.moveToState(Lifecycle.State.CREATED)
        assertFalse(app.listening.isActive || app.ears.isOn)
        assertEquals("Which night is best", app.ask.field.text.toString())
    }

    @Test fun `any other way in opens it with the keyboard`() {
        shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        open()
        field.assertIsDisplayed()
        assertFalse(app.listening.isActive)
    }

    /** Opened [by] the power button, unless it says otherwise, before the microphone is allowed, with what someone says to Android's question. Null closes it without an answer. */
    private fun firstAsked(isAllowed: Boolean?, by: Intent = Intent(app, SearchActivity::class.java).setAction(Intent.ACTION_ASSIST)) {
        app.connect()
        opened = ActivityScenario.launch(by)
        opened!!.onActivity {
            val asked = shadowOf(it).lastRequestedPermission
            assertEquals(android.Manifest.permission.RECORD_AUDIO, asked.requestedPermissions.single())
            assertFalse(app.listening.isActive)
            // What shows that it listens never stands still.
            rule.mainClock.autoAdvance = false
            if (isAllowed == null) return@onActivity it.onRequestPermissionsResult(asked.requestCode, emptyArray(), intArrayOf())
            if (isAllowed) shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
            else shadowOf(app.packageManager).setShouldShowRequestPermissionRationale(android.Manifest.permission.RECORD_AUDIO, true)
            val answer = if (isAllowed) android.content.pm.PackageManager.PERMISSION_GRANTED else android.content.pm.PackageManager.PERMISSION_DENIED
            it.onRequestPermissionsResult(asked.requestCode, asked.requestedPermissions, intArrayOf(answer))
        }
    }

    @Test fun `the first time, the power button asks about the microphone, and then it listens`() {
        firstAsked(isAllowed = true)
        assertTrue(app.listening.isActive)
        assertTrue(app.settings.listensFirst)
    }

    @Test fun `a question about the microphone that is closed without an answer changes nothing`() {
        firstAsked(isAllowed = null)
        assertFalse(app.listening.isActive)
        assertTrue(app.settings.listensFirst)
    }

    @Test fun `whoever refuses the microphone there gets the keyboard, and isn't asked again`() {
        firstAsked(isAllowed = false)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        field.assertIsDisplayed()
        node(R.string.deaf_not_allowed).assertDoesNotExist()
        assertFalse(app.listening.isActive || app.settings.listensFirst)
        opened!!.close()
        opened = ActivityScenario.launch(Intent(app, SearchActivity::class.java).setAction(Intent.ACTION_ASSIST))
        opened!!.onActivity { assertNull(shadowOf(it).lastRequestedPermission) }
    }

    @Test fun `a microphone that isn't there says so, over the field`() {
        shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        app.ears.isBusy = true
        open()
        button(R.string.talk).performClick()
        waitFor(text(R.string.deaf_busy))
        field.assertIsDisplayed()
    }

    private val listen get() = rule.onNode((hasText(text(R.string.listen)) or hasContentDescription(text(R.string.listen))) and hasClickAction())
    private fun pass() { rule.waitForIdle(); rule.mainClock.advanceTimeBy(1500); rule.waitForIdle() }
    /** Its line never rests either. */
    private fun startReading() {
        rule.mainClock.autoAdvance = false
        listen.performScrollTo().performClick()
        rule.waitUntil(10_000) { pass(); app.voice.pieces != null }
        rule.runOnUiThread { app.voice.hearer.onWord() }
        pass()
    }

    @Test fun `an answer is read aloud only when asked, and until it is stopped`() {
        answered()
        assertNull(app.voice.pieces)
        startReading()
        assertTrue(app.voice.pieces!!.none { "[" in it || "*" in it })
        node(R.string.reading_aloud).assertIsDisplayed()
        keep("reading")
        rule.onAllNodes((hasText(text(R.string.ask_stop)) or hasContentDescription(text(R.string.ask_stop)))).onFirst().performClick()
        pass()
        assertNull(app.voice.pieces)
        listen.assertExists()
    }

    @Test fun `reading ends by itself, and when someone leaves or closes`() {
        answered()
        startReading()
        val before = app.voice.hearer
        rule.runOnUiThread { app.voice.hearer.onEnd() }
        pass()
        assertNull(app.speaking.turn)
        startReading()
        // The one before has no say in it any more.
        rule.runOnUiThread { before.onEnd() }
        pass()
        assertTrue(app.speaking.turn != null)
        opened!!.moveToState(Lifecycle.State.CREATED)
        assertNull(app.voice.pieces)
        opened!!.moveToState(Lifecycle.State.RESUMED)
        pass()
        startReading()
        rule.runOnUiThread { app.forget() }
        assertNull(app.voice.pieces)
    }

    @Test fun `talking ends reading`() {
        answered()
        startReading()
        shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        rule.runOnUiThread { app.listen() }
        assertNull(app.voice.pieces)
        rule.runOnUiThread { app.listening.cancel() }
    }

    @Test fun `a phone without a voice says so`() {
        answered()
        startReading()
        rule.runOnUiThread { app.voice.hearer.onFailed() }
        rule.mainClock.autoAdvance = true
        waitFor(text(R.string.mute))
        listen.assertExists()
    }
}
