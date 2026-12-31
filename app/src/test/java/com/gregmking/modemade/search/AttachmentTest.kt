package com.gregmking.modemade.search

import android.app.KeyguardManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.OpenableColumns
import android.service.voice.VoiceInteractionSession
import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.core.graphics.createBitmap
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.time.Duration
import mockwebserver3.MockResponse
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

/** Another app with files in it. */
internal class OtherApp : ContentProvider() {
    var isNameless = false
    val files = mutableMapOf<String, Pair<String?, ByteArray>>()
    fun put(name: String, type: String?, data: ByteArray): Uri = Uri.parse("content://other/${files.size}").also { files[it.path!!] = type to data; names[it.path!!] = name }
    private val names = mutableMapOf<String, String>()
    override fun onCreate() = true
    override fun getType(uri: Uri) = files[uri.path]?.first
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?): Cursor {
        require(!isNameless)
        return MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME)).apply { names[uri.path]?.let { addRow(arrayOf(it)) } }
    }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val data = files[uri.path]?.second ?: throw FileNotFoundException()
        val file = File.createTempFile("other", null, context!!.cacheDir).apply { writeBytes(data) }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = TestApp::class, qualifiers = "w411dp-h914dp-420dpi")
class AttachmentTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val app get() = RuntimeEnvironment.getApplication() as TestApp
    private val other by lazy { Robolectric.setupContentProvider(OtherApp::class.java, "other") }
    private var opened: ActivityScenario<out ComponentActivity>? = null

    @Before fun start() {
        app.server.start()
        // The panel comes with its field, and without a question about the microphone.
        app.settings.listensFirst = false
    }
    @After fun stop() {
        opened?.close()
        app.server.close()
    }

    private fun text(id: Int, vararg with: Any) = app.getString(id, *with)
    private fun photo(width: Int = 60, height: Int = 80): ByteArray = ByteArrayOutputStream().also { createBitmap(width, height).apply { eraseColor(Color.rgb(224, 159, 107)) }.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    private fun until(isSo: () -> Boolean) {
        if (opened != null) return rule.waitUntil(10_000) { rule.waitForIdle(); isSo() }
        // Without a page there is nothing else that lets the main thread go on.
        val end = System.nanoTime() + 10_000_000_000
        while (!isSo()) {
            assertTrue("in time", System.nanoTime() < end)
            rule.runOnUiThread { shadowOf(app.mainLooper).idle() }
            Thread.sleep(2)
        }
    }
    private fun read(vararg from: Uri) {
        rule.runOnUiThread { app.attachments.read(from.toList()) }
        until { !app.attachments.isReading }
    }
    private fun names() = app.attachments.list.map { it.name }

    @Test fun `a photo is made small enough, and comes without what its file said about it`() {
        read(other.put("43.png", "image/png", photo(4000, 1000)))
        val sent = app.attachments.list.single()
        assertEquals(text(R.string.photo), sent.name)
        assertEquals(Kind.Photo, sent.kind)
        val picture = BitmapFactory.decodeByteArray(sent.data, 0, sent.data.size)
        assertEquals(1568 to 392, picture.width to picture.height)
        assertEquals("image/jpeg", sent.type)
        assertTrue(sent.preview != null)
    }

    @Test fun `what can be seen through becomes white, and a file without a name is fine`() {
        val clear = ByteArrayOutputStream().also { createBitmap(40, 40).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val from = other.put("a.png", "image/png", clear)
        other.isNameless = true
        read(from)
        val sent = app.attachments.list.single()
        assertEquals(text(R.string.photo), sent.name)
        assertEquals(Color.WHITE, BitmapFactory.decodeByteArray(sent.data, 0, sent.data.size).getPixel(20, 20))
    }

    @Test fun `what is shared stays when the time for what was there before is up`() {
        app.connect()
        opened = ActivityScenario.launch(SearchActivity::class.java)
        rule.runOnUiThread { app.ask.field.setTextAndPlaceCursorAtEnd("Old") }
        opened!!.onActivity { (it as SearchActivity).onUserLeaveHint() }
        opened!!.close()
        // Nothing of the app runs meanwhile, not even its timer.
        SystemClock.setCurrentTimeMillis(SystemClock.uptimeMillis() + 121_000)
        val page = Robolectric.buildActivity(SearchActivity::class.java, Intent(app, SearchActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "New"))
        rule.runOnUiThread { page.create().start() }
        assertEquals("New", app.ask.field.text.toString())
        rule.runOnUiThread { page.stop().destroy() }
    }

    @Test fun `what can't go along says why`() {
        fun why(name: String, type: String?, data: ByteArray): Unfit? {
            read(other.put(name, type, data))
            return app.attachments.trouble
        }
        assertEquals(Unfit.Kind, why("a.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", byteArrayOf(1)))
        assertEquals(Unfit.Kind, why("a.txt", "text/plain", byteArrayOf(0xC3.toByte(), 0x28)))
        assertEquals(Unfit.Unreadable, why("a.png", "image/png", byteArrayOf(1, 2, 3)))
        assertEquals(Unfit.Size, why("a.txt", "text/plain", ByteArray(500_001) { 'a'.code.toByte() }))
        app.pages = { Pages(51, null) }
        assertEquals(Unfit.Size, why("a.pdf", "application/pdf", byteArrayOf(1)))
        app.pages = { throw SecurityException() }
        assertEquals(Unfit.Locked, why("a.pdf", "application/pdf", byteArrayOf(1)))
        assertTrue(names().isEmpty())
        read(Uri.fromFile(File(app.filesDir, "own")))
        assertEquals(Unfit.Unreadable, app.attachments.trouble)
        assertNull(why("notes.md", "application/octet-stream", "# Hi".toByteArray()))
        assertEquals(Kind.Text, app.attachments.list.single().kind)
    }

    @Test fun `there is room for five, and for so many bytes`() {
        read(*(1..6).map { other.put("$it.txt", "text/plain", "x".toByteArray()) }.toTypedArray())
        assertEquals((1..5).map { "$it.txt" }, names())
        assertEquals(Unfit.Size, app.attachments.trouble)
        rule.runOnUiThread { app.attachments.clear() }
        read(other.put("a.pdf", "application/pdf", ByteArray(12_000_000)), other.put("b.pdf", "application/pdf", ByteArray(12_000_000)))
        assertEquals(listOf("a.pdf"), names())
        assertEquals(Unfit.Size, app.attachments.trouble)
    }

    @Test fun `a shared photo goes along with the question and each one after it, and is erased with them`() {
        app.connect()
        opened = ActivityScenario.launch(Intent(app, SearchActivity::class.java).setAction(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, other.put("Bird.png", "image/png", photo())))
        until { names() == listOf("Bird.png") }
        rule.onNodeWithText("Bird.png").assertIsDisplayed()
        rule.waitForIdle()
        rule.onRoot().captureToImage().asAndroidBitmap().keep("photo")
        fun ask(question: String) {
            app.server.enqueue(MockResponse.Builder().body(recorded("first")).build())
            rule.onNode(hasSetTextAction()).performTextInput(question)
            rule.onNodeWithContentDescription(text(R.string.ask_send)).performClick()
            until { app.session.turns.last().question == question && !app.session.isWorking }
        }
        ask("Which bird is this?")
        // This one cites what it found.
        assertEquals(1, rule.onAllNodesWithText(app.resources.getQuantityString(R.plurals.sites, 10, 10)).fetchSemanticsNodes().size)
        assertTrue(names().isEmpty())
        ask("What does it eat?")
        app.server.takeRequest()
        val input = JSONObject(app.server.takeRequest().body!!.utf8()).getJSONArray("input").objects
        val first = input[0].getJSONArray("content").objects
        assertEquals(listOf("input_image", "input_text"), first.map { it.getString("type") })
        assertTrue(first[0].getString("image_url").startsWith("data:image/jpeg;base64,/9j/"))
        assertEquals("What does it eat?", input.last().getString("content"))
        rule.runOnUiThread { app.forget() }
        assertTrue(app.isEmpty)
    }

    @Test fun `an answer from a photo alone shows no pages, and doesn't miss them`() {
        app.connect()
        opened = ActivityScenario.launch(SearchActivity::class.java)
        val pages = (1..10).joinToString(",") { """{"id":$it,"title":"Page $it","url":"https://example.com/$it"}""" }
        val bare = """data: {"type":"response.reasoning.search_results","results":[$pages]}""" + "\n\n" + """data: {"type":"response.output_text.delta","delta":"The sign says DOCK 47."}""" + "\n\ndata: {\"type\":\"response.completed\"}\n\n"
        fun ask(question: String) {
            app.server.enqueue(MockResponse.Builder().body(bare).build())
            rule.onNode(hasSetTextAction()).performTextInput(question)
            rule.onNodeWithContentDescription(text(R.string.ask_send)).performClick()
            until { app.session.turns.lastOrNull()?.question == question && !app.session.isWorking }
            rule.waitForIdle()
        }
        val sites = app.resources.getQuantityString(R.plurals.sites, 10, 10)
        fun shown(what: String) = rule.onAllNodesWithText(what).fetchSemanticsNodes().size
        ask("When?")
        assertTrue(app.session.turns.single().first.cited.isEmpty())
        assertEquals(1, shown(sites))
        rule.runOnUiThread { app.session.clear() }
        read(other.put("Sign.png", "image/png", photo()))
        ask("What does the sign say?")
        ask("In which color?")
        assertEquals(0, shown(sites))
        assertEquals(0, shown(text(R.string.no_sources)))
        rule.onRoot().captureToImage().asAndroidBitmap().keep("photo-answer")
    }

    @Test fun `a question that comes back brings what was added along`() {
        app.connect()
        opened = ActivityScenario.launch(SearchActivity::class.java)
        read(other.put("Notes.txt", "text/plain", "Milk".toByteArray()))
        app.server.enqueue(MockResponse.Builder().code(500).build())
        rule.onNode(hasSetTextAction()).performTextInput("What's missing?")
        rule.onNodeWithContentDescription(text(R.string.ask_send)).performClick()
        until { app.session.trouble != null }
        assertEquals(listOf("Notes.txt"), names())
        assertEquals("What's missing?", app.ask.field.text.toString())
        rule.onNodeWithContentDescription(text(R.string.remove, "Notes.txt"), useUnmergedTree = true).performClick()
        rule.waitForIdle()
        assertTrue(names().isEmpty())
    }

    private fun hold(picture: Bitmap?) = rule.runOnUiThread {
        val session = AssistantSession(app)
        shadowOf(session).create()
        session.onPrepareShow(null, 0)
        session.onShow(null, 0)
        val start = shadowOf(session).lastAssistantActivityIntent
        // Over a panel that can be seen there is nothing to open.
        assertEquals(opened == null, start != null)
        if (start != null) {
            assertEquals(Intent.ACTION_ASSIST, start.action)
            assertEquals(SearchActivity::class.java.name, start.component!!.className)
            // It comes when it comes.
            opened = ActivityScenario.launch(start)
        }
        session.onHandleScreenshot(picture)
    }.also { rule.waitForIdle() }
    private fun openMenu() {
        rule.onNodeWithContentDescription(text(R.string.add_something)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(text(R.string.photos)).assertIsDisplayed()
    }
    /** How often the menu has the screen in it. */
    private fun offers(): Int {
        openMenu()
        val found = rule.onAllNodesWithText(text(R.string.your_screen)).fetchSemanticsNodes().size
        // A tap beside it only puts it away.
        rule.onRoot().performTouchInput { click(topCenter) }
        rule.waitForIdle()
        return found
    }

    @Test fun `what is on the screen goes along only if it is added`() {
        app.connect()
        hold(createBitmap(1080, 2400).apply { eraseColor(Color.rgb(224, 159, 107)) })
        assertTrue(names().isEmpty())
        rule.onNodeWithText(text(R.string.add_screen)).assertDoesNotExist()
        openMenu()
        rule.onRoot().captureToImage().asAndroidBitmap().keep("screen-offer")
        rule.onNodeWithText(text(R.string.your_screen)).performClick()
        until { names().isNotEmpty() }
        rule.waitForIdle()
        rule.onRoot().captureToImage().asAndroidBitmap().keep("screen")
        // Only what was added is called that now: the menu no longer has it.
        assertEquals(1, offers())
        // Taken off, it can be added again.
        rule.onNodeWithContentDescription(text(R.string.remove, text(R.string.your_screen)), useUnmergedTree = true).performClick()
        rule.waitForIdle()
        openMenu()
        rule.onNodeWithText(text(R.string.your_screen)).performClick()
        until { names() == listOf(text(R.string.your_screen)) }
        app.server.enqueue(MockResponse.Builder().body(recorded("first")).build())
        rule.onNode(hasSetTextAction()).performTextInput("What is this?")
        rule.onNodeWithContentDescription(text(R.string.ask_send)).performClick()
        until { app.session.turns.isNotEmpty() && !app.session.isWorking }
        assertEquals(1, app.session.turns.single().attachments.size)
        assertNull(app.screen.picture)
    }

    @Test fun `while listening, where there is no menu, the screen has a button`() {
        app.connect()
        app.settings.listensFirst = true
        shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        // What shows that it listens never stands still.
        rule.mainClock.autoAdvance = false
        hold(createBitmap(10, 20))
        rule.mainClock.advanceTimeBy(1000)
        rule.waitForIdle()
        assertTrue(app.listening.isActive)
        rule.onNodeWithContentDescription(text(R.string.add_something)).assertDoesNotExist()
        rule.onNodeWithText(text(R.string.add_screen)).performClick()
        until { names() == listOf(text(R.string.your_screen)) }
        rule.mainClock.advanceTimeBy(1000)
        rule.waitForIdle()
        rule.onNodeWithText(text(R.string.add_screen)).assertDoesNotExist()
        assertTrue(app.listening.isActive)
    }

    @Test fun `a picture of the screen doesn't outlast the panel, or show it`() {
        app.connect()
        hold(createBitmap(10, 20))
        assertEquals(1, offers())
        opened!!.moveToState(Lifecycle.State.CREATED)
        assertNull(app.screen.picture)
        // Too late.
        app.screen.came(createBitmap(10, 20))
        assertNull(app.screen.picture)
        opened!!.moveToState(Lifecycle.State.RESUMED)
        hold(createBitmap(10, 20))
        assertEquals(0, offers())
    }

    @Test fun `a picture of the screen is erased in time where someone went to look for a photo and never came back`() {
        app.connect()
        hold(createBitmap(10, 20))
        app.leaving.isReading = true
        opened!!.moveToState(Lifecycle.State.CREATED)
        assertTrue(app.screen.picture != null)
        rule.runOnUiThread { shadowOf(app.mainLooper).idleFor(Duration.ofMinutes(10)) }
        assertNull(app.screen.picture)
    }

    @Test fun `a locked phone, or an app that doesn't allow it, has nothing to offer`() {
        app.connect()
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        hold(createBitmap(10, 20))
        assertEquals(0, offers())
        rule.runOnUiThread { app.screen.expect(); app.screen.came(null) }
        rule.waitForIdle()
        assertEquals(0, offers())
    }

    @Test fun `where Android keeps the screen to itself, the menu says how to change that`() {
        app.connect()
        opened = ActivityScenario.launch(SearchActivity::class.java)
        rule.runOnUiThread { app.screen.expect(isOff = true); app.screen.came(null) }
        rule.waitForIdle()
        openMenu()
        rule.onNodeWithText(text(R.string.your_screen)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(text(R.string.unseen)).assertIsDisplayed()
        rule.onRoot().captureToImage().asAndroidBitmap().keep("unseen")
        rule.onNodeWithText(text(R.string.open_settings)).performClick()
        rule.waitForIdle()
        val started = shadowOf(app).nextStartedActivity
        assertEquals(android.provider.Settings.ACTION_VOICE_INPUT_SETTINGS, started.action)
        // It would close along with a panel that was left.
        assertTrue(started.flags and Intent.FLAG_ACTIVITY_NO_USER_ACTION != 0)
        assertFalse(app.screen.isMissed)
    }

    @Test fun `held over an open panel, the power button starts listening there`() {
        app.connect()
        app.settings.listensFirst = true
        shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        opened = ActivityScenario.launch(SearchActivity::class.java)
        rule.waitForIdle()
        assertFalse(app.listening.isActive)
        // What shows that it listens never stands still.
        rule.mainClock.autoAdvance = false
        var hidden = 0
        val session = object : AssistantSession(app) {
            override fun onHide() {
                super.onHide()
                hidden++
            }
        }
        rule.runOnUiThread { shadowOf(session).create(); session.show(null, 0); shadowOf(app.mainLooper).idle() }
        assertTrue(app.listening.isActive)
        assertEquals(1f, app.ask.entrance)
        // Nothing is opened, and the power button is free again.
        assertNull(shadowOf(session).lastAssistantActivityIntent)
        assertEquals(1, hidden)
    }

    @Test fun `the power button is free again, whether or not a picture comes`() {
        app.connect()
        var disabled = 0
        var hidden = 0
        val session = object : AssistantSession(app) {
            override fun getUserDisabledShowContext() = disabled
            override fun onHide() {
                super.onHide()
                hidden++
            }
        }
        fun show() = session.show(null, 0)
        rule.runOnUiThread { shadowOf(session).create(); show(); shadowOf(app.mainLooper).idleFor(Duration.ofSeconds(1)) }
        assertEquals(0, hidden)
        rule.runOnUiThread { shadowOf(app.mainLooper).idleFor(Duration.ofSeconds(3)) }
        assertEquals(1, hidden)
        disabled = VoiceInteractionSession.SHOW_WITH_SCREENSHOT
        rule.runOnUiThread { show(); shadowOf(app.mainLooper).idle() }
        assertEquals(2, hidden)
        assertTrue(app.screen.isOff)
        // Word that there is none comes first, from the second time on.
        rule.runOnUiThread { session.onHandleScreenshot(null); shadowOf(app.mainLooper).idle() }
        assertEquals(2, hidden)
        rule.runOnUiThread { show(); shadowOf(app.mainLooper).idle() }
        assertEquals(3, hidden)
        assertEquals(3, shadowOf(session).assistantActivityIntents.size)
    }

    @Test fun `looking for a photo isn't leaving`() {
        app.connect()
        opened = ActivityScenario.launch(SearchActivity::class.java)
        rule.onNodeWithContentDescription(text(R.string.add_something)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(text(R.string.files)).performClick()
        rule.waitForIdle()
        val started = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, started.action)
        assertTrue(started.flags and Intent.FLAG_ACTIVITY_NO_USER_ACTION != 0)
        assertTrue(app.leaving.isReading)
    }

    @Test fun `a shared link is where a question can be typed`() {
        app.connect()
        opened = ActivityScenario.launch(Intent(app, SearchActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "https://example.com/a"))
        rule.waitForIdle()
        assertEquals("https://example.com/a", app.ask.field.text.toString())
        assertFalse(app.session.isWorking)
        assertEquals(0, rule.onAllNodesWithText(text(R.string.unfit_kind)).fetchSemanticsNodes().size)
    }
}
