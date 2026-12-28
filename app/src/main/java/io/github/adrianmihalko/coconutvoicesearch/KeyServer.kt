package io.github.adrianmihalko.coconutvoicesearch

import android.content.Context
import java.io.InputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import kotlin.concurrent.thread

/**
 * A one-page website for typing the API key on a phone in the same network. Runs only while the
 * setup screen is open, and can only set the key, never show it. Callbacks arrive on background
 * threads.
 */
class KeyServer(
    private val context: Context,
    private val onAddress: (String?) -> Unit,
    private val onKey: (String) -> Unit,
) {
    @Volatile private var stopped = false
    private var socket: ServerSocket? = null

    fun start() {
        thread(name = "coconut-key-server") {
            runCatching {
                val server = runCatching { ServerSocket(PORT) }.getOrElse { ServerSocket(0) } // 0: any free one
                synchronized(this) {
                    socket = server
                    if (stopped) server.close()
                }
                onAddress(localAddress()?.let { "http://$it:${server.localPort}" })
                while (!stopped) {
                    val client = server.accept()
                    thread { runCatching { client.use(::answer) } }
                }
            }.onFailure { if (!stopped) onAddress(null) }
        }
    }

    fun stop() = synchronized(this) {
        stopped = true
        runCatching { socket?.close() }
        Unit
    }

    private fun answer(client: Socket) {
        client.soTimeout = 5_000
        val input = client.getInputStream().buffered()
        val request = readLine(input).split(' ')
        var length = 0
        while (true) {
            val header = readLine(input)
            if (header.isEmpty()) break
            if (header.startsWith("Content-Length:", ignoreCase = true)) {
                length = header.substringAfter(':').trim().toIntOrNull() ?: 0
            }
        }
        val (status, body) = when {
            request[0] != "POST" -> "200 OK" to form()
            else -> {
                val sent = String(ByteArray(length.coerceIn(0, MAX_BODY)) { input.read().toByte() })
                val key = URLDecoder.decode(sent.substringAfter("key=", ""), "UTF-8").trim()
                if (RemoteEngine.isValidKey(key)) {
                    onKey(key)
                    "200 OK" to "<h2>✓ ${text(R.string.page_done)}</h2><p>${text(R.string.page_done_text)}"
                } else {
                    "400 Bad Request" to "<p>${text(R.string.page_bad_key)}${form()}"
                }
            }
        }
        val page = (HEAD + body).toByteArray()
        client.getOutputStream().apply {
            write(
                ("HTTP/1.1 $status\r\nContent-Type: text/html; charset=utf-8\r\n" +
                    "Content-Length: ${page.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray()
            )
            write(page)
            flush()
        }
    }

    private fun form() = "<h2>${text(R.string.key_title)}</h2><p>${text(R.string.key_free)}<form method=post>" +
        "<input name=key autofocus autocomplete=off autocapitalize=off placeholder=sk_...>" +
        "<button>${text(R.string.page_send)}</button></form>" +
        "<p><a href='https://elevenlabs.io/app/settings/api-keys' target=_blank>${text(R.string.page_get_key)}</a>"

    private fun text(id: Int) = context.getString(id)

    private fun readLine(input: InputStream): String {
        val line = StringBuilder()
        while (true) {
            val c = input.read()
            if (c < 0 || c == '\n'.code) return line.toString().trimEnd('\r')
            check(line.length < MAX_LINE)
            line.append(c.toChar())
        }
    }

    /** This device's address in the home network; wired or Wi-Fi rather than a VPN. */
    private fun localAddress() = NetworkInterface.getNetworkInterfaces().toList()
        .filter { it.isUp && !it.isLoopback }
        .sortedBy { if (it.name.startsWith("eth") || it.name.startsWith("wlan")) 0 else 1 }
        .flatMap { it.inetAddresses.toList() }
        .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
        ?.hostAddress

    private companion object {
        const val PORT = 8080
        const val MAX_LINE = 8192
        const val MAX_BODY = 1024
        const val HEAD = "<!DOCTYPE html><meta name=viewport content='width=device-width'><title>Coconut Voice Search</title>" +
            "<style>body{font:18px sans-serif;max-width:30em;margin:2em auto;padding:0 1em}" +
            "input,button{font:inherit;width:100%;box-sizing:border-box;padding:.7em;margin:.4em 0}</style>"
    }
}
