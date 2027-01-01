package com.gregmking.modemade.search

import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gregmking.modemade.design.api.AnswerBlock
import com.gregmking.modemade.design.api.AnswerSource
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/** An answer, or a closer look, as far as it has come. */
@Stable
class Part internal constructor(private val lead: Boolean, private val before: () -> List<AnswerSource>) {
    var pages by mutableStateOf(emptyList<Page>())
        internal set
    var text by mutableStateOf("")
        internal set
    var isWorking by mutableStateOf(true)
        internal set
    /** It came to its end, rather than being stopped or breaking off. */
    var isWhole by mutableStateOf(false)
        internal set
    /** What has to stand under it wherever it is shared, if anything does. */
    var credit by mutableStateOf<Int?>(null)
        internal set
    /** Why it ended early, with what there was by then. */
    var trouble by mutableStateOf<Trouble?>(null)
        internal set

    private val byId by derivedStateOf {
        val known = before().associateBy { it.url }.toMutableMap()
        val cited = citedIds(text)
        // Quoted pages come first, in the order of the text. A page seen before keeps its number.
        pages.sortedBy { page -> cited.indexOf(page.id).let { if (it < 0) cited.size else it } }
            .associate { page -> page.id to known.getOrPut(page.url) { AnswerSource(known.size + 1, page.title, page.site, page.url) } }
    }

    /** The pages that weren't known before this part, by number. */
    val sources: List<AnswerSource> by derivedStateOf { (byId.values - before().toSet()).distinct() }
    val cited: List<AnswerSource> by derivedStateOf { citedIds(text).mapNotNull { byId[it] }.distinct() }
    val blocks: List<AnswerBlock> by derivedStateOf { answerBlocks(text, lead, isWhole) { byId[it] } }

    internal fun isBetterThan(other: Part?) = blocks.isNotEmpty() && (isWhole || other == null || text.length > other.text.length)
}

/** A question and what came of it. */
@Stable
class Turn internal constructor(val question: String, val attachments: List<Attachment> = emptyList()) {
    val first = Part(lead = true) { emptyList() }
    var closer by mutableStateOf<Part?>(null)
        internal set
    /** Why a closer look came to nothing. The first answer stands. */
    var deeperTrouble by mutableStateOf<Trouble?>(null)
        internal set
    val sources: List<AnswerSource> get() = first.sources + closer?.sources.orEmpty()

    internal fun newCloser() = Part(lead = false) { first.sources }
}

/**
 * Questions and answers, for as long as someone is at it. It lives in memory only: nothing here may be written to
 * a file, to saved state or to a log. Main thread only.
 */
@Stable
class SearchSession internal constructor(private val scope: CoroutineScope, private val look: (List<Said>, Effort) -> Flow<Found>) {
    private val all = mutableStateListOf<Turn>()
    val turns: List<Turn> get() = all
    /** Why the last question is back in the field. */
    var trouble by mutableStateOf<Trouble?>(null)
        private set
    var isWorking by mutableStateOf(false)
        private set
    /** Called when a search is over, however it ended. */
    var onIdle: () -> Unit = {}
    private var job: Job? = null
    /** Settles what becomes of the part being worked on. */
    private var settle: ((Trouble?) -> Unit)? = null
    /** A question that got no answer and had no place to go back to. */
    var waiting: Turn? = null
        private set

    /** [onReturned] gets the question back, with what went along, when it couldn't be answered at all, and says whether it had room for it. */
    fun ask(question: String, attachments: List<Attachment> = emptyList(), onReturned: (Turn) -> Boolean) {
        if (isWorking || question.isBlank()) return
        val turn = Turn(question.trim(), attachments)
        val talk = talkTo(turn.question, attachments)
        trouble = null
        waiting = null
        all += turn
        run(turn.first, talk, Effort.First) { why ->
            if (turn.first.blocks.isEmpty()) {
                all -= turn
                trouble = why
                // Whoever stopped it and is writing the next one is done with it.
                if (!onReturned(turn) && why != null) waiting = turn
            } else turn.first.trouble = why
        }
    }

    /** Asks the last question once more, after an answer that broke off. That one comes back if the new one is cut even shorter. */
    fun again() {
        val old = all.lastOrNull() ?: return
        if (isWorking || old.first.trouble == null) return
        all -= old
        val turn = Turn(old.question, old.attachments)
        val talk = talkTo(turn.question, turn.attachments)
        all += turn
        run(turn.first, talk, Effort.First) { why ->
            if (turn.first.isBetterThan(old.first)) turn.first.trouble = why
            else {
                all[all.lastIndex] = old
                if (why != null) old.first.trouble = why
            }
        }
    }

    /** What was said so far, without citations: every search counts its pages anew. */
    private fun talkTo(question: String, attachments: List<Attachment> = emptyList()) = all.flatMap { listOf(Said(true, it.question, it.attachments), Said(false, listOfNotNull(it.first, it.closer).joinToString("\n\n") { part -> part.blocks.asText() })) } + Said(true, question, attachments)

    /** Looks further into the last question. A closer look that was cut short can be taken again. */
    fun lookDeeper() {
        val turn = all.lastOrNull() ?: return
        if (isWorking || turn.closer?.isWhole == true || turn.first.text.isBlank()) return
        val before = turn.closer
        turn.closer = null
        val talk = talkTo(DEEPER)
        val part = turn.newCloser()
        turn.closer = part
        turn.deeperTrouble = null
        run(part, talk, Effort.Deeper) { why ->
            if (part.isBetterThan(before)) part.trouble = why
            else {
                turn.closer = before
                turn.deeperTrouble = why
            }
        }
    }

    /** Another provider, or another key, may do what the last one couldn't. */
    fun providerChanged() {
        fun Trouble?.isAboutProvider() = this != null && this != Trouble.Offline
        if (trouble.isAboutProvider()) trouble = if (waiting == null) null else Trouble.Service
        val turn = all.lastOrNull() ?: return
        for (part in listOfNotNull(turn.first, turn.closer)) if (part.trouble.isAboutProvider()) part.trouble = Trouble.Service
        if (turn.deeperTrouble.isAboutProvider()) turn.deeperTrouble = null
    }

    private fun run(part: Part, talk: List<Said>, effort: Effort, onSettled: (Trouble?) -> Unit) {
        isWorking = true
        settle = onSettled
        job = scope.launch {
            val why = try {
                look(talk, effort).collect {
                    when (it) {
                        is Found.Pages -> part.pages = (part.pages + it.pages).associateBy { page -> page.id }.values.toList()
                        is Found.Text -> part.text += it.text
                        is Found.Keep -> part.text = part.text.take(it.length)
                        is Found.Credit -> part.credit = it.words
                    }
                }
                part.isWhole = true
                if (part.blocks.isEmpty()) Trouble.Service else null
            } catch (e: IOException) {
                // With nothing added, that isn't why.
                Trouble.of(e).let { if (it == Trouble.Unread && talk.all { said -> said.attachments.isEmpty() }) Trouble.Service else it }
            }
            // An error can still come in after it was stopped or cleared, and is nobody's business then.
            ensureActive()
            finish(part)
            onSettled(why)
        }
    }

    private fun finish(part: Part?) {
        part?.isWorking = false
        isWorking = false
        job = null
        settle = null
        onIdle()
    }

    /** Stops looking. What there is stays; a question with nothing yet goes back to the field. */
    fun stop() {
        val end = settle ?: return
        job?.cancel()
        all.lastOrNull()?.let { it.closer ?: it.first }.also(::finish)
        end(null)
    }

    /** Throws everything away. */
    fun clear() {
        job?.cancel()
        finish(null)
        all.clear()
        trouble = null
        waiting = null
    }
}
