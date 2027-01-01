package com.gregmking.modemade.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalAutofillManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gregmking.modemade.design.api.AppActionPair
import com.gregmking.modemade.design.api.AppBusyMark
import com.gregmking.modemade.design.api.AppButton
import com.gregmking.modemade.design.api.AppPage
import com.gregmking.modemade.design.api.AppPageIntro
import com.gregmking.modemade.design.api.AppSymbol
import com.gregmking.modemade.design.api.AppText
import com.gregmking.modemade.design.api.AppTextField
import com.gregmking.modemade.design.api.ButtonKind
import com.gregmking.modemade.design.api.LabeledAction
import com.gregmking.modemade.design.api.Modemade
import com.gregmking.modemade.design.api.TextRole
import com.gregmking.modemade.design.api.TextTone
import com.gregmking.modemade.design.api.UiSymbol
import com.gregmking.modemade.design.api.decisions
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The key for one [provider]. It is never shown again once it is kept, and never goes into saved state. Whoever had none before
 * has been connected in order to answer; a new key for one that had says nothing about that.
 */
@Composable
internal fun ConnectPage(provider: Provider, settings: Settings, onChanged: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val autofill = LocalAutofillManager.current
    val field = remember { TextFieldState() }
    var stored by remember { mutableStateOf(settings.hasKey(provider)) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<Int?>(null) }

    fun connect() {
        if (busy) return
        if (field.text.isBlank()) return if (stored) onDone() else Unit
        busy = true
        problem = null
        scope.launch {
            val key = field.text.toString()
            problem = try {
                provider.check(key)
                val isKept = withContext(Dispatchers.IO) { settings.saveKey(provider, key) && (stored || settings.choose(provider)) }
                if (isKept) null else R.string.key_not_kept
            } catch (e: IOException) {
                when (Trouble.of(e)) {
                    Trouble.Offline -> R.string.key_offline
                    Trouble.Credit -> R.string.key_no_credit
                    Trouble.Key -> R.string.key_refused
                    else -> R.string.key_unknown
                }
            }
            busy = false
            if (problem == null) {
                onChanged()
                onDone()
            } else autofill?.cancel() // Or a password manager offers to keep a key that doesn't work.
        }
    }

    val inset = Modemade.tokens.spacing.textInset
    val go = LabeledAction(stringResource(R.string.go_on), ::connect, enabled = !busy && (stored || field.text.isNotBlank()))
    val getKey = LabeledAction(stringResource(R.string.get_key), { context.openWeb(provider.keys) })
    // An empty aside keeps the title on the page, under the picture.
    AppPage(stringResource(R.string.connect_title, provider.name), stringResource(R.string.back), onDone, above = KeyPicture, aside = {},
        foot = { AppActionPair(go, getKey.takeIf { !KEY_LINK_ON_PAGE }) }) {
        AppPageIntro(stringResource(R.string.connect_detail, provider.company))
        Column(Modifier.padding(top = 12.dp), Arrangement.spacedBy(12.dp)) {
            AppTextField(field, stringResource(R.string.key_label, provider.name), secret = true, error = problem?.let { stringResource(it, provider.company) }, enabled = !busy, onKeyboardAction = ::connect,
                placeholder = stringResource(if (stored) R.string.key_kept else R.string.key_paste))
            if (problem == null) Row(Modifier.padding(horizontal = inset).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                if (busy) AppBusyMark(size = 20.dp)
                AppText(stringResource(if (busy) R.string.key_checking else R.string.key_note, provider.company), role = TextRole.Supporting, tone = TextTone.Secondary)
            }
        }
        provider.hint?.let { AppText(stringResource(it), Modifier.padding(horizontal = inset), TextRole.Supporting, TextTone.Secondary) }
        val inMiddle = Modemade.decisions.centeredIntro
        Column(Modifier.fillMaxWidth(), horizontalAlignment = if (inMiddle) Alignment.CenterHorizontally else Alignment.Start) {
            // In line with the words above.
            val lined = if (inMiddle) Modifier else Modifier.offset(x = inset - Modemade.tokens.spacing.textButtonInset)
            if (KEY_LINK_ON_PAGE) Row(lined, verticalAlignment = Alignment.CenterVertically) {
                AppButton(getKey.label, getKey.onClick, kind = ButtonKind.Text)
                AppSymbol(UiSymbol.OpenLink, modifier = Modifier.offset(x = -Modemade.tokens.spacing.textButtonInset + 8.dp).size(18.dp), tint = Modemade.tokens.colors.accent)
            }
            if (stored) AppButton(stringResource(R.string.key_remove), {
                stored = !settings.removeKey(provider)
                if (!stored) onChanged()
                problem = if (stored) R.string.key_not_removed else null
            }, lined, ButtonKind.Text, !busy)
        }
    }
}
