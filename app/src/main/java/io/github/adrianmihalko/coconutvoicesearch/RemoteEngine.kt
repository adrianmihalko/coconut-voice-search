package io.github.adrianmihalko.coconutvoicesearch

import android.content.Context
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * Speech recognition by ElevenLabs Scribe v3, with the API key the user enters on the
 * setup screen. Nothing is recorded or sent until the mic button is pressed.
 */
object RemoteEngine {
    private const val ENDPOINT = "https://api.elevenlabs.io/v1/speech-to-text"
    private const val ACCOUNT = "https://api.elevenlabs.io/v1/user/subscription"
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

    /** Whether [key] can be sent as a header; the usual cause if not is a stray character. */
    fun isValidKey(key: String) = key.isNotEmpty() && key.all { it in '!'..'~' }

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
        val boundary = "coconut-${UUID.randomUUID()}"
        val head = head(boundary, SpeechLanguage.current(context), SpeechLanguage.others(context))
        val tail = "\r\n--$boundary--\r\n".toByteArray()
        val connection = open(ENDPOINT, key)
        try {
            connection.requestMethod = "POST"
            connection.doOutput = true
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
                        401, 403 -> context.getString(R.string.error_refused)
                        402, 429 -> context.getString(R.string.error_limit)
                        else -> context.getString(R.string.error_status, status)
                    }
                )
            }
            val json = connection.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            return JSONObject(json).getString("text")
        } catch (e: RemoteException) {
            throw e
        } catch (e: Exception) {
            throw RemoteException(context.getString(R.string.error_offline), e)
        } finally {
            connection.disconnect()
        }
    }

    class Credits(val left: Long, val limit: Long, val renewsAt: Long?)

    /** Blocks until the account's credits arrive. Throws [RemoteException] if they can't be had. */
    fun credits(context: Context, key: String): Credits {
        val connection = open(ACCOUNT, key)
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                val error = connection.errorStream?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
                throw RemoteException(
                    when {
                        // A key limited to speech-to-text works, but may not look at the account.
                        "missing_permissions" in error -> context.getString(R.string.credits_hidden)
                        connection.responseCode == 401 -> context.getString(R.string.key_refused)
                        else -> context.getString(R.string.error_status, connection.responseCode)
                    }
                )
            }
            val json = JSONObject(connection.inputStream.use { it.readBytes().toString(Charsets.UTF_8) })
            val limit = json.getLong("character_limit")
            val renews = json.optLong("next_character_count_reset_unix")
            return Credits(
                left = maxOf(0, limit - json.getLong("character_count")),
                limit = limit,
                renewsAt = if (renews > 0) renews * 1000 else null,
            )
        } catch (e: RemoteException) {
            throw e
        } catch (e: Exception) {
            throw RemoteException(context.getString(R.string.error_offline), e)
        } finally {
            connection.disconnect()
        }
    }

    private fun open(url: String, key: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = CONNECT_TIMEOUT_MS
        readTimeout = READ_TIMEOUT_MS
        instanceFollowRedirects = false // never pass the key on to another address
        setRequestProperty("xi-api-key", key)
    }

    /** Everything in the multipart body that comes before the audio. */
    private fun head(boundary: String, language: String, others: List<String>): ByteArray {
        val fields = buildList {
            add("model_id" to "scribe_v3")
            // ElevenLabs takes the other languages only together with a main one.
            if (language != SpeechLanguage.AUTOMATIC) {
                add("language_code" to language)
                for (other in others) add("secondary_language_codes" to other)
            }
            add("file_format" to "pcm_s16le_16")
            add("tag_audio_events" to "false")
            add("no_verbatim" to "true")
        }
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
