package com.samas.subsplit.core

import com.sun.net.httpserver.HttpServer
import org.junit.Assert.*
import org.junit.Test
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.zip.GZIPOutputStream
import java.io.ByteArrayOutputStream

class HwidTest {
    @Test fun disabledAndValidation() {
        assertTrue(Source("s", "", hwid = "retained").requestHeaders().isEmpty())
        assertTrue(Source("s", "", sendHwid = true).requestHeaders().isEmpty())
        try {
            Source("s", "", sendHwid = true, hwid = "bad\r\nheader").requestHeaders()
            fail("Header injection must be rejected")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun sendsHeadersAndDecodesGzip() {
        val s = Source("s", "", "INCY/1.0.0/android Dalvik/2.1.0", sendHwid = true, hwid = "test-device-id")
        val headers = s.requestHeaders(mapOf("x-ver-os" to "14", "x-device-model" to "test"))
        val payload = "[{\"remarks\":\"Test\",\"outbounds\":[{\"protocol\":\"vless\",\"settings\":{\"vnext\":[{\"address\":\"example.org\",\"port\":443,\"users\":[{\"id\":\"00000000-0000-0000-0000-000000000001\",\"encryption\":\"none\"}]}]},\"streamSettings\":{\"network\":\"tcp\",\"security\":\"none\"}}]}]"
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val observed = java.util.concurrent.atomic.AtomicReference<Map<String, String>>()
        server.createContext("/") { ex ->
            observed.set(headers.keys.associateWith { ex.requestHeaders.getFirst(it) ?: "" })
            val buf = ByteArrayOutputStream()
            GZIPOutputStream(buf).use { it.write(payload.toByteArray()) }
            val bytes = buf.toByteArray()
            ex.responseHeaders.add("Content-Encoding", "gzip")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
        val dir = Files.createTempDirectory("hwid-test").toFile()
        try {
            val text = Engine("", dir).fetch("http://127.0.0.1:${server.address.port}/", s.userAgent, 5, headers)
            assertEquals(payload, text)
            assertEquals(headers, observed.get())
            assertEquals("INCY", headers["x-client"])
            assertEquals("1.0.0", headers["x-app-version"])
            assertEquals("test-device-id", headers["X-Device-ID"])
            assertEquals(1, Links.fromPayload(text).size)
        } finally { server.stop(0); dir.deleteRecursively() }
    }
}
