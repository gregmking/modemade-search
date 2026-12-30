package com.gregmking.modemade.search

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.gregmking.modemade.design.api.ModemadeTheme

/** Ends in RESULT_OK if another key or provider is in use, in RESULT_CANCELED if none is any more, and in [LEFT] if someone just went back. */
class SettingsActivity : ComponentActivity() {
    private var isChanged = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Android puts its own result in place of this when it clears the page away.
        setResult(LEFT)
        val app = application as SearchApp
        fun changed() {
            isChanged = true
            setResult(if (app.provider == null) RESULT_CANCELED else RESULT_OK)
        }
        // A page that was turned starts anew, and what was changed before still counts.
        if (savedInstanceState?.getBoolean(CHANGED) == true) changed()
        val start = intent.getStringExtra(START)?.let(Place::valueOf) ?: Place.Settings
        setContent { ModemadeTheme(SelectedSkin) { SettingsPages(app, start, ::changed, ::finish) } }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(CHANGED, isChanged)
    }

    internal companion object {
        const val LEFT = RESULT_FIRST_USER
        private const val START = "start"
        private const val CHANGED = "changed"

        /** Back from [start] leaves again. */
        fun intent(context: Context, start: Place) = Intent(context, SettingsActivity::class.java).putExtra(START, start.name)
    }
}
