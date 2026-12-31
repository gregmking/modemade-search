package com.gregmking.modemade.search

import android.app.Activity
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import java.util.concurrent.TimeUnit
import mockwebserver3.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Choosing who answers, at first and later on. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h914dp-420dpi", application = TestApp::class)
class ProviderPagesTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val app get() = RuntimeEnvironment.getApplication() as TestApp
    private var opened: ActivityScenario<out ComponentActivity>? = null
    private lateinit var page: Activity

    @Before fun start() = app.server.start()
    @After fun stop() {
        opened?.close()
        app.server.close()
    }

    private fun text(id: Int, vararg with: Any) = app.getString(id, *with)
    private fun node(id: Int, vararg with: Any) = rule.onNodeWithText(text(id, *with))
    private fun option(provider: Provider): SemanticsNodeInteraction = rule.onNode(hasText(provider.name) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected))
    private fun until(isSo: () -> Boolean) = rule.waitUntil(10_000) { rule.waitForIdle(); isSo() }
    private fun waitFor(id: Int, vararg with: Any) = until { rule.onAllNodes(hasText(text(id, *with))).fetchSemanticsNodes().size == 1 }
    private fun waitForProviders() = until { rule.onAllNodes(hasText(app.claude.name) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)).fetchSemanticsNodes().size == 1 }
    private fun keep(name: String) { rule.waitForIdle(); rule.onRoot().captureToImage().asAndroidBitmap().keep(name) }
    private fun answers(body: String = "{}", code: Int = 200) = app.server.enqueue(MockResponse.Builder().code(code).body(body).build())
    private fun open(start: Place) { opened = ActivityScenario.launch<SettingsActivity>(SettingsActivity.intent(app, start)).apply { onActivity { page = it } }; rule.waitForIdle() }
    private fun back() { opened!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }
    private fun result(): Int { until { page.isFinishing }; return shadowOf(page).resultCode }

    private fun firstStart(look: String) {
        open(Place.Choice)
        node(R.string.go_on).assertIsNotEnabled()
        app.providers.forEach { option(it).assertIsNotSelected() }
        keep("choice-$look")
        option(app.claude).performClick().assertIsSelected()
        option(app.perplexity).assertIsNotSelected()
        keep("choice-picked-$look")
        node(R.string.go_on).assertIsEnabled().performClick()
        waitFor(R.string.connect_title, "Claude")
        node(R.string.go_on).assertIsNotEnabled()
        keep("connect-$look")
        answers(code = 401)
        rule.onNode(hasSetTextAction()).performTextInput("wrong")
        node(R.string.go_on).performClick()
        until { rule.onAllNodes(hasText(text(R.string.key_refused, "Anthropic"), substring = true)).fetchSemanticsNodes().isNotEmpty() }
        keep("connect-refused-$look")
        assertFalse(app.settings.hasKey(app.claude))
        assertNull(app.provider)
        answers()
        node(R.string.go_on).performClick()
        assertEquals(Activity.RESULT_OK, result())
        assertEquals(app.claude, app.provider)
        assertEquals("wrong", app.settings.key(app.claude))
        assertFalse("wrong" in app.getSharedPreferences("search", 0).all.values.joinToString())
    }
    @Test fun `the first launch asks who answers, in light`() = firstStart("light")
    @Test @Config(qualifiers = "+night") fun `the first launch asks who answers, in the dark`() = firstStart("dark")

    @Test fun `Back from connecting returns to the choice, and nothing is chosen yet`() {
        open(Place.Choice)
        option(app.perplexity).performClick()
        node(R.string.go_on).performClick()
        waitFor(R.string.connect_title, "Perplexity")
        back()
        waitFor(R.string.choice_title)
        assertNull(app.settings.choice)
        back()
        assertEquals(SettingsActivity.LEFT, result())
    }

    @Test fun `a key from before needs no new one`() {
        app.settings.saveKey(app.perplexity, "key")
        assertNull(app.provider)
        open(Place.Choice)
        node(R.string.choice_saved).assertExists()
        keep("choice-saved")
        option(app.perplexity).performClick()
        node(R.string.go_on).performClick()
        assertEquals(Activity.RESULT_OK, result())
        assertEquals(app.perplexity, app.provider)
    }

    private fun changing(look: String) {
        app.connect(app.perplexity)
        open(Place.Settings)
        node(R.string.provider).performScrollTo().performClick()
        waitForProviders()
        option(app.perplexity).assertIsSelected()
        keep("provider-$look")
        // Someone who turns back has changed nothing.
        option(app.claude).performClick()
        waitFor(R.string.connect_title, "Claude")
        back()
        waitForProviders()
        assertEquals(app.perplexity, app.provider)
        option(app.claude).performClick()
        waitFor(R.string.connect_title, "Claude")
        answers()
        rule.onNode(hasSetTextAction()).performTextInput("another")
        node(R.string.go_on).performClick()
        waitForProviders()
        option(app.claude).assertIsSelected()
        assertEquals(app.claude, app.provider)
        keep("provider-both-$look")
        // Both have a key now, so this is all it takes.
        option(app.perplexity).performClick().assertIsSelected()
        assertEquals(app.perplexity, app.provider)
        back()
        back()
        assertEquals(Activity.RESULT_OK, result())
    }
    @Test fun `another provider takes over once its key works, in light`() = changing("light")
    @Test @Config(qualifiers = "+night") fun `another provider takes over once its key works, in the dark`() = changing("dark")

    @Test fun `a change still counts after the phone was turned`() {
        app.connect(app.claude)
        app.connect(app.perplexity)
        open(Place.Providers)
        option(app.claude).performClick()
        opened!!.recreate()
        opened!!.onActivity { page = it }
        back()
        assertEquals(Activity.RESULT_OK, result())
    }

    @Test fun `a new key for the other one doesn't change who answers`() {
        app.connect(app.claude)
        app.connect(app.perplexity)
        open(Place.Providers)
        node(R.string.saved_key, "Claude").performClick()
        waitFor(R.string.connect_title, "Claude")
        answers()
        rule.onNode(hasSetTextAction()).performTextInput("new")
        node(R.string.go_on).performClick()
        waitForProviders()
        assertEquals("new", app.settings.key(app.claude))
        assertEquals(app.perplexity, app.provider)
    }

    @Test fun `with an answer open, it says that a follow-up sends that along`() {
        app.connect(app.perplexity)
        answers("data: {\"type\":\"response.output_text.delta\",\"delta\":\"Soon.\"}\n\ndata: {\"type\":\"response.completed\"}\n\n")
        rule.runOnUiThread { app.session.ask("When?") { true } }
        until { app.session.turns.singleOrNull()?.first?.isWhole == true }
        open(Place.Providers)
        waitFor(R.string.provider_detail)
        rule.runOnUiThread { app.session.clear() }
        until { rule.onAllNodes(hasText(text(R.string.provider_detail))).fetchSemanticsNodes().isEmpty() }
    }

    @Test fun `without the key in use nobody answers, and nobody takes over`() {
        app.connect(app.claude)
        app.connect(app.perplexity)
        open(Place.Providers)
        node(R.string.saved_key, "Perplexity").performClick()
        waitFor(R.string.connect_title, "Perplexity")
        node(R.string.key_remove).performClick()
        rule.waitForIdle()
        assertNull(app.provider)
        assertTrue(app.settings.hasKey(app.claude))
        back()
        waitForProviders()
        app.providers.forEach { option(it).assertIsNotSelected() }
        back()
        // The panel asks for a choice again.
        assertEquals(Activity.RESULT_CANCELED, result())
    }

    @Test fun `the panel starts with the choice, and again when the key in use is gone`() {
        opened = ActivityScenario.launch(SearchActivity::class.java)
        opened!!.onActivity {
            fun next() = shadowOf(it).nextStartedActivityForResult.intent
            val first = next()
            assertTrue(first.filterEquals(SettingsActivity.intent(app, Place.Choice)))
            assertEquals(Place.Choice.name, first.getStringExtra("start"))
            app.connect(app.claude)
            shadowOf(it).receiveResult(first, Activity.RESULT_OK, null)
        }
        until { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size == 1 }
        opened!!.onActivity {
            (it as SearchActivity).openSettings(Place.Settings)
            val settings = shadowOf(it).nextStartedActivityForResult.intent
            app.settings.removeKey(app.claude)
            shadowOf(it).receiveResult(settings, Activity.RESULT_CANCELED, null)
            assertEquals(Place.Choice.name, shadowOf(it).nextStartedActivityForResult.intent.getStringExtra("start"))
            assertFalse(it.isFinishing)
        }
    }

    @Test fun `no credit leads to the providers, and the question goes to the next one`() {
        app.connect(app.claude)
        opened = ActivityScenario.launch(SearchActivity::class.java)
        rule.waitForIdle()
        answers("""{"error":{"type":"billing_error"}}""", 402)
        rule.onNode(hasSetTextAction()).performTextInput("When?")
        rule.onNodeWithContentDescription(text(R.string.ask_send)).performClick()
        waitFor(R.string.no_credit, "Claude")
        keep("no-credit")
        node(R.string.change_provider).performClick()
        rule.waitForIdle()
        opened!!.onActivity {
            val page = shadowOf(it).nextStartedActivityForResult.intent
            assertEquals(Place.Providers.name, page.getStringExtra("start"))
            app.connect(app.perplexity)
            shadowOf(it).receiveResult(page, Activity.RESULT_OK, null)
        }
        rule.waitForIdle()
        node(R.string.no_credit, "Claude").assertDoesNotExist()
        assertEquals("/v1/messages", app.server.takeRequest().url.encodedPath)
        answers(recorded("first"))
        rule.onNodeWithContentDescription(text(R.string.ask_send)).performClick()
        until { app.session.turns.isNotEmpty() && !app.session.isWorking }
        assertEquals("/v1/agent", app.server.takeRequest().url.encodedPath)
    }

    @Test fun `what goes wrong is put down to whoever was asked`() {
        app.connect(app.claude)
        opened = ActivityScenario.launch(SearchActivity::class.java)
        rule.waitForIdle()
        app.server.enqueue(MockResponse.Builder().code(500).headersDelay(1500, TimeUnit.MILLISECONDS).build())
        rule.onNode(hasSetTextAction()).performTextInput("When?")
        rule.onNodeWithContentDescription(text(R.string.ask_send)).performClick()
        opened!!.onActivity {
            assertTrue(app.session.isWorking)
            (it as SearchActivity).openSettings(Place.Providers)
            app.connect(app.perplexity)
            shadowOf(it).receiveResult(shadowOf(it).nextStartedActivityForResult.intent, Activity.RESULT_OK, null)
        }
        waitFor(R.string.service, "Claude")
        // Nor is it the other one's key that was refused.
        opened!!.onActivity {
            (it as SearchActivity).openSettings(Place.Key)
            assertEquals(Place.Providers.name, shadowOf(it).nextStartedActivityForResult.intent.getStringExtra("start"))
        }
    }
}
