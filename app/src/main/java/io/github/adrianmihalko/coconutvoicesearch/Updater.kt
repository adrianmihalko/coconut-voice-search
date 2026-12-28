package io.github.adrianmihalko.coconutvoicesearch

import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Finds and downloads newer versions on GitHub, only when the user asks for it. Android itself
 * refuses an update that isn't signed with the same key as this app.
 */
object Updater {
    private const val LATEST = "https://api.github.com/repos/adrianmihalko/coconut-voice-search/releases/latest"
    private const val APK = "https://github.com/adrianmihalko/coconut-voice-search/releases/download/%s/coconut-voice-search-app.apk"
    private const val TIMEOUT_MS = 15_000

    /** The newest release if it is newer than version [current], otherwise null. Blocks; throws [IOException]. */
    fun newerThan(current: String): String? {
        val tag = open(LATEST) { JSONObject(it.readBytes().toString(Charsets.UTF_8)).getString("tag_name") }
        return tag.takeIf { isNewer(it, current) }
    }

    /** Gives [use] the APK of release [tag]. Blocks; throws [IOException]. */
    fun download(tag: String, use: (InputStream) -> Unit) = open(APK.format(tag), use)

    /** Compares versions like "v0.10.0" and "0.9.1" number by number. */
    fun isNewer(candidate: String, current: String): Boolean {
        val a = numbers(candidate)
        val b = numbers(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val difference = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
            if (difference != 0) return difference > 0
        }
        return false
    }

    private fun numbers(version: String) = version.removePrefix("v").split('.').map { it.toIntOrNull() ?: 0 }

    private fun <T> open(url: String, use: (InputStream) -> T): T {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP ${connection.responseCode}")
            return connection.inputStream.use(use)
        } finally {
            connection.disconnect()
        }
    }
}
