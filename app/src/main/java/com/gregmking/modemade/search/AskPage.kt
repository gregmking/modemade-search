package com.gregmking.modemade.search

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gregmking.modemade.design.api.AppAnswer
import com.gregmking.modemade.design.api.AppAnswerActions
import com.gregmking.modemade.design.api.AppAskOverlay
import com.gregmking.modemade.design.api.AppAskState
import com.gregmking.modemade.design.api.AppQuestion
import com.gregmking.modemade.design.api.AppSearching
import com.gregmking.modemade.design.api.AppSourceList
import com.gregmking.modemade.design.api.AppText
import com.gregmking.modemade.design.api.AppWorking
import com.gregmking.modemade.design.api.AskAdding
import com.gregmking.modemade.design.api.AskAddition
import com.gregmking.modemade.design.api.AskAlert
import com.gregmking.modemade.design.api.AskAttachment
import com.gregmking.modemade.design.api.AskListening
import com.gregmking.modemade.design.api.AskReading
import com.gregmking.modemade.design.api.AskWords
import com.gregmking.modemade.design.api.LabeledAction
import com.gregmking.modemade.design.api.SourceGroup
import com.gregmking.modemade.design.api.TextRole
import com.gregmking.modemade.design.api.TextTone
import com.gregmking.modemade.design.api.UiHaptic
import com.gregmking.modemade.design.api.UiSymbol
import com.gregmking.modemade.design.api.rememberUiHaptics
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

/** Where someone is in what was found. Like that, it stays in memory, because Android may take the page away while they are gone. */
internal class Reading {
    val scroll = ScrollState(0)
    /** Whose sources are being looked at. */
    var listed by mutableStateOf<Turn?>(null)
        private set
    /** Each time from its top. */
    var list = ScrollState(0)
        private set
    /** The answer that was last before a follow-up, and how far it had been read. */
    var before: Pair<Turn, Int>? = null

    fun open(turn: Turn) {
        list = ScrollState(0)
        listed = turn
    }
    fun back() { listed = null }

    /** Nothing of a search that is gone may stay behind here. */
    fun forget() {
        listed = null
        before = null
    }
}

/** Asking, and what came of it. [provider] is the name of whoever was asked, [onTalk] starts [listening], and [onAdd] finds more [attachments], next to what is on the [screen]. An answer can be read aloud by [speaking]. */
@Composable
internal fun AskPage(state: AppAskState, reading: Reading, session: SearchSession, listening: Listening, attachments: Attachments, screen: Screen, speaking: Speaking, provider: String, onTalk: () -> Unit, onAdd: (Kind) -> Unit, onSource: (String) -> Unit, onSettings: (Place) -> Unit, onClosed: () -> Unit) {
    val read = reading.scroll
    val turns = session.turns.toList()
    val last = turns.lastOrNull()
    val shown = reading.listed?.takeIf { it in turns }

    val focus = LocalFocusManager.current
    // A question that got no answer goes back to where it was typed, unless there is another by now.
    fun back(turn: Turn): Boolean {
        if (state.field.text.isNotBlank() || attachments.list.isNotEmpty()) return false
        state.field.setTextAndPlaceCursorAtEnd(turn.question)
        attachments.giveBack(turn.attachments)
        return true
    }
    fun deeper() {
        // It comes in where the keyboard is.
        focus.clearFocus()
        speaking.stop()
        session.lookDeeper()
    }
    fun sendTyped() {
        val question = state.field.text.toString()
        // Not a word was heard, or something else has started meanwhile.
        if (question.isBlank() || session.isWorking) return
        state.field.clearText()
        attachments.forgetTrouble()
        screen.forget()
        speaking.stop()
        speaking.forgetTrouble()
        session.ask(question, attachments.take(), ::back)
    }
    /** Waits for what is still being read. */
    fun send() = listening.end(Listening.BEFORE_SENDING) { attachments.whenRead(::sendTyped) }
    fun talk() {
        focus.clearFocus()
        onTalk()
    }
    fun again() {
        val waiting = session.waiting
        speaking.stop()
        if (session.trouble == null) if (last?.first?.trouble != null) session.again() else session.lookDeeper()
        else if (waiting != null) session.ask(waiting.question, waiting.attachments, ::back)
        else send()
    }

    val haptic = rememberUiHaptics()
    val life = LocalLifecycleOwner.current.lifecycle
    val part = last?.closer ?: last?.first
    LaunchedEffect(part) {
        if (part == null || !part.isWorking || part.blocks.isNotEmpty()) return@LaunchedEffect
        snapshotFlow { part.blocks.isNotEmpty() }.first { it }
        // Not in a pocket.
        if (life.currentState.isAtLeast(Lifecycle.State.STARTED)) haptic(UiHaptic.Answer)
    }
    // A follow-up comes to the top, with its answer below it.
    var top by remember { mutableStateOf<Pair<Turn, Int>?>(null) }
    LaunchedEffect(last) {
        val before = reading.before
        if (turns.size > 1 && last?.first?.isWorking == true) {
            if (before?.first != turns[turns.size - 2]) reading.before = turns[turns.size - 2] to read.value
            read.animateScrollTo(snapshotFlow { top }.filterNotNull().first { it.first == last }.second)
        } else if (before != null && before.first == last) {
            // It came to nothing, and the answer before it is the last again.
            reading.before = null
            read.scrollTo(before.second)
        }
    }

    val about = when (attachments.list.size) {
        0 -> null
        1 -> attachments.list.single().let { if (it.isScreen) R.string.ask_screen else if (it.kind == Kind.Photo) R.string.ask_photo else R.string.ask_file }
        else -> R.string.ask_these
    }

    // The phone would turn its screen off while someone thinks, or only listens.
    val view = LocalView.current
    DisposableEffect(listening.isActive || speaking.turn != null) {
        view.keepScreenOn = listening.isActive || speaking.turn != null
        onDispose { view.keepScreenOn = false }
    }

    val picture = screen.picture.takeIf { !attachments.isReading && attachments.list.none { it.isScreen } }
    val addScreen = { if (picture != null) attachments.readScreen(picture) }
    AppAskOverlay(
        state,
        AskWords(
            stringResource(R.string.ask_title), if (about != null) stringResource(about) else stringResource(R.string.ask_hint), stringResource(about ?: R.string.ask_follow_up),
            stringResource(R.string.ask_send), stringResource(R.string.ask_stop), stringResource(R.string.ask_settings), stringResource(R.string.ask_close),
            stringResource(R.string.ask_new), stringResource(R.string.ask_back),
        ),
        onSend = ::send, onSettings = { onSettings(Place.Settings) }, onNew = { listening.cancel(); listening.forgetTrouble(); attachments.clear(); screen.forget(); speaking.stop(); speaking.forgetTrouble(); session.clear(); reading.forget(); state.field.clearText() }, onClosed = onClosed,
        onStop = if (session.isWorking) session::stop else null,
        onBack = if (shown != null) reading::back else null,
        alert = (unfit(attachments) ?: unseen(screen) ?: deaf(listening, ::talk) ?: mute(speaking) ?: alert(session, provider, ::again, onSettings)).takeIf { shown == null },
        attachments = attachments.list.map { it.chip(LabeledAction(stringResource(R.string.remove, it.name), { attachments.remove(it) })) } + if (attachments.isReading) listOf(AskAttachment(stringResource(R.string.adding))) else emptyList(),
        // Only while listening: the menu with the same thing in it goes with the field.
        offer = if (picture == null || !listening.isActive) null else AskAddition(stringResource(R.string.add_screen), UiSymbol.Screen, addScreen),
        adding = AskAdding(stringResource(R.string.add_something), listOfNotNull(
            AskAddition(stringResource(R.string.photos), UiSymbol.Photo) { onAdd(Kind.Photo) },
            AskAddition(stringResource(R.string.files), UiSymbol.File) { onAdd(Kind.Pdf) },
            if (picture == null && !screen.isOff) null else AskAddition(stringResource(R.string.your_screen), UiSymbol.Screen, if (screen.isOff) ({ screen.isMissed = true }) else addScreen),
        )),
        talk = LabeledAction(stringResource(R.string.talk), ::talk),
        listening = if (!listening.isActive) null else AskListening(
            stringResource(if (listening.isOn || listening.isEnding) R.string.listening else R.string.listening_soon), if (listening.isOn) stringResource(R.string.start_talking) else "",
            LabeledAction(stringResource(R.string.ask_stop), { listening.end(Listening.LAST_WORDS) }), { listening.level }, listening.isOn, listening.isEnding,
        ),
        reading = if (speaking.turn == null) null else AskReading(stringResource(R.string.reading_aloud), LabeledAction(stringResource(R.string.ask_stop), speaking::stop), { speaking.level }),
        settled = turns.size > 1 || last == null || !last.first.isWorking || last.first.blocks.isNotEmpty(),
        scroll = if (shown != null) reading.list else read,
        sheet = if (last == null) null else ({
            if (shown != null) Sources(shown, onSource)
            else turns.forEachIndexed { i, turn ->
                key(turn) {
                    val room = if (i > 0 && turn == last) with(LocalDensity.current) { read.viewportSize.toDp() } else 0.dp
                    Column(Modifier.heightIn(min = room).padding(top = if (i > 0) 32.dp else 0.dp).onPlaced { if (turn == last) top = turn to it.positionInParent().y.toInt() }) {
                        Found(turn, speaking, turns.take(i + 1).any { it.attachments.isNotEmpty() }, ::deeper.takeIf { turn == last && !session.isWorking }, { reading.open(turn) }, onSource)
                    }
                }
            }
        }),
    )
}

private fun Attachment.chip(remove: LabeledAction? = null) = AskAttachment(name, preview, remove)

/** Why something can't go along. */
@Composable
private fun unfit(attachments: Attachments): AskAlert? {
    val (title, detail) = when (attachments.trouble ?: return null) {
        Unfit.Kind -> R.string.unfit_kind to R.string.unfit_kind_detail
        Unfit.Size -> R.string.unfit_size to R.string.unfit_size_detail
        Unfit.Locked -> R.string.unfit_locked to R.string.unfit_locked_detail
        Unfit.Unreadable -> R.string.unfit_unreadable to R.string.unfit_unreadable_detail
    }
    val words = AskAlert(stringResource(title), stringResource(detail), LabeledAction(stringResource(R.string.ok), attachments::forgetTrouble))
    return remember(attachments.trouble) { words }
}

/** Why there is no picture of the screen. */
@Composable
private fun unseen(screen: Screen): AskAlert? {
    if (!screen.isMissed) return null
    val context = LocalContext.current
    val words = AskAlert(stringResource(R.string.unseen), stringResource(R.string.unseen_detail), LabeledAction(stringResource(R.string.open_settings), { screen.isMissed = false; context.openAssistantSetting() }))
    return remember { words }
}

/** Why nobody is listening. */
@Composable
private fun deaf(listening: Listening, onTalk: () -> Unit): AskAlert? {
    val why = listening.trouble ?: return null
    val context = LocalContext.current
    val (title, detail) = when (why) {
        Deaf.NotAllowed -> R.string.deaf_not_allowed to R.string.deaf_not_allowed_detail
        Deaf.Busy -> R.string.deaf_busy to R.string.deaf_busy_detail
        Deaf.Offline -> R.string.offline to R.string.deaf_offline_detail
        Deaf.Voice -> R.string.deaf_voice to R.string.deaf_voice_detail
        Deaf.Failed -> R.string.deaf_failed to R.string.deaf_failed_detail
    }
    val act by rememberUpdatedState { if (why == Deaf.NotAllowed) context.openAppSettings() else onTalk() }
    val words = AskAlert(stringResource(title), stringResource(detail), LabeledAction(stringResource(if (why == Deaf.NotAllowed) R.string.open_settings else R.string.try_again), {}))
    return remember(why) { words.copy(action = words.action.copy(onClick = { act() })) }
}

/** The phone has no voice, or none that works. */
@Composable
private fun mute(speaking: Speaking): AskAlert? {
    if (!speaking.hasFailed) return null
    val context = LocalContext.current
    val words = AskAlert(stringResource(R.string.mute), stringResource(R.string.mute_detail), LabeledAction(stringResource(R.string.open_settings), { speaking.forgetTrouble(); context.openVoiceSettings() }))
    return remember { words }
}

/** What went wrong, and what [provider] or the person can do about it. The same one for as long as it is about the same thing: a new one makes itself felt. */
@Composable
private fun alert(session: SearchSession, provider: String, onAgain: () -> Unit, onSettings: (Place) -> Unit): AskAlert? {
    val last = session.turns.lastOrNull()
    // The newest comes first: a closer look that broke off may have been tried again since.
    val deeper = last?.deeperTrouble
    val why = session.trouble ?: last?.first?.trouble ?: deeper ?: last?.closer?.trouble ?: return null
    // Where something can be done about it. Otherwise it can be tried again.
    val (label, place) = when (why) {
        Trouble.Key -> R.string.check_key to Place.Key
        Trouble.Credit, Trouble.Declined, Trouble.Unread -> R.string.change_provider to Place.Providers
        else -> R.string.try_again to null
    }
    val (title, detail) = when {
        why == Trouble.Key -> R.string.refused to R.string.refused_detail
        why == Trouble.Credit -> R.string.no_credit to R.string.no_credit_detail
        why == Trouble.Declined -> R.string.declined to if (session.trouble == null) R.string.declined_answer else R.string.declined_detail
        why == Trouble.Unread -> R.string.unread to if (session.trouble == null) R.string.unread_answer else R.string.unread_detail
        why == Trouble.NoSearch -> R.string.no_search to R.string.no_search_detail
        session.trouble == null && last?.first?.trouble == null && deeper != null -> R.string.not_deeper to when (why) {
            Trouble.Offline -> R.string.offline_detail
            Trouble.Busy -> R.string.busy_detail
            else -> R.string.service_detail
        }
        session.trouble == null -> R.string.unfinished to if (why == Trouble.Offline) R.string.unfinished_offline else R.string.unfinished_service
        why == Trouble.Offline -> R.string.offline to R.string.offline_detail
        why == Trouble.Busy -> R.string.busy to R.string.busy_detail
        else -> R.string.service to R.string.service_detail
    }
    val focus = LocalFocusManager.current
    val haptic = rememberUiHaptics()
    val act by rememberUpdatedState {
        if (place != null) onSettings(place)
        else {
            haptic(UiHaptic.Send)
            // The answer needs the room the keyboard takes.
            focus.clearFocus()
            onAgain()
        }
    }
    // Nobody sees which question this is about once another is in the field.
    val waiting = session.waiting?.takeIf { session.trouble != null }?.question
    val advice = stringResource(detail, provider)
    val words = AskAlert(stringResource(title, provider), if (waiting == null) advice else stringResource(R.string.waiting, waiting, advice), LabeledAction(stringResource(label), {}))
    return remember(words.title, words.detail, words.action.label) { words.copy(action = words.action.copy(onClick = { act() })) }
}

/** With something [added] here or before, an answer may rest on that alone. [onDeeper] is there if this question can still be looked into. */
@Composable
private fun Found(turn: Turn, speaking: Speaking, added: Boolean, onDeeper: (() -> Unit)?, onSources: () -> Unit, onSource: (String) -> Unit) {
    val context = LocalContext.current
    val first = turn.first
    val closer = turn.closer
    val open = stringResource(R.string.open)
    AppQuestion(turn.question, attachments = turn.attachments.map { it.chip() })
    if (first.blocks.isEmpty()) return AppSearching(stringResource(R.string.searching), reading(first))
    val restsOnAdded = added && first.cited.isEmpty()
    val sources = if (restsOnAdded) emptyList() else first.sources
    AppAnswer(first.blocks, sources, sites(R.plurals.sites, sources.size), onSources, open, { onSource(it.url) }, arriving = first.isWorking)
    if (first.isWorking) return
    if (sources.isEmpty() && !restsOnAdded) AppText(stringResource(R.string.no_sources), Modifier.padding(top = 12.dp), TextRole.Supporting, TextTone.Secondary)
    if (closer != null) {
        val count = closer.pages.size
        if (closer.blocks.isEmpty()) return AppWorking(stringResource(R.string.deeper_working), reading(closer),
            if (count == 0) stringResource(R.string.searching) else pluralStringResource(R.plurals.found, count, count), count)
        val new = closer.sources
        AppAnswer(closer.blocks, new.ifEmpty { first.sources }, if (new.isEmpty()) sites(R.plurals.sites, first.sources.size) else sites(R.plurals.more_sites, new.size), onSources, open, { onSource(it.url) }, title = stringResource(R.string.closer),
            sourceCount = if (restsOnAdded && closer.cited.isEmpty()) 0 else turn.sources.size, arriving = closer.isWorking)
        if (closer.isWorking) return
    }
    val text = (first.blocks + closer?.blocks.orEmpty()).asText()
    val credits = listOfNotNull(first.credit, closer?.credit).distinct().map { stringResource(it) }
    val shared = (listOf(text) + credits).joinToString("\n\n")
    // What went wrong has a button of its own, over the field.
    val isWell = first.trouble == null && turn.deeperTrouble == null && closer?.trouble == null
    AppAnswerActions(
        LabeledAction(stringResource(R.string.copy), { context.copy(text) }), stringResource(R.string.copied), LabeledAction(stringResource(R.string.share), { context.share(shared) }),
        deeper = onDeeper?.takeIf { isWell && closer?.isWhole != true }?.let { LabeledAction(stringResource(R.string.deeper), it) },
        listen = LabeledAction(stringResource(if (speaking.turn == turn) R.string.ask_stop else R.string.listen), { if (speaking.turn == turn) speaking.stop() else speaking.start(turn) }), isReading = speaking.turn == turn,
    )
}

@Composable
private fun reading(part: Part) = part.pages.lastOrNull()?.let { stringResource(R.string.reading, it.site) }

@Composable
private fun sites(words: Int, count: Int) = pluralStringResource(words, count, count)

@Composable
private fun Sources(turn: Turn, onSource: (String) -> Unit) {
    val all = turn.sources
    val cited = turn.first.cited
    val closer = turn.closer?.cited.orEmpty() - cited.toSet()
    val groups = listOf(R.string.in_answer to cited, R.string.in_closer to closer, R.string.also_read to all - cited.toSet() - closer.toSet())
    AppSourceList(sites(R.plurals.sites, all.size), groups.filter { it.second.isNotEmpty() }.map { (title, sources) -> SourceGroup(stringResource(title), sources) },
        stringResource(R.string.open), { onSource(it.url) })
}
