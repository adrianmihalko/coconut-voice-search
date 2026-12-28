package dev.homenetwork.localvoice

import kotlin.math.sqrt

/**
 * Notices speech by loudness, compared with the background noise and with the speaker's own
 * voice. Deliberately not a neural detector: that would need tens of MB of native libraries.
 */
class SpeechDetector {
    private var noise = -1f
    private var peak = 0f
    private var loudWindows = 0

    /** True once speech has begun. */
    var started = false
        private set

    /** Takes the next ~32 ms of 16-bit little-endian audio; returns whether someone is speaking. */
    fun accept(pcm: ByteArray, offset: Int, length: Int): Boolean {
        val level = rms(pcm, offset, length)
        noise = when {
            noise < 0 -> minOf(level, MAX_INITIAL_NOISE)
            level < noise -> noise + (level - noise) * 0.3f // drops quickly in every pause
            else -> minOf(level, maxOf(noise, 1f) * 1.01f)  // creeps up under steady noise
        }
        if (!started) {
            loudWindows = if (level > maxOf(MIN_START, noise * 3)) loudWindows + 1 else 0
            if (loudWindows < START_WINDOWS) return false
            started = true
        }
        peak = maxOf(level, peak * 0.995f)
        return level > maxOf(MIN_CONTINUE, noise * 2, peak * 0.18f)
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
        private const val START_WINDOWS = 3
        private const val MAX_INITIAL_NOISE = 300f
        private const val MIN_START = 150f
        private const val MIN_CONTINUE = 100f
    }
}
