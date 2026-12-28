package dev.homenetwork.localvoice

import android.content.Context
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * Hungarian speech recognition by ElevenLabs Scribe v3, with the API key the user enters on the
 * setup screen. The only code that uses the network, and only after a mic button press.
 */
object RemoteEngine {
    private const val ENDPOINT = "https://api.elevenlabs.io/v1/speech-to-text"
    private const val CONNECT_TIMEOUT_MS = 4_000
    private const val READ_TIMEOUT_MS = 10_000
    private const val PREF_KEY = "remote_api_key"

    /** Carries a message that is fit to show on screen. */
    class RemoteException(message: String, cause: Throwable? = null) : IOException(message, cause)

    private fun prefs(context: Context) =
        context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** The saved API key, or an empty string. */
    fun key(context: Context) = prefs(context).getString(PREF_KEY, null).orEmpty()

    fun hasKey(context: Context) = key(context).isNotEmpty()

    fun saveKey(context: Context, key: String) =
        prefs(context).edit().putString(PREF_KEY, key).apply()

    fun removeKey(context: Context) =
        prefs(context).edit().remove(PREF_KEY).apply()

    /**
     * Sends the first [size] bytes of [pcm] (16-bit little-endian mono, 16 kHz) and blocks until the
     * text arrives. Throws [RemoteException] if it can't be had.
     */
    fun transcribe(context: Context, pcm: ByteArray, size: Int): String {
        val key = key(context)
        val boundary = "local-voice-${UUID.randomUUID()}"
        val head = head(boundary)
        val tail = "\r\n--$boundary--\r\n".toByteArray()
        val connection = URL(ENDPOINT).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.instanceFollowRedirects = false // never pass the key on to another address
            connection.doOutput = true
            connection.setRequestProperty("xi-api-key", key)
            connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            connection.setFixedLengthStreamingMode(head.size + size + tail.size)
            connection.outputStream.use {
                it.write(head)
                it.write(pcm, 0, size)
                it.write(tail)
            }
            val status = connection.responseCode
            if (status != HttpURLConnection.HTTP_OK) {
                throw RemoteException(
                    when (status) {
                        401, 403 -> "ElevenLabs refused the API key or its quota is used up"
                        402, 429 -> "ElevenLabs limit reached"
                        else -> "ElevenLabs error $status"
                    }
                )
            }
            val json = connection.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            return JSONObject(json).getString("text")
        } catch (e: RemoteException) {
            throw e
        } catch (e: Exception) {
            throw RemoteException("Can't reach ElevenLabs", e)
        } finally {
            connection.disconnect()
        }
    }

    /** Everything in the multipart body that comes before the audio. */
    private fun head(boundary: String): ByteArray {
        val fields = listOf(
            "model_id" to "scribe_v3",
            "language_code" to "hu",
            "secondary_language_codes" to "en", // English titles inside Hungarian speech
            "file_format" to "pcm_s16le_16",
            "tag_audio_events" to "false",
            "no_verbatim" to "true",
        )
        val head = buildString {
            for ((name, value) in fields) {
                append("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n")
            }
            append("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"speech.pcm\"\r\n")
            append("Content-Type: application/octet-stream\r\n\r\n")
        }
        return head.toByteArray()
    }
}
