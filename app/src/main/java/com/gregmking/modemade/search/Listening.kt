package com.gregmking.modemade.search

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.SpeechRecognizer
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.WritableByteChannel
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Why nobody is listening. */
enum class Deaf { NotAllowed, Busy, Offline, Failed, Voice }

/**
 * The ways to have a phone's recognizer listen, best first. A recognizer that takes sound gets it from the one
 * microphone Search keeps open, so nothing is missed when it has to start again. Not every one does. [Voice] is another
 * app, and only for whoever turned it on.
 */
internal enum class Way(val onDevice: Boolean, val takesSound: Boolean) { Voice(false, true), Private(true, true), PrivateItself(true, false), Standard(false, true), StandardItself(false, false) }

/**
 * Writes down what someone says, until they say they are done. A pause never ends it and never sends anything: when the
 * phone's recognizer gives up during one, it is started again. Sound and words are only ever in memory. Main thread only.
 */
@Stable
internal class Listening(private val ears: Ears, private val settings: Settings) {
    /** From the start until the last words are in. */
    var isActive by mutableStateOf(false)
        private set
    /** Now it can be heard. */
    var isOn by mutableStateOf(false)
        private set
    /** The microphone is off, and the last words are still to come. */
    var isEnding by mutableStateOf(false)
        private set
    var trouble by mutableStateOf<Deaf?>(null)
        private set
    /** How loud it is, from 0 to 1. */
    var level by mutableFloatStateOf(0f)
        private set

    private val main = Handler(Looper.getMainLooper())
    private val giveUp = Runnable { if (way == Way.Voice && session?.hasWords == false) fail(Deaf.Voice) else finished() }
    private val nobody = Runnable { end(LAST_WORDS) }
    private val opening = Runnable { open() }

    private var onWords: (String) -> Unit = {}
    private var onEnd: () -> Unit = {}
    /** What stands: what was typed before, and every sentence that is done. */
    private var said = ""
    /** What is still being worked out. */
    private var saying = ""
    private var lastHeard = 0L
    private var loudest = 0f

    private var microphone: AutoCloseable? = null
    private var quiet: AutoCloseable? = null
    /** What no recognizer has taken yet. */
    private val sound = LinkedBlockingDeque<ByteArray>()
    private var way = Way.Private
    /** Something louder than the room was heard since it started. */
    private var hasSound = false
    /** There was a word since it started. */
    private var hasWritten = false
    /** Ways that seem to hear nothing. That is only certain once another way does: a call can take the sound from all of them. */
    private val suspects = mutableSetOf<Way>()
    private var recognizer: Recognizer? = null
    private var session: Session? = null
    private var feeder: Thread? = null
    private var failures = 0
    /** How often in a row a recognizer was done before it can have heard anything. */
    private var shrugs = 0

    /** Goes on after the words that are there [before]. [onWords] gets them all, each time there are more. */
    fun start(before: String, onWords: (String) -> Unit) {
        if (isActive) return
        trouble = null
        if (!ears.isAllowed) { trouble = Deaf.NotAllowed; return }
        this.onWords = onWords
        onEnd = {}
        said = before.trimEnd()
        saying = ""
        failures = 0
        shrugs = 0
        loudest = 0f
        hasSound = false
        hasWritten = false
        suspects.clear()
        heard()
        sound.clear()
        isActive = true
        quiet = ears.quiet()
        way = Way.entries.first()
        if (isUsable(way)) open() else next()
    }

    /** Turns the microphone off. [onEnd] comes once the last words are in, or after [patience]. A second call doesn't wait for them any more. */
    fun end(patience: Long, onEnd: () -> Unit = {}) {
        if (!isActive) return onEnd()
        this.onEnd = onEnd
        if (isEnding) return finished()
        isEnding = true
        isOn = false
        level = 0f
        microphone?.close()
        microphone = null
        main.removeCallbacks(nobody)
        // Whoever stopped talking a while ago has nothing more to wait for, unless a slow recognizer hasn't written any of it yet.
        // Voice goes over all of it once more, though.
        val isVoice = way == Way.Voice && hasSound
        val isOwed = isVoice || !hasWritten && (hasSound || !way.takesSound)
        if (!isOwed && SystemClock.uptimeMillis() - lastHeard > QUIET) return finished()
        main.postDelayed(giveUp, if (isVoice) maxOf(patience, VOICE) else patience)
        if (session != null) session?.finish()
        else if (way.takesSound) {
            main.removeCallbacks(opening)
            open()
        } else finished() // One that listens by itself would turn the microphone on again.
    }

    /** At once, with the words there are. */
    fun cancel() {
        if (!isActive) return
        onEnd = {}
        finished()
    }

    /** It has been said why. */
    fun forgetTrouble() { trouble = null }

    private fun finished() {
        main.removeCallbacksAndMessages(null)
        microphone?.close()
        microphone = null
        closeRecognizer()
        quiet?.close()
        quiet = null
        sound.clear()
        said = ""
        saying = ""
        level = 0f
        isOn = false
        isEnding = false
        isActive = false
        onWords = {}
        val then = onEnd
        onEnd = {}
        then()
    }

    private fun fail(why: Deaf) {
        cancel()
        trouble = why
    }

    private fun closeRecognizer() {
        session?.close()
        session = null
        recognizer?.close()
        recognizer = null
    }

    private fun heard() {
        lastHeard = SystemClock.uptimeMillis()
        main.removeCallbacks(nobody)
        if (!isEnding) main.postDelayed(nobody, NOBODY)
    }

    private fun isUsable(way: Way) = if (way == Way.Voice) settings.usesVoice else way !in settings.deafWays

    /** The next best way, if there is one. */
    private fun next(onDevice: Boolean = true) {
        closeRecognizer()
        failures = 0
        shrugs = 0
        way = Way.entries.firstOrNull { it > way && (onDevice || !it.onDevice) && isUsable(it) } ?: return fail(Deaf.Failed)
        open()
    }

    private fun open() {
        if (way.takesSound) {
            if (microphone == null && !isEnding) microphone = ears.microphone({ pcm, loudness -> hear(pcm, loudness) }, { main.post(::lost) }) ?: return fail(Deaf.Busy)
        } else {
            microphone?.close()
            microphone = null
        }
        val recognizer = recognizer ?: (if (way == Way.Voice) ears.voice() else ears.recognizer(way.onDevice))?.also { recognizer = it } ?: return next()
        val session = Session(way)
        this.session = session
        session.start(recognizer)
        if (isEnding) session.finish()
    }

    private fun again(after: Long) {
        session?.close()
        session = null
        main.postDelayed(opening, after)
    }

    /** On the microphone's thread. */
    private fun hear(pcm: ByteArray, loudness: Float) {
        sound.addLast(pcm)
        while (sound.size > BEHIND) sound.pollFirst()
        main.post {
            if (microphone == null) return@post
            isOn = true
            show(loudness)
            if (session?.isUnheard == true) deaf()
        }
    }

    /** Speech is far from the loudest a microphone can take, and how far differs by phone. */
    private fun show(loudness: Float) {
        loudest = maxOf(loudest * 0.995f, loudness, SOFT_SPEECH)
        level = ((loudness / loudest - 0.12f) / 0.6f).coerceIn(0f, 1f)
        if (loudness > SOFT_SPEECH && level > 0.5f) {
            lastHeard = SystemClock.uptimeMillis()
            hasSound = true
        }
    }

    /** This recognizer pays no attention to what it is given. It can still listen by itself. */
    private fun deaf() {
        if (way == Way.Voice) return session?.voiceLost() ?: next()
        suspects += way
        settle(saying)
        sound.clear()
        next()
    }

    private fun lost() {
        if (microphone == null) return
        microphone = null
        // It may have been lost to the recognizer itself.
        if (session?.hasTaken == false) deaf() else fail(Deaf.Busy)
    }

    private fun show() = onWords(join(said, saying))

    private fun wrote() {
        hasWritten = true
        if (suspects.isEmpty()) return
        settings.deafWays += suspects
        suspects.clear()
    }

    private fun settle(words: String) {
        said = join(said, words)
        saying = ""
        show()
    }

    /** One go of the recognizer. Most last until the sound ends, others until the first pause. */
    private inner class Session(private val way: Way) : RecognitionListener {
        private val pipe = if (way.takesSound) ears.pipe() else null
        @Volatile private var isClosed = false
        @Volatile private var isLast = false
        @Volatile private var taken = 0
        private var mine: Thread? = null
        @Volatile var hasWords = false
            private set
        /** What Voice took before it wrote a word. */
        private val given = ArrayDeque<ByteArray>()
        private val began = SystemClock.uptimeMillis()
        private val isCurrent get() = session === this

        /** More than what fits between the two. */
        val hasTaken get() = taken > ROOM
        val isUnheard get() = way.takesSound && !hasTaken && sound.size > UNHEARD

        fun start(recognizer: Recognizer) {
            pipe?.into?.let { into ->
                val before = feeder
                mine = thread(name = "listening") {
                    // Nothing may get out of order.
                    try { before?.join() } catch (_: InterruptedException) { return@thread into.close() }
                    feed(into)
                }
                feeder = mine
            }
            recognizer.start(pipe, this)
        }

        private fun feed(into: WritableByteChannel) = into.use {
            var pcm: ByteArray? = null
            try {
                while (!isClosed) {
                    val last = isLast
                    pcm = sound.poll(20, TimeUnit.MILLISECONDS) ?: if (last) break else continue
                    val left = ByteBuffer.wrap(pcm)
                    while (left.hasRemaining()) it.write(left)
                    taken += pcm.size
                    if (way == Way.Voice && !hasWords) keep(pcm)
                    pcm = null
                }
            } catch (_: IOException) {
                // The recognizer let go.
            } catch (_: InterruptedException) {
                // It is closed.
            }
            // For the next one.
            pcm?.let(sound::addFirst)
        }

        private fun keep(pcm: ByteArray) = synchronized(given) {
            given.addLast(pcm)
            if (given.size > BEHIND) given.removeFirst()
        }

        fun finish() {
            isLast = true
            if (!way.takesSound) recognizer?.finish()
        }

        fun close() {
            isClosed = true
            mine?.interrupt()
            pipe?.out?.close()
        }

        private fun words(results: Bundle?) = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()

        override fun onReadyForSpeech(params: Bundle?) {
            if (isCurrent && !way.takesSound && !isEnding) isOn = true
        }

        override fun onRmsChanged(rmsdB: Float) {
            // Recognizers give it in decibels, usually from -2 to 10.
            if (isCurrent && !way.takesSound && !isEnding) level = ((rmsdB + 2) / 12).coerceIn(0f, 1f)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val words = words(partialResults)
            if (!isCurrent || words.isEmpty()) return
            failures = 0
            if (words != saying) heard()
            saying = words
            hasWords = true
            synchronized(given) { given.clear() }
            wrote()
            shrugs = 0
            show()
        }

        override fun onSegmentResults(segmentResults: Bundle) {
            if (!isCurrent) return
            failures = 0
            hasWords = true
            shrugs = 0
            val words = words(segmentResults)
            if (words.isNotEmpty()) wrote()
            settle(words.ifEmpty { saying })
        }

        override fun onEndOfSegmentedSession() { if (isCurrent) over() }

        override fun onResults(results: Bundle?) {
            if (!isCurrent) return
            failures = 0
            saying = words(results).ifEmpty { saying }
            if (saying.isNotEmpty()) {
                shrugs = 0
                hasWords = true
                wrote()
            }
            over()
        }

        private fun over() {
            if (way.takesSound && !hasTaken && !hasWords && !isEnding && ++shrugs == TRIES) return deaf()
            settle(saying)
            // What was said while it was ending is still to be heard.
            if (isEnding && (!way.takesSound || isLast && sound.size < SCRAP)) finished()
            else again(if (SystemClock.uptimeMillis() - began < 500) 250 else 0)
        }

        override fun onError(error: Int) {
            if (!isCurrent) return
            settle(saying)
            if (way == Way.Voice) return voiceLost()
            when (error) {
                // A pause.
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> over()
                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> next(onDevice = false)
                else -> if (isEnding) finished() else if (++failures < TRIES) {
                    closeRecognizer()
                    again(failures * 200L)
                } else if (error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT) fail(Deaf.Offline) else next()
            }
        }

        /** Before there is a word, the phone's own recognizer can take over with the same sound. Afterwards only someone who knows what is missing can go on. */
        fun voiceLost() {
            if (hasWords || isEnding) return fail(Deaf.Voice)
            close()
            // It lets go at once, and then nobody else has the sound.
            mine?.join(500)
            synchronized(given) { given.asReversed().forEach(sound::addFirst) }
            next()
        }

        override fun onBeginningOfSpeech() = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    companion object {
        /** How long to wait for the last words before sending them, or before handing them over to be edited. */
        const val BEFORE_SENDING = 3000L
        const val LAST_WORDS = 1000L
        /** Its last words are its best, and take longer. */
        private const val VOICE = 6000L
        /** Nobody is there any more. */
        private const val NOBODY = 2 * 60_000L
        private const val QUIET = 2000L
        private const val TRIES = 3
        private const val SOFT_SPEECH = 0.01f
        /** What a pipe holds while nobody reads it, in bytes, with the piece that is being written. */
        private const val ROOM = 64 * 1024 + TENTH
        /** In tenths of a second. */
        private const val UNHEARD = 40
        private const val BEHIND = 300
        private const val SCRAP = 5
    }
}

/** Two pieces of what was said, with a space between them in a language that has any. */
internal fun join(before: String, after: String): String {
    if (before.isEmpty() || after.isEmpty()) return before + after
    val hasNoSpaces = Character.UnicodeScript.of(before.codePointBefore(before.length)) in withoutSpaces && Character.UnicodeScript.of(after.codePointAt(0)) in withoutSpaces
    return if (hasNoSpaces) before + after else "$before $after"
}

private val withoutSpaces = setOf(Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA, Character.UnicodeScript.THAI)
