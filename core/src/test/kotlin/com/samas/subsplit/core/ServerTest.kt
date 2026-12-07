package com.samas.subsplit.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.nio.file.Files

class ServerTest {
    private fun get(url: String): Pair<Int, String> {
        val c = URL(url).openConnection(Proxy.NO_PROXY) as HttpURLConnection
        val code = c.responseCode
        val body = (if (code < 400) c.inputStream else c.errorStream).use { it.readBytes().toString(Charsets.UTF_8) }
        return code to body
    }

    @Test fun serves() {
        val dir = Files.createTempDirectory("srv").toFile()
        dir.resolve("world.txt").writeText("d29ybGQ=")
        dir.resolve("secret.json").writeText("{}")
        val s = LocalHttpServer(28181, dir, "0123456789abcdef0123").apply { start() }
        try {
            val t = "http://127.0.0.1:28181/0123456789abcdef0123"
            assertEquals(200 to "d29ybGQ=", get("$t/world.txt"))
            assertEquals(200 to "d29ybGQ=", get("$t/world.txt?x=1"))
            assertEquals(404, get("http://127.0.0.1:28181/world.txt").first)          // nothing without the token
            assertEquals(404, get("http://127.0.0.1:28181/wrongtoken0000000000/world.txt").first)
            assertEquals(404, get("http://127.0.0.1:28181/").first)                   // no directory listing
            assertEquals(404, get("$t/ru.txt").first)                                 // the file does not exist yet
            assertEquals(404, get("$t/secret.json").first)                            // not on the allow-list
            dir.resolve("ge.txt").writeText("YW0=")
            assertEquals(200 to "YW0=", get("$t/ge.txt"))                             // a country list
            assertEquals(404, get("$t/abc.txt").first)
            assertEquals(404, get("$t/../world.txt").first)
        } finally { s.stop(); dir.deleteRecursively() }
    }

    @Test fun protocolFilter() {
        val dir = Files.createTempDirectory("flt").toFile()
        val links = listOf(
            "ss://" + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("aes-256-gcm:pw".toByteArray()) + "@a.example.com:8388#ss1",
            "vless://11111111-2222-3333-4444-555555555555@b.example.com:443?security=tls&sni=b.example.com#v1",
            "hy2://x@c.example.com:443?sni=c.example.com#h1")
        dir.resolve("world.txt").writeText(Links.b64e(links.joinToString("\n").toByteArray()))
        val srv = LocalHttpServer(28182, dir, "0123456789abcdef0123").apply { start() }
        try {
            val log = mutableListOf<String>()
            val r = Engine("/nonexistent/xray", dir.resolve("w"), { log += it }).run(
                listOf(Source("s", "http://127.0.0.1:28182/0123456789abcdef0123/world.txt")), emptyList(),
                EngineConfig(excludeProtocols = setOf("ss", "vless", "hysteria2")))
            assertEquals(0, r.checked)
            assertEquals(true, log.any { "excluded by the protocol filter: 3" in it })
        } finally { srv.stop(); dir.deleteRecursively() }
    }

    @Test fun inlineSource() {
        val dir = Files.createTempDirectory("inl").toFile()
        val payload = Links.b64e(("vless://11111111-2222-3333-4444-555555555555@a.example.com:443?security=reality&pbk=abc&sni=a.example.com&type=tcp#a\n" +
            "vless://11111111-2222-3333-4444-555555555555@b.example.com:443?security=tls&sni=b.example.com&type=xhttp&path=%2F#b\n").toByteArray())
        val log = mutableListOf<String>()
        val r = Engine("/nonexistent/xray", dir, { log += it }).run(
            listOf(Source("pasted", "", content = payload)), emptyList(), EngineConfig(excludeProtocols = setOf("vless")))
        assertEquals(0, r.checked)
        assertEquals(true, log.any { "pasted: links pasted: 2" in it })
        dir.deleteRecursively()
    }

    @Test fun backup() {
        val cfg = org.json.JSONObject().put("sources", org.json.JSONArray().put(org.json.JSONObject().put("url", "https://secret/x")))
        val plain = Backup.pack(cfg, null)
        assertEquals("https://secret/x", Backup.unpack(plain, null).getJSONArray("sources").getJSONObject(0).getString("url"))
        val enc = Backup.pack(cfg, "pässwörd-123")
        assertEquals(false, "secret" in enc)                                          // no plaintext in the file
        assertEquals(true, Backup.isEncrypted(enc))
        assertEquals("https://secret/x", Backup.unpack(enc, "pässwörd-123").getJSONArray("sources").getJSONObject(0).getString("url"))
        assertEquals(true, runCatching { Backup.unpack(enc, "wrong one") }.exceptionOrNull() is Backup.WrongPassword)
        assertEquals(true, runCatching { Backup.unpack(enc, null) }.exceptionOrNull() is Backup.NeedPassword)
        val tampered = org.json.JSONObject(enc).apply { put("data", Links.b64e(Links.b64d(getString("data")).also { it[3] = (it[3] + 1).toByte() })) }.toString()
        assertEquals(true, runCatching { Backup.unpack(tampered, "pässwörd-123") }.exceptionOrNull() is Backup.WrongPassword)
        // the iteration count comes from the file: a huge one must be refused before PBKDF2 runs
        val heavy = org.json.JSONObject(enc).put("iter", 2_000_000_000).toString()
        assertEquals(true, runCatching { Backup.unpack(heavy, "pässwörd-123") }.exceptionOrNull() is IllegalArgumentException)
    }

    /** Batch check: the one "bad" config is found by bisection, the rest pass. */
    @Test fun batchCheck() {
        val xray = System.getProperty("xray.bin").orEmpty()
        org.junit.Assume.assumeTrue(xray.isNotEmpty())
        val u = "11111111-2222-3333-4444-555555555555"
        val links = (1..9).map { "vless://$u@h$it.example.com:443?security=tls&sni=h$it.example.com&type=tcp#ok$it" }.toMutableList()
        links.add(4, "vless://$u@bad.example.com:443?security=none&type=tcp#bad")   // Xray 26 rejects VLESS without encryption
        val dir = Files.createTempDirectory("bc").toFile()
        dir.resolve("p.txt").writeText(links.joinToString("\n"))
        val log = mutableListOf<String>()
        val srv = LocalHttpServer(28183, dir.resolve("o").also { it.mkdirs(); it.resolve("world.txt").writeText(Links.b64e(links.joinToString("\n").toByteArray())) }, "0123456789abcdef0123").apply { start() }
        try {
            val r = Engine(xray, dir.resolve("w"), { log += it }).run(
                listOf(Source("s", "http://127.0.0.1:28183/0123456789abcdef0123/world.txt")), emptyList(),
                EngineConfig(basePort = 24000, probeTimeoutSec = 1, geoUrls = listOf("http://127.0.0.1:1/"), exitUrls = listOf("http://127.0.0.1:1/")))
            assertEquals(9, r.checked)                                                   // 10 − 1 rejected
            assertEquals(1, log.count { "Xray rejected the config" in it && "\"bad\"" in it })
        } finally { srv.stop(); dir.deleteRecursively() }
    }

    @Test fun wifiDebounce() {
        val ev = mutableListOf<String>()
        val d = WifiDebouncer({ ev += "lost" }, { ev += "back" })
        listOf(true, true, false, false, true, false, true).forEach(d::update)
        assertEquals(listOf("lost", "back", "lost", "back"), ev)
        val ev2 = mutableListOf<String>()
        val d2 = WifiDebouncer({ ev2 += "lost" }, { ev2 += "back" })
        listOf(false, false, true).forEach(d2::update)      // started without Wi-Fi: no check is scheduled
        assertEquals(listOf("back"), ev2)
    }
}
