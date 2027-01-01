package com.gregmking.modemade.search

import android.app.Activity
import android.app.role.RoleManager
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.provider.Settings as Phone
import android.service.voice.VoiceInteractionService
import android.view.View
import android.widget.FrameLayout
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ActivityScenario
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.xmlpull.v1.XmlPullParser
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What can be set, and every way into the panel. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w390dp-h868dp-420dpi", application = TestApp::class)
class SettingsTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val app get() = RuntimeEnvironment.getApplication() as TestApp
    private var opened: ActivityScenario<out Activity>? = null

    @Before fun connect() {
        app.server.start()
        app.connect()
    }
    @After fun stop() {
        opened?.close()
        app.server.close()
    }

    private fun text(id: Int, vararg with: Any) = app.getString(id, *with)
    private fun node(id: Int) = rule.onNodeWithText(text(id))
    private fun keep(name: String) { rule.waitForIdle(); rule.onRoot().captureToImage().asAndroidBitmap().keep(name) }
    private fun waitFor(isSo: () -> Boolean) = rule.waitUntil(10_000) { rule.waitForIdle(); isSo() }
    private fun open() { opened = ActivityScenario.launch(SettingsActivity::class.java); rule.waitForIdle() }

    private fun look(name: String) {
        app.settings.saveWishes("Keep it short. Use metric.")
        shadowOf(AppWidgetManager.getInstance(app)).setRequestPinAppWidgetSupported(true)
        open()
        waitFor { rule.onAllNodesWithTextCount("Keep it short. Use metric.") == 1 }
        rule.onNodeWithText("Perplexity").assertExists()
        rule.onNodeWithContentDescription("${text(R.string.add)}, ${text(R.string.widget)}").assertExists()
        keep("settings-$name")
        node(R.string.wishes_title).performClick()
        rule.waitForIdle()
        keep("instructions-$name")
    }
    @Test fun `the settings, in light`() = look("light")
    @Test @Config(qualifiers = "+night") fun `the settings, in the dark`() = look("dark")

    @Test fun `instructions are kept, encrypted, and can be taken back`() {
        open()
        node(R.string.wishes_title).performClick()
        waitFor { rule.onAllNodesWithTextCount(text(R.string.save)) == 1 }
        node(R.string.save).assertIsNotEnabled()
        val field = rule.onNode(hasSetTextAction())
        field.performTextInput("x".repeat(1001))
        node(R.string.save).assertIsNotEnabled()
        rule.onNodeWithText(text(R.string.wishes_long), substring = true).assertExists()
        field.performTextReplacement("Answer in Dutch")
        node(R.string.save).assertIsEnabled().performClick()
        // The field on the page before has the same words until that page is gone.
        waitFor { rule.onAllNodesWithTextCount(text(R.string.about)) == 1 && rule.onAllNodesWithTextCount("Answer in Dutch") == 1 }
        assertEquals("Answer in Dutch", app.settings.wishes)
        assertFalse("Dutch" in app.getSharedPreferences("search", 0).all.values.joinToString())
        node(R.string.wishes_title).performClick()
        rule.onNode(hasSetTextAction()).performTextReplacement(" ")
        node(R.string.save).performClick()
        waitFor { rule.onAllNodesWithTextCount(text(R.string.wishes_none)) == 1 }
        assertEquals("", app.settings.wishes)
    }

    @Test fun `the power button says how it starts only for the phone's assistant`() {
        open()
        rule.onNodeWithContentDescription("${text(R.string.set_up)}, ${text(R.string.power)}").performClick()
        assertEquals(Phone.ACTION_VOICE_INPUT_SETTINGS, shadowOf(app).nextStartedActivity.action)
        node(R.string.power_listens).assertDoesNotExist()
        shadowOf(app.getSystemService(RoleManager::class.java)).addHeldRole(RoleManager.ROLE_ASSISTANT)
        opened!!.moveToState(androidx.lifecycle.Lifecycle.State.STARTED)
        opened!!.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        rule.waitForIdle()
        node(R.string.power_listens).assertExists()
        node(R.string.power).performClick()
        waitFor { rule.onAllNodesWithTextCount(text(R.string.power_type)) == 1 }
        node(R.string.power_type).performClick()
        waitFor { rule.onAllNodesWithTextCount(text(R.string.power_types)) == 1 }
        assertFalse(app.settings.listensFirst)
        // What it starts with can be chosen then, once the microphone is allowed.
        shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        node(R.string.power).performClick()
        waitFor { rule.onAllNodesWithTextCount(text(R.string.power_listen)) == 1 }
        node(R.string.power_listen).performClick()
        waitFor { rule.onAllNodesWithTextCount(text(R.string.power_listens)) == 1 }
        assertTrue(app.settings.listensFirst)
    }

    @Test fun `Modemade Voice can be turned on only where it is ready`() {
        open()
        node(R.string.voice).assertDoesNotExist()
        app.hasVoiceApp = true
        opened!!.moveToState(androidx.lifecycle.Lifecycle.State.STARTED)
        opened!!.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        rule.waitForIdle()
        keep("settings-voice")
        node(R.string.voice).performClick()
        rule.waitForIdle()
        assertTrue(app.settings.usesVoice)
    }

    @Test fun `a phone without Modemade Voice has none to offer`() = assertEquals(null, app.voiceApp())

    @Test fun `a tile that is there needs no adding`() {
        val tile = Robolectric.buildService(AskTile::class.java).create().get()
        tile.onTileAdded()
        open()
        node(R.string.tile_added).assertExists()
        tile.onTileRemoved()
        assertFalse(app.settings.hasTile)
    }

    @Test fun `tapping Back twice goes back once`() {
        open()
        node(R.string.wishes_title).performClick()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        val back = rule.onNodeWithContentDescription(text(R.string.back))
        val id = back.fetchSemanticsNode().id
        back.performClick()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        // The page on its way out still has the first of the two.
        rule.onNode(SemanticsMatcher("the same button") { it.id == id }).performSemanticsAction(SemanticsActions.OnClick)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        opened!!.onActivity { assertFalse(it.isFinishing) }
        node(R.string.about).assertExists()
    }

    @Test fun `long instructions don't fill the page`() {
        app.settings.saveWishes("Keep it short.\n".repeat(60))
        open()
        waitFor { rule.onAllNodes(androidx.compose.ui.test.hasText("Keep it short.", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        keep("settings-long")
        node(R.string.power).assertIsDisplayed()
    }

    @Test fun `every license opens and leads back`() {
        open()
        node(R.string.licenses).performScrollTo().performClick()
        rule.waitForIdle()
        for ((name, _) in skinLicenses) {
            rule.onNodeWithText(name).performClick()
            rule.waitForIdle()
            opened!!.onActivity { (it as SettingsActivity).onBackPressedDispatcher.onBackPressed() }
            rule.waitForIdle()
        }
        opened!!.onActivity { (it as SettingsActivity).onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        node(R.string.about).assertExists()
    }

    @Test fun `the assistant key opens the panel`() {
        val found = app.packageManager.resolveActivity(Intent(Intent.ACTION_ASSIST).setPackage(app.packageName), android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
        assertNotNull(found)
        assertEquals(SearchActivity::class.java.name, found!!.activityInfo.name)
    }

    @Test fun `Android finds everything an assistant needs`() {
        val service = app.packageManager.queryIntentServices(Intent(VoiceInteractionService.SERVICE_INTERFACE).setPackage(app.packageName), android.content.pm.PackageManager.GET_META_DATA).single().serviceInfo
        assertEquals(android.Manifest.permission.BIND_VOICE_INTERACTION, service.permission)
        service.loadXmlMetaData(app.packageManager, VoiceInteractionService.SERVICE_META_DATA).use { xml ->
            while (xml.next() != XmlPullParser.START_TAG) Unit
            val android = "http://schemas.android.com/apk/res/android"
            assertEquals(AssistantSessionService::class.java.name, xml.getAttributeValue(android, "sessionService"))
            for (need in listOf("supportsAssist", "usesAssistScreenshots")) assertTrue(need, xml.getAttributeBooleanValue(android, need, false))
        }
    }

    private fun drawWidget(name: String) {
        val density = app.resources.displayMetrics.density
        for ((layout, width) in listOf(R.layout.widget_small to 80, R.layout.widget_half to 176, R.layout.widget to 368)) {
            val widget = AskWidget.view(app, layout).apply(app, FrameLayout(app))
            val ask = widget.findViewById<View>(R.id.ask)
            ask.performClick()
            val started = shadowOf(app).nextStartedActivity
            assertEquals(SearchActivity::class.java.name, started.component!!.className)
            // The panel brings its own movement.
            assertTrue(started.flags and Intent.FLAG_ACTIVITY_NO_ANIMATION != 0)
            val (wide, high) = (width * density).toInt() to (80 * density).toInt()
            widget.measure(View.MeasureSpec.makeMeasureSpec(wide, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(high, View.MeasureSpec.EXACTLY))
            widget.layout(0, 0, wide, high)
            assertTrue("$width: ${ask.height}", ask.height >= 48 * density)
            // Said once, by the button or by what's written in it.
            val talk = widget.findViewById<View>(R.id.talk)
            assertEquals("$width", listOfNotNull(text(R.string.ask_hint), talk?.let { text(R.string.talk) }), widget.said())
            if (talk != null) {
                assertTrue("$width", minOf(talk.width, talk.height) >= 47 * density)
                talk.performClick()
                assertEquals(shadowOf(SearchActivity.pendingTalk(app)).savedIntent.component, shadowOf(app).nextStartedActivity.component)
            }
            createBitmap(wide, high).also { widget.draw(android.graphics.Canvas(it)) }.keep("widget-$width-$name")
        }
    }
    private fun View.said(): List<String> = when {
        importantForAccessibility == View.IMPORTANT_FOR_ACCESSIBILITY_NO -> emptyList()
        contentDescription != null -> listOf(contentDescription.toString())
        this is android.widget.TextView -> listOf(text.toString())
        this is android.view.ViewGroup -> (0 until childCount).flatMap { getChildAt(it).said() }
        else -> emptyList()
    }

    @Test fun `the whole widget, as it's sent to the home screen`() {
        val widget = AskWidget.views(app).apply(app, FrameLayout(app))
        assertEquals(text(R.string.ask_hint), widget.said().first())
        assertTrue(widget.findViewById<View>(R.id.ask).hasOnClickListeners())
    }

    @Test fun `every size of the widget opens the panel`() = drawWidget("light")
    @Test @Config(qualifiers = "+night") fun `and in the dark`() = drawWidget("dark")

    /** Robolectric can't open anything from a tile on a newer Android. */
    @Test @Config(sdk = [33]) fun `the tile opens the panel, on a locked phone once it is unlocked`() {
        val tile = Robolectric.buildService(AskTile::class.java).create().get()
        shadowOf(tile).setLocked(true)
        tile.onClick()
        assertEquals(SearchActivity::class.java.name, shadowOf(app).nextStartedActivity.component!!.className)
    }

    private fun androidx.compose.ui.test.junit4.ComposeTestRule.onAllNodesWithTextCount(words: String) = onAllNodes(androidx.compose.ui.test.hasText(words)).fetchSemanticsNodes().size
}
