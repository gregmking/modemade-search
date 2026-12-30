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
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Android puts its own result in place of this when it clears the page away.
        setResult(LEFT)
        val app = application as SearchApp
        val start = intent.getStringExtra(START)?.let(Place::valueOf) ?: Place.Settings
        setContent { ModemadeTheme(SelectedSkin) { SettingsPages(app, start, onChanged = { setResult(if (app.provider == null) RESULT_CANCELED else RESULT_OK) }, onDone = ::finish) } }
    }

    internal companion object {
        const val LEFT = RESULT_FIRST_USER
        private const val START = "start"

        /** Back from [start] leaves again. */
        fun intent(context: Context, start: Place) = Intent(context, SettingsActivity::class.java).putExtra(START, start.name)
    }
}
