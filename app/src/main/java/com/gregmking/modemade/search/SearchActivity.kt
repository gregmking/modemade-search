package com.gregmking.modemade.search

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gregmking.modemade.design.api.ModemadeTheme

/** The panel, over whatever app is in use. Without a key it starts with the page that asks for one. */
class SearchActivity : ComponentActivity() {
    private val app get() = application as SearchApp
    private var ready by mutableStateOf(false)
    private val settings = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        ready = app.settings.hasKey
        if (it.resultCode == RESULT_OK) app.session.keyChanged()
        // Tapping the app's icon clears the page away, which isn't leaving it: whoever does that has just copied a key.
        if (!ready) if (it.resultCode == RESULT_CANCELED) openSettings() else leave()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        ready = app.settings.hasKey
        if (!ready && savedInstanceState == null) openSettings()
        val state = app.ask
        setContent {
            ModemadeTheme(SelectedSkin) {
                if (ready) AskPage(state, app.session, ::openSettings, ::leave)
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // It was on its way out, and nobody will see the rest of that.
        if (!app.ask.isOpen && !isFinishing) leave()
    }

    private fun leave() {
        app.forget()
        finishAndRemoveTask()
    }

    internal fun openSettings() {
        settings.launch(Intent(this, SettingsActivity::class.java))
    }
}
