package io.github.adrianmihalko.coconutvoicesearch

import kotlin.math.sqrt

/**
 * Notices speech by loudness, compared with the background noise and with the speaker's own
 * voice. Deliberately not a neural detector: that would need tens of MB of native libraries.
 */
class SpeechDetector {
    private var noise = -1f
    private var peak = 0f
    private var loudWindows = 0
    private var heardBytes = 0
    private var voicedBytes = 0
    private var silentBytes = 0

    /** True once speech has begun. */
    var started = false
        private set

    /** Loudness of the last audio passed to [accept]. */
    var level = 0f
        private set

    /** Takes the next ~32 ms of 16-bit little-endian audio; returns true once the speaker is done. */
    fun accept(pcm: ByteArray, offset: Int, length: Int): Boolean {
        level = rms(pcm, offset, length)
        heardBytes += length
        // Android TV switches from its own input to the remote's microphone just after the start,
        // which can click. The audio is still recorded, only not judged.
        if (heardBytes <= SETTLE_BYTES) return false
        noise = when {
            noise < 0 -> minOf(level, MAX_INITIAL_NOISE)
            level < noise -> noise + (level - noise) * 0.3f // drops quickly in every pause
            else -> minOf(level, maxOf(noise, 1f) * 1.01f)  // creeps up under steady noise
        }
        if (!started) {
            loudWindows = if (level > maxOf(MIN_START, noise * 3)) loudWindows + 1 else 0
            if (loudWindows < START_WINDOWS) return false
            started = true
            voicedBytes = (START_WINDOWS - 1) * length
        }
        peak = maxOf(level, peak * 0.995f)
        if (level > maxOf(MIN_CONTINUE, noise * 2, peak * 0.18f)) {
            voicedBytes += length
            silentBytes = 0
            return false
        }
        silentBytes += length
        if (silentBytes < END_SILENCE_BYTES) return false
        if (voicedBytes >= MIN_SPEECH_BYTES) return true
        // Too short for a word: a click or a knock. Keep waiting for speech.
        started = false
        peak = 0f
        loudWindows = 0
        silentBytes = 0
        return false
    }

    private fun rms(pcm: ByteArray, offset: Int, length: Int): Float {
        val count = length / 2
        if (count == 0) return 0f
        var sum = 0L
        var squares = 0L
        for (i in offset until offset + count * 2 step 2) {
            val sample = (pcm[i].toInt() and 0xff) or (pcm[i + 1].toInt() shl 8)
            sum += sample
            squares += sample * sample
        }
        val mean = sum.toDouble() / count // some microphones have a constant offset
        return sqrt(maxOf(0.0, squares.toDouble() / count - mean * mean)).toFloat()
    }

    companion object {
        const val SAMPLE_RATE = 16000
        const val BYTES_PER_SECOND = SAMPLE_RATE * 2
        private const val SETTLE_BYTES = BYTES_PER_SECOND / 2
        private const val END_SILENCE_BYTES = BYTES_PER_SECOND / 10 * 8  // pause that ends the utterance
        private const val MIN_SPEECH_BYTES = BYTES_PER_SECOND / 100 * 16
        private const val START_WINDOWS = 3
        private const val MAX_INITIAL_NOISE = 300f
        private const val MIN_START = 150f
        private const val MIN_CONTINUE = 100f
    }
}
