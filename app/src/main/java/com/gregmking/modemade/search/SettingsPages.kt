package com.gregmking.modemade.search

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.gregmking.modemade.design.api.AppAboutCard
import com.gregmking.modemade.design.api.AppActionPair
import com.gregmking.modemade.design.api.AppButton
import com.gregmking.modemade.design.api.AppIconMark
import com.gregmking.modemade.design.api.AppListRow
import com.gregmking.modemade.design.api.AppOptionRow
import com.gregmking.modemade.design.api.AppPage
import com.gregmking.modemade.design.api.AppPageIntro
import com.gregmking.modemade.design.api.AppPages
import com.gregmking.modemade.design.api.AppPanel
import com.gregmking.modemade.design.api.AppRowGroup
import com.gregmking.modemade.design.api.AppSection
import com.gregmking.modemade.design.api.AppSettingIcon
import com.gregmking.modemade.design.api.AppSymbol
import com.gregmking.modemade.design.api.AppText
import com.gregmking.modemade.design.api.AppTextField
import com.gregmking.modemade.design.api.AppToggle
import com.gregmking.modemade.design.api.GroupPosition
import com.gregmking.modemade.design.api.GroupRow
import com.gregmking.modemade.design.api.LabeledAction
import com.gregmking.modemade.design.api.Modemade
import com.gregmking.modemade.design.api.PageMove
import com.gregmking.modemade.design.api.SettingTone
import com.gregmking.modemade.design.api.TextRole
import com.gregmking.modemade.design.api.UiSymbol
import com.gregmking.modemade.design.api.decisions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Each with the one Back leads to. */
internal enum class Place(val up: Place?) { Choice(null), Settings(null), Wishes(Settings), Providers(Settings), Key(Providers), Licenses(Settings), License(Licenses) }

/** They open at [start]. [onChanged] is called when another key or provider is in use, or none is any more. */
@Composable
internal fun SettingsPages(app: SearchApp, start: Place, onChanged: () -> Unit, onDone: () -> Unit) {
    val settings = app.settings
    var place by rememberSaveable { mutableStateOf(start) }
    /** Whose key it is about. */
    var keyOf by rememberSaveable { mutableStateOf(app.provider?.id) }
    var license by rememberSaveable { mutableIntStateOf(0) }
    // Null until they are read. They never go into saved state.
    var wishes by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(settings) { wishes = withContext(Dispatchers.IO) { settings.wishes } }
    fun upFrom(at: Place) = if (at == start) null else if (at == Place.Key && start == Place.Choice) start else at.up
    val up = upFrom(place)
    // Only from the page that is there: one on its way out can still be tapped.
    fun leave(from: Place) { if (from == place) if (up == null) onDone() else place = up }
    fun openKey(provider: Provider) {
        keyOf = provider.id
        place = Place.Key
    }
    AppPages(place, { from, to -> if (generateSequence(from, ::upFrom).drop(1).contains(to)) PageMove.Close else PageMove.Open }, back = up, onBack = { leave(place) }) { shown ->
        val back = { leave(shown) }
        when (shown) {
            Place.Choice -> ChoicePage(app) {
                if (place != shown) return@ChoicePage
                if (!settings.hasKey(it)) openKey(it)
                else if (settings.choose(it)) {
                    onChanged()
                    onDone()
                }
            }
            Place.Settings -> SettingsPage(app, app.provider?.name, wishes, { if (place == shown) place = it }, back)
            Place.Wishes -> WishesPage(settings, wishes, { wishes = it }, back)
            Place.Providers -> ProvidersPage(app, onChanged, { if (place == shown) openKey(it) }, back)
            // Someone who connects the one they chose is done choosing.
            Place.Key -> app.providers.find { it.id == keyOf }?.let { ConnectPage(it, settings, onChanged) { if (start == Place.Choice && app.provider != null) onDone() else back() } }
            Place.Licenses -> LicensesPage({ license = it; place = Place.License }, back)
            Place.License -> LicensePage(license, back)
        }
    }
}

@Composable
private fun SettingsPage(app: SearchApp, provider: String?, wishes: String?, go: (Place) -> Unit, onDone: () -> Unit) = AppPage(stringResource(R.string.settings_title), stringResource(R.string.back), onDone) {
    val context = LocalContext.current
    val settings = app.settings
    var isAssistant by remember { mutableStateOf(isAssistant(context)) }
    var hasWidget by remember { mutableStateOf(AskWidget.isPlaced(context)) }
    var hasTile by remember { mutableStateOf(settings.hasTile) }
    var listensFirst by remember { mutableStateOf(settings.listensFirst) }
    var isChoosing by remember { mutableStateOf(false) }
    var hasVoice by remember { mutableStateOf(app.hasVoiceApp) }
    var usesVoice by remember { mutableStateOf(settings.usesVoice) }
    // Each may have changed elsewhere in the meantime.
    LifecycleResumeEffect(Unit) {
        isAssistant = isAssistant(context)
        hasWidget = AskWidget.isPlaced(context)
        hasTile = settings.hasTile
        listensFirst = settings.listensFirst
        hasVoice = app.hasVoiceApp
        onPauseOrDispose {}
    }
    val name = stringResource(R.string.product_name)
    val version = remember(context) { context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0)).versionName.orEmpty() }
    val hasCard = Modemade.decisions.aboutCard
    if (hasCard) AppAboutCard(name, version, { AppIconMark(painterResource(R.drawable.ic_launcher_foreground), painterResource(R.drawable.ic_launcher_background)) })
    AppSection(stringResource(R.string.answers))
    AppRowGroup(
        { Setting(it, R.string.provider, provider ?: stringResource(R.string.not_connected), UiSymbol.Search, SettingTone.Accent) { go(Place.Providers) } },
        { Setting(it, R.string.wishes_title, wishes?.ifEmpty { stringResource(R.string.wishes_none) }.orEmpty(), UiSymbol.Edit, SettingTone.Warm) { go(Place.Wishes) } },
    )
    AppSection(stringResource(R.string.ways))
    AppRowGroup(
        {
            val about = if (!isAssistant) R.string.power_about else if (listensFirst) R.string.power_listens else R.string.power_types
            Setting(it, R.string.power, stringResource(about), UiSymbol.Output, SettingTone.Green, R.string.set_up.takeIf { !isAssistant }) { if (isAssistant) isChoosing = true else context.openAssistantSetting() }
        },
        {
            val canAdd = remember { AskWidget.canAdd(context) }
            val about = if (hasWidget) R.string.widget_added else if (canAdd) R.string.widget_about else R.string.widget_by_hand
            Setting(it, R.string.widget, stringResource(about), UiSymbol.Grid, SettingTone.Cool, R.string.add.takeIf { canAdd && !hasWidget }, if (canAdd && !hasWidget) ({ AskWidget.add(context) }) else null)
        },
        {
            Setting(it, R.string.tile, stringResource(if (hasTile) R.string.tile_added else R.string.tile_about), UiSymbol.List, SettingTone.Neutral, R.string.add.takeIf { !hasTile },
                if (hasTile) null else ({ AskTile.add(context) { settings.hasTile = true; hasTile = true } }))
        },
    )
    if (hasVoice) {
        AppSection(stringResource(R.string.talking))
        AppRowGroup({
            fun use(on: Boolean) {
                settings.usesVoice = on
                usesVoice = on
            }
            AppToggle(stringResource(R.string.voice), usesVoice, ::use, detail = stringResource(R.string.voice_about), groupPosition = it, leading = { AppSettingIcon(UiSymbol.Mic, SettingTone.Accent) })
        })
    }
    AppSection(stringResource(R.string.about))
    AppRowGroup(
        if (hasCard) null else { position -> AppListRow(name, trailingText = version, groupPosition = position) },
        { Setting(it, R.string.licenses, null, UiSymbol.Info, SettingTone.Neutral) { go(Place.Licenses) } },
        { Outside(it, R.string.feedback, UiSymbol.Edit) { context.openWeb("$HOME/issues") } },
        { Outside(it, R.string.privacy, UiSymbol.Shield) { context.openWeb("$HOME/blob/main/PRIVACY.md") } },
    )
    if (isChoosing) PowerPanel(listensFirst, { settings.listensFirst = it; listensFirst = it }) { isChoosing = false }
}

/** What holding the power button starts with. */
@Composable
private fun PowerPanel(listensFirst: Boolean, onChange: (Boolean) -> Unit, onDone: () -> Unit) = AppPanel(onDone, stringResource(R.string.ask_close)) {
    val context = LocalContext.current
    var isRefused by remember { mutableStateOf(false) }
    fun choose(listens: Boolean) {
        onChange(listens)
        onDone()
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) choose(true) else {
            isRefused = true
            onChange(false)
        }
    }
    AppSection(stringResource(R.string.power))
    AppRowGroup(
        { AppOptionRow(stringResource(R.string.power_type), stringResource(R.string.power_type_about), !listensFirst, { choose(false) }, it) },
        {
            AppOptionRow(stringResource(R.string.power_listen), stringResource(if (isRefused) R.string.deaf_not_allowed_detail else R.string.power_listen_about), listensFirst,
                { if (hasMicrophone(context)) choose(true) else permission.launch(Manifest.permission.RECORD_AUDIO) }, it)
        },
    )
}

/** With an [act], what can be done about it has a button. Otherwise the whole row leads there, if anywhere. */
@Composable
private fun Setting(position: GroupPosition, name: Int, about: String?, symbol: UiSymbol, tone: SettingTone, act: Int? = null, onClick: (() -> Unit)?) {
    val title = stringResource(name)
    AppListRow(title, subtitle = about, leading = { AppSettingIcon(symbol, tone) }, groupPosition = position, onClick = onClick.takeIf { act == null },
        trailing = if (act == null || onClick == null) null else ({
            val label = stringResource(act)
            AppButton(label, onClick, Modifier.semantics { contentDescription = "$label, $title" }, Modemade.decisions.rowAction)
        }))
}

private const val HOME = "https://github.com/gregmking/modemade-search"

/** Leads to a page on the web. */
@Composable
private fun Outside(position: GroupPosition, name: Int, symbol: UiSymbol, onClick: () -> Unit) =
    AppListRow(stringResource(name), leading = { AppSettingIcon(symbol, SettingTone.Neutral) }, trailing = { AppSymbol(UiSymbol.OpenLink) }, groupPosition = position, onClick = onClick)

private fun isAssistant(context: Context) = context.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_ASSISTANT)

@Composable
private fun WishesPage(settings: Settings, kept: String?, onSaved: (String) -> Unit, back: () -> Unit) {
    val scope = rememberCoroutineScope()
    val field = remember(kept) { TextFieldState(kept.orEmpty()) }
    var isBusy by remember { mutableStateOf(false) }
    var hasFailed by remember { mutableStateOf(false) }
    val isLong = field.text.trim().length > LONGEST
    fun save() {
        isBusy = true
        scope.launch {
            val wishes = field.text.trim().toString()
            hasFailed = !withContext(Dispatchers.IO) { settings.saveWishes(wishes) }
            isBusy = false
            if (hasFailed) return@launch
            onSaved(wishes)
            back()
        }
    }
    val save = LabeledAction(stringResource(R.string.save), ::save, enabled = kept != null && !isBusy && !isLong && field.text.trim().toString() != kept)
    AppPage(stringResource(R.string.wishes_title), stringResource(R.string.back), back, foot = { AppActionPair(save) }) {
        AppPageIntro(stringResource(R.string.wishes_detail))
        AppTextField(field, stringResource(R.string.wishes_label), enabled = kept != null && !isBusy, minLines = 4, maxLines = 10, showLabel = false, placeholder = stringResource(R.string.wishes_example),
            error = if (isLong) stringResource(R.string.wishes_long) else if (hasFailed) stringResource(R.string.wishes_not_kept) else null)
    }
}

/** They go along with each question. The message about it has the number too. */
private const val LONGEST = 1000

/** Of what is in the app from others: the skin's fonts and icons, and what it asks the web with. */
internal val licenses: List<Pair<String, (Context) -> String>> = skinLicenses + ("OkHttp, Okio, kotlinx.coroutines" to { context: Context ->
    context.resources.openRawResource(R.raw.license_apache_2_0).bufferedReader().use { it.readText() }
})

@Composable
private fun LicensesPage(open: (Int) -> Unit, back: () -> Unit) = AppPage(stringResource(R.string.licenses), stringResource(R.string.back), back) {
    AppRowGroup(*licenses.mapIndexed<Pair<String, *>, GroupRow> { index, (name, _) -> { AppListRow(name, onClick = { open(index) }, groupPosition = it) } }.toTypedArray())
}

@Composable
private fun LicensePage(index: Int, back: () -> Unit) {
    val context = LocalContext.current
    val (name, read) = licenses[index]
    AppPage(name, stringResource(R.string.back), back) { AppText(remember(index) { read(context) }, Modifier.padding(horizontal = Modemade.tokens.spacing.textInset), TextRole.Supporting) }
}
