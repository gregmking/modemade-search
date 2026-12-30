package com.gregmking.modemade.search

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gregmking.modemade.design.api.AppAnswer
import com.gregmking.modemade.design.api.AppAnswerActions
import com.gregmking.modemade.design.api.AppAskOverlay
import com.gregmking.modemade.design.api.AppAskState
import com.gregmking.modemade.design.api.AppQuestion
import com.gregmking.modemade.design.api.AppSearching
import com.gregmking.modemade.design.api.AppSourceList
import com.gregmking.modemade.design.api.AppText
import com.gregmking.modemade.design.api.AskAlert
import com.gregmking.modemade.design.api.AskWords
import com.gregmking.modemade.design.api.LabeledAction
import com.gregmking.modemade.design.api.SourceGroup
import com.gregmking.modemade.design.api.TextRole
import com.gregmking.modemade.design.api.TextTone
import com.gregmking.modemade.design.api.UiHaptic
import com.gregmking.modemade.design.api.rememberUiHaptics
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

/** Asking, and what came of it. */
@Composable
internal fun AskPage(state: AppAskState, session: SearchSession, onSettings: () -> Unit, onClosed: () -> Unit) {
    // Whose sources are being looked at.
    var listed by remember { mutableStateOf<Turn?>(null) }
    val read = rememberScrollState()
    // Each time from its top.
    val list = remember(listed) { ScrollState(0) }
    val turns = session.turns.toList()
    val last = turns.lastOrNull()
    val shown = listed?.takeIf { it in turns }

    // A question that got no answer goes back to where it was typed, unless there is another by now.
    fun back(question: String): Boolean {
        if (state.field.text.isNotBlank()) return false
        state.field.setTextAndPlaceCursorAtEnd(question)
        return true
    }
    fun send() {
        val question = state.field.text.toString()
        state.field.clearText()
        session.ask(question, ::back)
    }
    fun again() {
        val waiting = session.waiting
        if (session.trouble == null) session.again()
        else if (waiting != null) session.ask(waiting, ::back)
        else send()
    }

    val haptic = rememberUiHaptics()
    LaunchedEffect(last) {
        if (last == null || last.first.blocks.isNotEmpty()) return@LaunchedEffect
        snapshotFlow { last.first.blocks.isNotEmpty() }.first { it }
        haptic(UiHaptic.Answer)
    }
    // A follow-up comes to the top, with its answer below it.
    var top by remember { mutableStateOf<Pair<Turn, Int>?>(null) }
    LaunchedEffect(last) {
        if (turns.size > 1 && last?.first?.isWorking == true) read.animateScrollTo(snapshotFlow { top }.filterNotNull().first { it.first == last }.second)
    }

    AppAskOverlay(
        state,
        AskWords(
            stringResource(R.string.ask_title), stringResource(R.string.ask_note), stringResource(R.string.ask_hint), stringResource(R.string.ask_follow_up),
            stringResource(R.string.ask_send), stringResource(R.string.ask_stop), stringResource(R.string.ask_settings), stringResource(R.string.ask_close),
            stringResource(R.string.ask_new), stringResource(R.string.ask_back),
        ),
        onSend = ::send, onSettings = onSettings, onNew = { session.clear(); state.field.clearText() }, onClosed = onClosed,
        onStop = if (session.isWorking) session::stop else null,
        onBack = if (shown != null) ({ listed = null }) else null,
        alert = alert(session, ::again, onSettings).takeIf { shown == null },
        settled = turns.size > 1 || last == null || !last.first.isWorking || last.first.blocks.isNotEmpty(),
        scroll = if (shown != null) list else read,
        sheet = if (last == null) null else ({
            if (shown != null) Sources(shown)
            else turns.forEachIndexed { i, turn ->
                key(turn) {
                    val room = if (i > 0 && turn == last) with(LocalDensity.current) { read.viewportSize.toDp() } else 0.dp
                    Column(Modifier.heightIn(min = room).padding(top = if (i > 0) 32.dp else 0.dp).onPlaced { if (turn == last) top = turn to it.positionInParent().y.toInt() }) {
                        Found(turn) { listed = turn }
                    }
                }
            }
        }),
    )
}

/** The same one for as long as it is about the same thing: a new one makes itself felt. */
@Composable
private fun alert(session: SearchSession, onAgain: () -> Unit, onSettings: () -> Unit): AskAlert? {
    val cut = session.turns.lastOrNull()?.first?.trouble
    val why = session.trouble ?: cut ?: return null
    val aboutKey = why == Trouble.Key || why == Trouble.Credit
    val (title, detail) = when {
        why == Trouble.Key -> R.string.refused to R.string.refused_detail
        why == Trouble.Credit -> R.string.no_credit to R.string.no_credit_detail
        session.trouble == null -> R.string.unfinished to if (why == Trouble.Offline) R.string.unfinished_offline else R.string.unfinished_service
        why == Trouble.Offline -> R.string.offline to R.string.offline_detail
        why == Trouble.Busy -> R.string.busy to R.string.busy_detail
        else -> R.string.service to R.string.service_detail
    }
    val focus = LocalFocusManager.current
    val haptic = rememberUiHaptics()
    val act by rememberUpdatedState {
        if (aboutKey) onSettings()
        else {
            haptic(UiHaptic.Send)
            // The answer needs the room the keyboard takes.
            focus.clearFocus()
            onAgain()
        }
    }
    val words = AskAlert(stringResource(title), stringResource(detail), LabeledAction(stringResource(if (aboutKey) R.string.check_key else R.string.try_again), {}))
    return remember(words.title, words.detail, words.action.label) { words.copy(action = words.action.copy(onClick = { act() })) }
}

@Composable
private fun Found(turn: Turn, onSources: () -> Unit) {
    val context = LocalContext.current
    val part = turn.first
    AppQuestion(turn.question)
    if (part.blocks.isEmpty()) {
        // One that was stopped has left by the time this is drawn again.
        val page = part.pages.lastOrNull()
        return AppSearching(stringResource(R.string.searching), page?.let { stringResource(R.string.reading, it.site) })
    }
    val sources = turn.sources
    AppAnswer(part.blocks, sources, sites(sources.size), onSources, arriving = part.isWorking)
    if (part.isWorking) return
    if (sources.isEmpty()) AppText(stringResource(R.string.no_sources), Modifier.padding(top = 12.dp), TextRole.Supporting, TextTone.Secondary)
    val text = part.blocks.asText()
    AppAnswerActions(LabeledAction(stringResource(R.string.copy), { context.copy(text) }), stringResource(R.string.copied), LabeledAction(stringResource(R.string.share), { context.share(text) }))
}

@Composable
private fun sites(count: Int) = pluralStringResource(R.plurals.sites, count, count)

@Composable
private fun Sources(turn: Turn) {
    val context = LocalContext.current
    val sources = turn.sources
    val cited = turn.first.cited
    val groups = listOf(SourceGroup(stringResource(R.string.in_answer), cited), SourceGroup(stringResource(R.string.also_read), sources - cited.toSet()))
    AppSourceList(sites(sources.size), groups.filter { it.sources.isNotEmpty() }, stringResource(R.string.open), { context.openWeb(it.url) })
}
