package com.samas.subsplit.core

import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * A minimal HTTP server bound to 127.0.0.1 only: serves /<token>/{ru,world,ge,bridge}.txt from [dir].
 * Loopback on Android is reachable by any app, so nothing is served without the secret [token]
 * in the path (otherwise any app could take the server keys).
 */
class LocalHttpServer(val port: Int, private val dir: File, private val token: String) {
    private var ss: ServerSocket? = null
    private val allowed = Regex("(([a-z]{2}|world|bridge)(-r)?|routed)\\.txt")        // ru.txt, world.txt, ge.txt, routed.txt …
    private val pool = Executors.newFixedThreadPool(4)       // keeps the number of threads bounded
    private val tokenBytes = token.toByteArray()

    init { require(token.length >= 16) { "token is too short" } }

    fun start() {
        val s = ServerSocket(port, 16, InetAddress.getByName("127.0.0.1"))
        ss = s
        thread(isDaemon = true, name = "subsplit-http") {
            while (!s.isClosed) {
                val c = try { s.accept() } catch (e: SocketException) { break }
                try { pool.execute { runCatching { handle(c) } } } catch (e: Exception) { runCatching { c.close() } }
            }
        }
    }

    fun stop() {
        runCatching { ss?.close() }; ss = null
        pool.shutdownNow(); pool.awaitTermination(1, TimeUnit.SECONDS)
    }

    /** Request line with a length limit (protection against an endless line). */
    private fun readLine(inp: java.io.InputStream, max: Int = 4096): String? {
        val sb = StringBuilder()
        while (true) {
            val b = inp.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) return sb.toString().trimEnd('\r')
            if (sb.length >= max) return null
            sb.append(b.toChar())
        }
    }

    private fun handle(c: Socket) = c.use { sock ->
        sock.soTimeout = 5000
        val inp = sock.getInputStream()
        val reqLine = readLine(inp) ?: return
        var headers = 0
        while (true) {                                            // the headers are not needed, but they are read to the end
            val h = readLine(inp) ?: return
            if (h.isEmpty()) break
            if (++headers > 64) return
        }
        val parts = reqLine.split(' ')
        val method = parts.getOrNull(0).orEmpty()
        val path = parts.getOrNull(1).orEmpty().substringBefore('?').trimStart('/')
        val tok = path.substringBefore('/', "")
        val name = path.substringAfter('/', "")
        val authorized = MessageDigest.isEqual(tok.toByteArray(), tokenBytes)   // constant-time comparison
        val (code, body) = when {
            method != "GET" && method != "HEAD" -> 405 to "method not allowed\n".toByteArray()
            !authorized -> 404 to "not found\n".toByteArray()
            allowed.matches(name) && File(dir, name).exists() -> 200 to File(dir, name).readBytes()
            else -> 404 to "not found\n".toByteArray()
        }
        val status = mapOf(200 to "OK", 404 to "Not Found", 405 to "Method Not Allowed")[code]
        val head = "HTTP/1.1 $code $status\r\nContent-Type: text/plain; charset=utf-8\r\n" +
            "Content-Length: ${body.size}\r\nCache-Control: no-store\r\nprofile-update-interval: 24\r\nConnection: close\r\n\r\n"
        val out = sock.getOutputStream()
        out.write(head.toByteArray(Charsets.ISO_8859_1))
        if (method == "GET") out.write(body)
        out.flush()
    }
}

/**
 * The "Wi-Fi lost / back" logic: the first event and repeats are ignored,
 * a Wi-Fi → non-Wi-Fi transition calls [onLost], the reverse calls [onBack].
 */
class WifiDebouncer(private val onLost: () -> Unit, private val onBack: () -> Unit) {
    private var was: Boolean? = null

    @Synchronized
    fun update(isWifi: Boolean) {
        val prev = was
        was = isWifi
        if (prev == null || prev == isWifi) return
        if (isWifi) onBack() else onLost()
    }
}
