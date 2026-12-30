package com.gregmking.modemade.search

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.gregmking.modemade.design.api.AppPage
import com.gregmking.modemade.design.api.AppText
import com.gregmking.modemade.design.api.Modemade
import com.gregmking.modemade.design.api.ModemadeTheme

class SearchActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { ModemadeTheme(SelectedSkin) { EarlyPage() } }
    }
}

/** Holds the app's place until there is something to ask. */
@Composable
internal fun EarlyPage() = AppPage(stringResource(R.string.early_title), stringResource(R.string.back), onBack = null) {
    AppText(stringResource(R.string.early_text), Modifier.padding(horizontal = Modemade.tokens.spacing.textInset))
}
