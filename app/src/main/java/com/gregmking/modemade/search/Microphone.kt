package com.gregmking.modemade.search

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlin.concurrent.thread
import kotlin.math.sqrt

/** What the microphone delivers: one channel of 16-bit samples. */
internal const val SAMPLE_RATE = 16_000
/** How much of it comes at a time: a tenth of a second. */
internal const val TENTH = SAMPLE_RATE * 2 / 10

/** Hands on what the microphone hears, a tenth of a second at a time, and keeps none of it. Both callbacks come on a thread of its own. */
internal class Microphone(private val onSound: (pcm: ByteArray, loudness: Float) -> Unit, private val onLost: () -> Unit) : AutoCloseable {
    @Volatile private var isClosed = false

    /** Whether it is on. */
    @SuppressLint("MissingPermission") // Whoever starts it has asked.
    fun start(): Boolean {
        val record = try {
            val least = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(least, TENTH * 10))
        } catch (_: RuntimeException) {
            return false
        }
        try {
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) throw IllegalStateException()
        } catch (_: RuntimeException) {
            record.release()
            return false
        }
        thread(name = "microphone") { read(record) }
        return true
    }

    private fun read(record: AudioRecord) {
        try {
            var count = 0
            while (!isClosed) {
                val pcm = ByteArray(TENTH)
                var filled = 0
                while (filled < TENTH && !isClosed) {
                    val more = record.read(pcm, filled, TENTH - filled)
                    if (more <= 0) return
                    filled += more
                }
                // Android gives silence to whoever has to share the microphone with a call or another app.
                if (++count % 10 == 0 && record.activeRecordingConfiguration?.isClientSilenced == true) return
                if (!isClosed) onSound(pcm, loudness(pcm))
            }
        } catch (_: RuntimeException) {
            // A headset that is taken off can end it.
        } finally {
            record.release()
            if (!isClosed) onLost()
        }
    }

    override fun close() { isClosed = true }
}

/** From 0 to 1, around the average: some microphones have a constant offset, and that is no sound. */
internal fun loudness(pcm: ByteArray): Float {
    val samples = pcm.size / 2
    if (samples == 0) return 0f
    var sum = 0.0
    var squares = 0.0
    for (i in 0 until samples) {
        val sample = ((pcm[2 * i + 1].toInt() shl 8) or (pcm[2 * i].toInt() and 0xff)).toDouble()
        sum += sample
        squares += sample * sample
    }
    val mean = sum / samples
    return (sqrt((squares / samples - mean * mean).coerceAtLeast(0.0)) / Short.MAX_VALUE).toFloat()
}
