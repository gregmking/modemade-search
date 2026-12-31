package com.gregmking.modemade.search

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.nio.channels.WritableByteChannel

/** What sound goes through on its way to a recognizer, which may be another app. */
internal class Pipe(val out: ParcelFileDescriptor?, val into: WritableByteChannel)

/** Turns speech into words. The words, and everything that goes wrong, reach the listener on the main thread. */
internal interface Recognizer : AutoCloseable {
    /** Listens to [sound], or to the microphone itself if there is none. */
    fun start(sound: Pipe?, listener: RecognitionListener)
    /** There is no more to hear, but there may be more words to come. */
    fun finish()
}

/** What it takes to hear someone. Tests have ones of their own. */
internal interface Ears {
    val isAllowed: Boolean
    /** Null if this phone has none. The one [onDevice] sends nothing anywhere. */
    fun recognizer(onDevice: Boolean): Recognizer?
    /** Modemade Voice, while it is there and ready. */
    fun voice(): Recognizer?
    /** Already on. Null if it can't be. Both callbacks come on another thread. */
    fun microphone(onSound: (pcm: ByteArray, loudness: Float) -> Unit, onLost: () -> Unit): AutoCloseable?
    fun pipe(): Pipe
    /** Other sound stops until this is closed. */
    fun quiet(): AutoCloseable
}

internal fun hasMicrophone(context: Context) = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

internal class PhoneEars(private val context: Context) : Ears {
    override val isAllowed get() = hasMicrophone(context)

    override fun recognizer(onDevice: Boolean): Recognizer? = try {
        if (onDevice) if (SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) PhoneRecognizer(SpeechRecognizer.createOnDeviceSpeechRecognizer(context)) else null
        else if (SpeechRecognizer.isRecognitionAvailable(context)) PhoneRecognizer(SpeechRecognizer.createSpeechRecognizer(context)) else null
    } catch (_: RuntimeException) {
        // Some phones say they have one and don't.
        null
    }

    override fun voice(): Recognizer? = try {
        context.voiceApp()?.let { PhoneRecognizer(SpeechRecognizer.createSpeechRecognizer(context, it)) }
    } catch (_: RuntimeException) {
        null
    }

    override fun microphone(onSound: (ByteArray, Float) -> Unit, onLost: () -> Unit) = Microphone(onSound, onLost).takeIf { it.start() }

    // A channel, because that one can be interrupted while nobody reads.
    override fun pipe() = ParcelFileDescriptor.createPipe().let { (out, into) -> Pipe(out, ParcelFileDescriptor.AutoCloseOutputStream(into).channel) }

    override fun quiet(): AutoCloseable {
        val audio = context.getSystemService(AudioManager::class.java)
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).build()
        audio.requestAudioFocus(request)
        return AutoCloseable { audio.abandonAudioFocusRequest(request) }
    }
}

private class PhoneRecognizer(private val recognizer: SpeechRecognizer) : Recognizer {
    override fun start(sound: Pipe?, listener: RecognitionListener) {
        recognizer.setRecognitionListener(listener)
        recognizer.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY)
            if (sound == null) return@apply
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, sound.out)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, SAMPLE_RATE)
            // It goes on through every pause, until the sound ends.
            putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
        })
    }

    override fun finish() = recognizer.stopListening()
    override fun close() = recognizer.destroy()
}
