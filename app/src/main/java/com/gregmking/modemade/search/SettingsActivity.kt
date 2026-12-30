package com.gregmking.modemade.search

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.gregmking.modemade.design.api.ModemadeTheme

/** Ends in RESULT_OK if there is a new key, and in [LEFT] if someone just went back. */
class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Android puts its own result in place of this when it clears the page away.
        setResult(LEFT)
        val atKey = intent.getBooleanExtra(AT_KEY, false)
        setContent { ModemadeTheme(SelectedSkin) { SettingsPages(application as SearchApp, atKey, onNewKey = { setResult(RESULT_OK) }, onDone = ::finish) } }
    }

    internal companion object {
        const val LEFT = RESULT_FIRST_USER
        /** Only the page for the key. */
        const val AT_KEY = "at_key"
    }
}
