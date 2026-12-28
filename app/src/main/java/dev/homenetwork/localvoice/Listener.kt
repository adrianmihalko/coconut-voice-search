package dev.homenetwork.localvoice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import android.speech.SpeechRecognizer
import android.util.Log

/**
 * Records one utterance and has it transcribed by [RemoteEngine].
 *
 * Recording starts immediately, so the remote's mic light comes on at once; an on-device
 * voice-activity detector ends it once the speaker stops, then the whole utterance is sent.
 * Callbacks arrive on the recording thread.
 *
 * [audioContext] is the context the recording is attributed to. A RecognitionService passes
 * a context chained to the calling app, so the mic is opened on that (foreground) app's behalf.
 * [onError] gets a message to show and a SpeechRecognizer.ERROR_* code.
 */
class Listener(
    private val context: Context,
    private val audioContext: Context = context,
    private val onReady: () -> Unit,
    private val onFinal: (String) -> Unit,
    private val onError: (String, Int) -> Unit,
) {
    @Volatile private var running = false
    @Volatile private var cancelled = false
    @Volatile private var stoppedByUser = false

    /** True from [start] until the recording has ended (before it is transcribed). */
    val isRecording: Boolean get() = running

    fun start() {
        running = true
        Thread(::run, "local-voice-listener").start()
    }

    /** Stop listening and deliver whatever was heard. */
    fun finish() {
        stoppedByUser = true
        running = false
    }

    /** Stop listening and deliver nothing. */
    fun cancel() {
        cancelled = true
        running = false
    }

    @SuppressLint("MissingPermission")
    private fun run() {
        if (!RemoteEngine.hasKey(context)) {
            running = false
            onError("Open Local Voice and enter your ElevenLabs API key", SpeechRecognizer.ERROR_CLIENT)
            return
        }
        val audio = record() ?: return
        if (cancelled) return
        if (audio.size == 0) {
            onFinal("")
            return
        }
        val start = SystemClock.elapsedRealtime()
        val text = try {
            RemoteEngine.transcribe(context, audio.data, audio.size)
        } catch (e: RemoteEngine.RemoteException) {
            Log.w(TAG, "recognition failed", e)
            if (!cancelled) onError(e.message.orEmpty(), SpeechRecognizer.ERROR_NETWORK)
            return
        }
        Log.i(TAG, "audio ${audio.size * 1000L / BYTES_PER_SECOND}ms, online ${SystemClock.elapsedRealtime() - start}ms")
        if (!cancelled) onFinal(clean(text))
    }

    /**
     * Records until the speaker stops. Returns the speech (with a little lead-in), an empty recording
     * if nothing was said, or null if the microphone could not be opened.
     */
    @SuppressLint("MissingPermission")
    private fun record(): Recording? {
        val rate = SpeechDetector.SAMPLE_RATE
        val minBuffer = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        // VOICE_RECOGNITION (not MIC) is what makes Android TV switch the remote's microphone on.
        val audio = AudioRecord.Builder().apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setContext(audioContext)
            setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build()
            )
            setBufferSizeInBytes(maxOf(minBuffer, rate / 5 * 2))
        }.build()
        if (audio.state != AudioRecord.STATE_INITIALIZED) {
            audio.release()
            running = false
            if (!cancelled) onError("Microphone unavailable", SpeechRecognizer.ERROR_AUDIO)
            return null
        }

        val detector = SpeechDetector()
        val recording = Recording()
        val started = SystemClock.elapsedRealtime()
        var silentBytes = 0
        var from = 0
        try {
            audio.startRecording()
            onReady()
            while (running) {
                recording.reserve(WINDOW_BYTES)
                val n = audio.read(recording.data, recording.size, WINDOW_BYTES)
                if (n <= 0) continue
                val speaking = detector.accept(recording.data, recording.size, n)
                recording.size += n
                val elapsed = SystemClock.elapsedRealtime() - started
                if (!detector.started) {
                    // Send only a short lead-in, enough not to clip the first word.
                    from = maxOf(0, recording.size - LEAD_IN_BYTES)
                    if (elapsed > NO_SPEECH_TIMEOUT_MS) break
                } else if (speaking) {
                    silentBytes = 0
                } else {
                    silentBytes += n
                    if (silentBytes >= END_SILENCE_BYTES) break
                }
                if (elapsed > MAX_LISTEN_MS) break
            }
        } finally {
            running = false
            runCatching { audio.stop() }
            audio.release()
        }
        when {
            detector.started -> recording.dropFirst(from)
            // The user says they spoke: trust that over the detector and send everything.
            stoppedByUser && recording.size >= MIN_MANUAL_BYTES -> Unit
            else -> recording.size = 0
        }
        return recording
    }

    // Scribe writes sentences ("Law and order svu."); a search box wants just the words.
    private fun clean(text: String) = text.trim().trimEnd('.', ',', '!', '?', ';', ':')

    /** One growable buffer of 16-bit audio, filled by the microphone and sent as it is. */
    private class Recording {
        var data = ByteArray(BYTES_PER_SECOND * 2)
            private set
        var size = 0

        fun reserve(extra: Int) {
            if (size + extra > data.size) data = data.copyOf(data.size + BYTES_PER_SECOND * 2)
        }

        fun dropFirst(bytes: Int) {
            data.copyInto(data, 0, bytes, size)
            size -= bytes
        }
    }

    companion object {
        private const val TAG = "LocalVoice"
        private const val BYTES_PER_SECOND = SpeechDetector.SAMPLE_RATE * 2
        private const val WINDOW_BYTES = 1024                              // 32 ms
        private const val END_SILENCE_BYTES = BYTES_PER_SECOND / 10 * 7    // pause that ends the utterance
        private const val LEAD_IN_BYTES = BYTES_PER_SECOND / 2
        private const val MIN_MANUAL_BYTES = BYTES_PER_SECOND / 2
        private const val NO_SPEECH_TIMEOUT_MS = 6000L
        private const val MAX_LISTEN_MS = 12_000L
    }
}
