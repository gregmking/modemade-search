package com.gregmking.modemade.search

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.view.textclassifier.TextClassificationManager
import android.view.textclassifier.TextLanguage
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Hears how reading goes, on any thread. */
internal interface Hearer {
    fun onWord()
    /** All of it was read, or something else has the sound now. */
    fun onEnd()
    fun onFailed()
}

/** Something that can read aloud. Tests have one of their own. */
internal fun interface Reader {
    /** Reads one [piece] after another, until that is closed. */
    fun read(pieces: List<String>, language: Locale?, hearer: Hearer): AutoCloseable
}

/** Reads one answer aloud, once someone asks for it. Main thread only. */
@Stable
internal class Speaking(private val scope: CoroutineScope, private val reader: Reader, private val languageOf: (String) -> Locale?) {
    /** Whose answer is being read. */
    var turn by mutableStateOf<Turn?>(null)
        private set
    var hasFailed by mutableStateOf(false)
        private set
    private val main = Handler(Looper.getMainLooper())
    private var job: Job? = null
    private var voice: AutoCloseable? = null
    private var lastWord = 0L
    /** Who is heard now. One that was stopped may still have something to say. */
    private var current: Hearer? = null

    /** Rises with each word and falls again, from 0 to 1. A phone doesn't say how loud its voice is. */
    val level: Float get() = if (lastWord == 0L) 0f else (1f - (SystemClock.uptimeMillis() - lastWord) / FALL).coerceIn(0.15f, 1f) * 0.8f

    fun start(turn: Turn) {
        stop()
        hasFailed = false
        val pieces = (turn.first.blocks + turn.closer?.blocks.orEmpty()).aloud()
        if (pieces.isEmpty()) return
        this.turn = turn
        job = scope.launch {
            val language = withContext(Dispatchers.Default) { languageOf(pieces.joinToString(" ").take(SAMPLE)) }
            lateinit var hearer: Hearer
            fun now(run: () -> Unit) { main.post { if (current === hearer) run() } }
            hearer = object : Hearer {
                override fun onWord() = now { lastWord = SystemClock.uptimeMillis() }
                override fun onEnd() = now(::stop)
                override fun onFailed() = now { stop(); hasFailed = true }
            }
            current = hearer
            voice = reader.read(pieces, language, hearer)
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        current = null
        voice?.close()
        voice = null
        lastWord = 0
        turn = null
    }

    /** It has been said. */
    fun forgetTrouble() { hasFailed = false }

    private companion object {
        const val FALL = 450f
        /** Enough to tell a language by. */
        const val SAMPLE = 500
    }
}

/** The voice that is chosen in Android's settings. It gets the answer from Search and nothing else. */
internal class PhoneReader(private val context: Context) : Reader {
    override fun read(pieces: List<String>, language: Locale?, hearer: Hearer): AutoCloseable = Reading(pieces, language, hearer)

    private inner class Reading(private val pieces: List<String>, private val language: Locale?, private val hearer: Hearer) : UtteranceProgressListener(), AutoCloseable {
        private val sound = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        private val audio = context.getSystemService(AudioManager::class.java)
        // Other sound waits, and a call or whatever else is started ends it. A notification doesn't.
        private val quiet = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(sound)
            .setOnAudioFocusChangeListener { if (it == AudioManager.AUDIOFOCUS_LOSS || it == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) hearer.onEnd() }.build()
        private val main = Handler(Looper.getMainLooper())
        private var isClosed = false
        // Where the engine can't even be reached, it answers before there is a speech to use.
        private val speech: TextToSpeech = TextToSpeech(context) { status -> main.post { if (!isClosed) if (status == TextToSpeech.SUCCESS) begin() else hearer.onFailed() } }

        private fun begin() {
            if (audio.requestAudioFocus(quiet) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return hearer.onFailed()
            speech.setAudioAttributes(sound)
            speech.setOnUtteranceProgressListener(this)
            choose()
            for ((i, piece) in pieces.withIndex()) if (speech.speak(piece, TextToSpeech.QUEUE_ADD, null, "$i") != TextToSpeech.SUCCESS) return hearer.onFailed()
        }

        /** The voice someone chose, unless the answer is in another language, or that voice would send the answer away. */
        private fun choose() {
            val chosen: Voice? = speech.voice
            if (language != null && chosen?.locale?.language != language.language && speech.isLanguageAvailable(language) >= TextToSpeech.LANG_AVAILABLE) speech.language = language
            val now: Voice = speech.voice ?: return
            if (now.isNetworkConnectionRequired) speech.voices.orEmpty()
                .filter { !it.isNetworkConnectionRequired && it.locale.language == now.locale.language && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() }
                .maxWithOrNull(compareBy({ it.locale == now.locale }, { it.quality }))?.let { speech.voice = it }
        }

        override fun onStart(utteranceId: String) = hearer.onWord()
        override fun onRangeStart(utteranceId: String, start: Int, end: Int, frame: Int) = hearer.onWord()
        override fun onDone(utteranceId: String) { if (utteranceId == "${pieces.lastIndex}") hearer.onEnd() }
        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String) = hearer.onFailed()
        override fun onError(utteranceId: String, errorCode: Int) = hearer.onFailed()

        override fun close() {
            isClosed = true
            speech.stop()
            speech.shutdown()
            audio.abandonAudioFocusRequest(quiet)
        }
    }
}

/** What language it is in, worked out on the phone. Null if that isn't clear. Slow. */
internal fun Context.languageOf(text: String): Locale? {
    val found = getSystemService(TextClassificationManager::class.java).textClassifier.detectLanguage(TextLanguage.Request.Builder(text).build())
    if (found.localeHypothesisCount == 0) return null
    val best = found.getLocale(0)
    return if (found.getConfidenceScore(best) < 0.7f) null else best.toLocale()
}
