package com.gregmking.modemade.search

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gregmking.modemade.design.api.ModemadeTheme

/** The panel, over whatever app is in use. Without a key it starts with the page that asks for one. */
class SearchActivity : ComponentActivity() {
    private val app get() = application as SearchApp
    private var ready by mutableStateOf(false)
    /** Someone went elsewhere, rather than the phone or the panel itself. */
    private var isLeft = false
    private val settings = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        ready = app.settings.hasKey
        if (it.resultCode == RESULT_OK) app.session.keyChanged()
        // Tapping the app's icon clears the page away, which isn't leaving it: whoever does that has just copied a key.
        if (!ready) if (it.resultCode == RESULT_CANCELED) openSettings(atKey = true) else leave()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        ready = app.settings.hasKey
        if (!ready && savedInstanceState == null) openSettings(atKey = true)
        setContent {
            ModemadeTheme(SelectedSkin) {
                if (ready) key(app.ask) { AskPage(app.ask, app.reading, app.session, ::openSource, ::openSettings, ::leave) }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        isLeft = false
    }

    public override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        isLeft = true
    }

    override fun onStop() {
        // It was on its way out, and nobody will see the rest of that. Then there is nothing to keep either.
        if (!app.ask.isOpen && !isFinishing) leave()
        super.onStop()
        // The app keeps everything. A page that stays behind would come back under a plain sheet, which Android shows in place of a picture of it.
        if (isLeft && !isFinishing) finishAndRemoveTask()
    }

    private fun openSource(address: String) { app.leaving.isReading = openWeb(address) }

    private fun leave() {
        app.forget()
        finishAndRemoveTask()
    }

    internal fun openSettings(atKey: Boolean) {
        settings.launch(Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.AT_KEY, atKey).comingBack())
    }

    internal companion object {
        /** As from the home screen: it comes back if it is still there. */
        fun intent(context: Context) = Intent(context, SearchActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        fun pending(context: Context): PendingIntent = PendingIntent.getActivity(context, 0, intent(context), PendingIntent.FLAG_IMMUTABLE)
    }
}
