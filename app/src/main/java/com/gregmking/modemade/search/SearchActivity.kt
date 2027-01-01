package com.gregmking.modemade.search

import android.Manifest
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import androidx.core.view.doOnPreDraw
import androidx.lifecycle.Lifecycle
import com.gregmking.modemade.design.api.ModemadeTheme

/** The panel, over whatever app is in use. Until someone has chosen who answers, it starts with the page for that. */
class SearchActivity : ComponentActivity() {
    private val app get() = application as SearchApp
    private var provider by mutableStateOf<Provider?>(null)
    /** Someone went elsewhere, rather than the phone or the panel itself. */
    private var isLeft = false
    /** It went out of sight, and may be asked for again. */
    private var wasGone = false
    /** It opened something over itself, which Android would close along with it. */
    private var isCovered = false
    /** Another panel is over it. What they share can't be shown by both: only one of them would hear that it was closed. */
    private var isAway by mutableStateOf(false)
    /** There is nothing more to show, though Android takes a moment to put the window away. */
    private var isOver by mutableStateOf(false)
    private val settings = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        provider = app.provider
        if (it.resultCode == RESULT_OK) app.session.providerChanged()
        // Tapping the app's icon clears the page away, which isn't leaving it: whoever does that has just copied a key.
        if (provider == null) if (it.resultCode == RESULT_CANCELED) openSettings(Place.Choice) else leave()
    }

    private val microphone = registerForActivityResult(ActivityResultContracts.RequestPermission()) { app.listen() }
    /** Whoever says no when the power button first asks goes on with the keyboard, then and from then on. A question that was only closed, also by the power button itself, comes again. */
    private val microphoneFirst = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) app.listen() else if (shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) app.settings.listensFirst = false
    }
    private val photos = registerForActivityResult(PickPhotos) { app.attachments.read(it) }
    private val files = registerForActivityResult(PickFiles) { app.attachments.read(it) }
    /** The power button opened it, which is for talking unless someone chose otherwise. */
    private var isToListen = false
    /** The widget's microphone opened it, which is always for talking. */
    private var isToTalk = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        provider = app.provider
        if (provider == null && savedInstanceState == null) openSettings(Place.Choice)
        if (savedInstanceState == null) {
            // On its way out, and with it everything in it.
            if (!app.ask.isOpen) app.forget()
            opened(intent)
            // What dims the app behind is there already, and shouldn't go and come again.
            if (other == null) app.arrive()
        }
        setContent {
            ModemadeTheme(SelectedSkin) {
                if (!isOver && !isAway) provider?.let { key(app.ask) { AskPage(app.ask, app.reading, app.session, app.listening, app.attachments, app.screen, app.speaking, (app.asked ?: it).name, { talk() }, ::add, ::openSource, ::openSettings, ::leave) } }
            }
        }
    }

    /** The power button was held over it. There is nothing to open, and false if there is. */
    internal fun heldAgain(): Boolean {
        // Under a photo picker or a question from Android it can be seen, but not used.
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) || isFinishing || !app.ask.isOpen) return false
        if (app.settings.listensFirst && provider != null) talk(microphoneFirst)
        return true
    }

    private val isSeen get() = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    /** What the app holds isn't shown by another panel. */
    private val isMine get() = app.panel.let { it == null || it === this }

    /** A different panel that can be seen. */
    private val other get() = app.panel?.takeIf { it !== this && it.isSeen }

    /** Another panel shows the same in its place. */
    private fun giveWay() {
        isOver = true
        finishAndRemoveTask()
    }

    override fun onDestroy() {
        if (app.panel === this) app.panel = null
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!app.ask.isOpen) app.forget()
        opened(intent)
        if (wasGone && other == null) app.arrive()
    }

    private fun opened(intent: Intent) {
        // What is shared would be erased along with whatever is due to be.
        app.leaving.check()
        isToListen = intent.action == Intent.ACTION_ASSIST
        isToTalk = intent.component?.className == TALK
        when (intent.action) {
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let { app.attachments.read(listOf(it)) }
                // A link, or a passage from a page.
                ?: intent.getStringExtra(Intent.EXTRA_TEXT)?.let { app.ask.field.setTextAndPlaceCursorAtEnd(join(app.ask.field.text.trimEnd().toString(), it.take(LONGEST_SHARED))) }
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let(app.attachments::read)
        }
    }

    override fun onResume() {
        super.onResume()
        // Not any earlier: one that is under another panel is started again too, when that one is.
        takeOver()
        // Also after Android asked about the microphone, which counts as leaving but never took the panel out of sight.
        isLeft = false
        wasGone = false
        isCovered = false
        val canTalk = provider != null && app.ask.isOpen
        val (listens, talks) = (isToListen && app.settings.listensFirst) to isToTalk
        isToListen = false
        isToTalk = false
        if (canTalk && talks) talk() else if (canTalk && listens) talk(microphoneFirst)
    }

    private fun add(kind: Kind) {
        // Looking for something can take a while.
        app.leaving.isReading = true
        try {
            if (kind == Kind.Photo) photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) else files.launch(arrayOf("application/pdf", "text/*", "application/json"))
        } catch (_: ActivityNotFoundException) {
            app.leaving.isReading = false
        }
    }

    private fun talk(permission: ActivityResultLauncher<String> = microphone) {
        if (hasMicrophone(this)) return app.listen()
        isCovered = true
        permission.launch(Manifest.permission.RECORD_AUDIO)
    }

    /** Everything it opens comes through here, but not Android's question about the microphone. */
    @Deprecated("Deprecated in Java")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        @Suppress("DEPRECATION")
        super.startActivityForResult(intent, requestCode, options)
        isCovered = true
    }

    override fun onStart() {
        super.onStart()
        isLeft = false
    }

    /** Android keeps a panel from the power button apart from one opened in any other way, so there can be one already. */
    private fun takeOver() {
        val other = other
        isAway = false
        if (app.panel === this) return
        app.panel = this
        // Not before there is something in its place.
        if (other != null) window.decorView.doOnPreDraw { if (app.panel === this) { if (other.isCovered) other.isAway = true else other.giveWay() } }
    }

    public override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        isLeft = true
    }

    override fun onStop() {
        wasGone = true
        // All of it belongs to another panel by now.
        if (!isMine) {
            super.onStop()
            if (isLeft && !isFinishing) finishAndRemoveTask()
            return
        }
        app.listening.cancel()
        if (!isChangingConfigurations) app.speaking.stop()
        // Whoever comes back may have something else in mind.
        if (!isChangingConfigurations && !app.leaving.isReading) app.screen.forget()
        // It was on its way out, and nobody will see the rest of that. Then there is nothing to keep either.
        if (!app.ask.isOpen && !isFinishing) leave()
        super.onStop()
        // The app keeps everything. A page that stays behind would come back under a plain sheet, which Android shows in place of a picture of it.
        if (isLeft && !isFinishing) finishAndRemoveTask()
    }

    private fun openSource(address: String) { app.leaving.isReading = openWeb(address) }

    private fun leave() {
        // What is ready for the next time would already come in here.
        isOver = true
        if (isMine) app.forget()
        finishAndRemoveTask()
    }

    internal fun openSettings(start: Place) {
        // The key that was refused may not be the one in use any more.
        val page = if (start == Place.Key && app.asked != app.provider) Place.Providers else start
        settings.launch(SettingsActivity.intent(this, page).comingBack())
    }

    /** Neither is leaving. */
    private object PickPhotos : ActivityResultContracts.PickMultipleVisualMedia(Attachments.MOST) {
        override fun createIntent(context: Context, input: PickVisualMediaRequest) = super.createIntent(context, input).comingBack()
    }
    private object PickFiles : ActivityResultContracts.OpenMultipleDocuments() {
        override fun createIntent(context: Context, input: Array<String>) = super.createIntent(context, input).comingBack()
    }

    internal companion object {
        private const val LONGEST_SHARED = 4000
        /** Another name for this activity, which no other app can open. */
        private const val TALK = "com.gregmking.modemade.search.TalkActivity"

        /** As from the home screen: it comes back if it is still there. Android would slide the whole window in, with what dims the app behind it, and the panel brings its own movement. */
        fun intent(context: Context) = Intent(context, SearchActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)

        /** Android would hand out number 0 as version 0.1.0 made it, without the flag that is new since. */
        fun pending(context: Context): PendingIntent = PendingIntent.getActivity(context, 1, intent(context), PendingIntent.FLAG_IMMUTABLE)

        fun pendingTalk(context: Context): PendingIntent = PendingIntent.getActivity(context, 2, intent(context).setClassName(context, TALK), PendingIntent.FLAG_IMMUTABLE)
    }
}
