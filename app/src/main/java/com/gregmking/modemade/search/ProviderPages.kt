package com.gregmking.modemade.search

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.gregmking.modemade.design.api.AppActionPair
import com.gregmking.modemade.design.api.AppListRow
import com.gregmking.modemade.design.api.AppOptionRow
import com.gregmking.modemade.design.api.AppPage
import com.gregmking.modemade.design.api.AppRowGroup
import com.gregmking.modemade.design.api.AppSection
import com.gregmking.modemade.design.api.AppSettingIcon
import com.gregmking.modemade.design.api.AppText
import com.gregmking.modemade.design.api.GroupRow
import com.gregmking.modemade.design.api.LabeledAction
import com.gregmking.modemade.design.api.Modemade
import com.gregmking.modemade.design.api.SettingTone
import com.gregmking.modemade.design.api.TextTone
import com.gregmking.modemade.design.api.UiSymbol

/** The first page there is. Nothing is chosen in advance, and nothing is recommended. [onPicked] gets the choice, which is only kept once there is a key for it. */
@Composable
internal fun ChoicePage(app: SearchApp, onPicked: (Provider) -> Unit) {
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    val go = LabeledAction(stringResource(R.string.go_on), { app.providers.find { it.id == picked }?.let(onPicked) }, enabled = picked != null)
    // An empty aside keeps the title on the page, under the picture.
    AppPage(stringResource(R.string.choice_title), stringResource(R.string.back), null, above = ChoicePicture, aside = {}, foot = { AppActionPair(go) }) {
        Detail(R.string.choice_detail)
        Rows(app.providers) { provider ->
            { AppOptionRow(provider.name, stringResource(if (app.settings.hasKey(provider)) R.string.choice_saved else provider.about), picked == provider.id, { picked = provider.id }, it) }
        }
    }
}

/** Who answers, later on. One with a key takes over at once. [onKey] opens the page for another's. */
@Composable
internal fun ProvidersPage(app: SearchApp, onChosen: () -> Unit, onKey: (Provider) -> Unit, back: () -> Unit) {
    var chosen by remember { mutableStateOf(app.provider) }
    fun choose(provider: Provider) {
        if (!app.settings.hasKey(provider)) return onKey(provider)
        if (provider == chosen || !app.settings.choose(provider)) return
        chosen = provider
        onChosen()
    }
    AppPage(stringResource(R.string.provider), stringResource(R.string.back), back) {
        Detail(if (app.session.turns.isEmpty()) R.string.provider_detail else R.string.provider_detail_open)
        Rows(app.providers) { provider ->
            { AppOptionRow(provider.name, stringResource(if (app.settings.hasKey(provider)) R.string.connected else R.string.not_connected), chosen == provider, { choose(provider) }, it) }
        }
        val connected = app.providers.filter(app.settings::hasKey)
        if (connected.isNotEmpty()) {
            AppSection(stringResource(R.string.saved_keys))
            Rows(connected) { provider ->
                { AppListRow(stringResource(R.string.saved_key, provider.name), subtitle = stringResource(R.string.saved_key_about), leading = { AppSettingIcon(UiSymbol.Key, SettingTone.Accent) }, onClick = { onKey(provider) }, groupPosition = it) }
            }
        }
    }
}

@Composable
private fun Detail(words: Int) = AppText(stringResource(words), Modifier.padding(horizontal = Modemade.tokens.spacing.textInset), tone = TextTone.Secondary)

@Composable
private fun Rows(providers: List<Provider>, row: (Provider) -> GroupRow) = AppRowGroup(*providers.map(row).toTypedArray())
