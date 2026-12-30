package com.gregmking.modemade.search

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.gregmking.modemade.design.api.ModemadeTheme

class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as SearchApp
        setContent { ModemadeTheme(SelectedSkin) { ConnectPerplexity(app.settings, app.perplexity::accepts, ::finish) } }
    }
}
