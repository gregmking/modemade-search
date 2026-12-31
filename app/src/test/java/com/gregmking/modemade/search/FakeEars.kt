package com.gregmking.modemade.search

import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.SpeechRecognizer
import java.io.ByteArrayOutputStream
import java.nio.channels.Channels
import kotlin.concurrent.thread

/** A phone that hears what a test says. */
internal class FakeEars : Ears {
    override var isAllowed = true
    var isBusy = false
    /** Which recognizers there are, by whether they are on the device. */
    var kinds = setOf(true, false)
    /** Whether Modemade Voice is there. */
    var hasVoice = false
    /** Whether they listen to the sound they are given. */
    var takesSound = true
    /** All that was started, the latest last. */
    val started = mutableListOf<Started>()
    val last get() = started.last()
    var isQuiet = false
    var microphones = 0
    private var onSound: ((ByteArray, Float) -> Unit)? = null
    private var onLost: () -> Unit = {}
    val isOn get() = onSound != null

    private var source: java.nio.channels.Pipe.SourceChannel? = null
    /** A real one: Robolectric's is a file, which is never full. */
    override fun pipe() = java.nio.channels.Pipe.open().let {
        source = it.source()
        Pipe(null, it.sink())
    }

    inner class Started(val onDevice: Boolean?, val sound: Pipe?, private val listener: RecognitionListener) {
        val heard = ByteArrayOutputStream()
        @Volatile var isDone = false
        var isFinished = false
        init {
            val source = source
            if (sound != null && takesSound) thread {
                Channels.newInputStream(source!!).use { it.copyTo(heard) }
                isDone = true
            }
        }
        private fun words(text: String) = Bundle().apply { putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text)) }
        fun ready() = listener.onReadyForSpeech(null)
        fun partly(text: String) = listener.onPartialResults(words(text))
        fun segment(text: String) = listener.onSegmentResults(words(text))
        fun segmentsEnd() = listener.onEndOfSegmentedSession()
        fun result(text: String) = listener.onResults(words(text))
        fun error(code: Int) = listener.onError(code)
    }

    override fun recognizer(onDevice: Boolean) = if (onDevice in kinds) made(onDevice) else null
    /** Neither on the device nor the standard one. */
    override fun voice() = if (hasVoice) made(null) else null
    private fun made(onDevice: Boolean?) = object : Recognizer {
        private var mine: Started? = null
        override fun start(sound: Pipe?, listener: RecognitionListener) { mine = Started(onDevice, sound, listener).also { started += it } }
        override fun finish() { mine?.isFinished = true }
        override fun close() = Unit
    }

    override fun microphone(onSound: (ByteArray, Float) -> Unit, onLost: () -> Unit): AutoCloseable? {
        if (isBusy) return null
        microphones++
        this.onSound = onSound
        this.onLost = onLost
        return AutoCloseable { this.onSound = null }
    }

    fun sound(loudness: Float = 0.1f, fill: Byte = 0) { onSound?.invoke(ByteArray(TENTH) { fill }, loudness) }
    fun lose() {
        onSound = null
        onLost()
    }

    override fun quiet(): AutoCloseable {
        isQuiet = true
        return AutoCloseable { isQuiet = false }
    }
}
