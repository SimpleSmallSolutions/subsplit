package com.samas.subsplit.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * End-to-end test on a local rig: E2E_BASE=http://127.0.0.9:8000 (mock of subscriptions and the network list),
 * XRAY_BIN=path to xray. The rig lives in core/src/test/e2e (local VLESS "providers" plus mock geo services).
 */
class EngineE2ETest {
    @Test fun fullRun() {
        val base = System.getProperty("e2e.base").orEmpty()
        val xray = System.getProperty("xray.bin").orEmpty()
        assumeTrue(base.isNotEmpty() && xray.isNotEmpty())
        val dir = Files.createTempDirectory("ss").toFile()
        val cfg = EngineConfig(basePort = 23000, probeTimeoutSec = 5, geoUrls = listOf("http://check.test/json"),
            exitUrls = listOf("http://site.test/cdn-cgi/trace"),
            entryCidrUrl = "$base/ru.txt")
        val sources = listOf(Source("sub1", "$base/sub1"), Source("sub2", "$base/sub2", "Streisand"),
            Source("off", "$base/nope", enabled = false))
        val statics = listOf(StaticEntry("vless://11111111-2222-3333-4444-555555555555@my.example.com:443?security=tls&sni=my.example.com#My server",
            setOf(Group.WORLD, Group.country("GE"))))
        val log = StringBuilder()
        val r = Engine(xray, dir, { log.appendLine(it); println(it) }).run(sources, statics, cfg)
        assertEquals(4, r.checked); assertEquals(3, r.working); assertTrue(r.filesWritten)
        fun names(g: Group) = r.groups.getValue(g).map { it.name }
        assertEquals(listOf("Russia"), names(Group.RU))
        assertEquals(setOf("My server", "Georgia?", "DE via RU"), names(Group.WORLD).toSet())
        assertEquals("My server", names(Group.WORLD).first())
        assertEquals(listOf("My server", "Georgia?"), names(Group.country("GE")))
        assertEquals(listOf("DE via RU"), names(Group.BRIDGE))
        // "DE via RU": sites see DE, checkers see RU (split routing)
        val bridge = r.groups.getValue(Group.BRIDGE).single()
        assertEquals("DE", bridge.country); assertEquals("RU", bridge.checkerCountry); assertTrue(bridge.split)
        assertTrue(r.groups.getValue(Group.country("GE")).none { it.split })
        val world = String(Links.b64d(File(dir, "out/world.txt").readText())).lines()
        assertTrue(world.any { Links.pctDecode(it.substringAfter('#')) == "🇩🇪 DE ⇄RU | DE via RU | sub2" })
        assertEquals(3, world.size)
        assertTrue(world.any { Links.pctDecode(it.substringAfter('#')) == "🇬🇪 GE | Georgia? | sub1" })
        val st = Engine.readStatus(dir)!!
        assertEquals(3, st.working); assertEquals(4, st.all.size)
        assertEquals("RU", st.groups.getValue(Group.BRIDGE).single().checkerCountry)
        dir.deleteRecursively()
    }

    /** Three country fields: RU (home) is skipped, DE and GE get their own lists; stale files are removed. */
    @Test fun countryLists() {
        val base = System.getProperty("e2e.base").orEmpty()
        val xray = System.getProperty("xray.bin").orEmpty()
        assumeTrue(base.isNotEmpty() && xray.isNotEmpty())
        val dir = Files.createTempDirectory("cl").toFile()
        File(dir, "out").mkdirs(); File(dir, "out/kz.txt").writeText("old")
        val cfg = EngineConfig(basePort = 23700, probeTimeoutSec = 5, geoUrls = listOf("http://check.test/json"),
            exitUrls = listOf("http://site.test/cdn-cgi/trace"), entryCidrUrl = "$base/ru.txt",
            subsetCountries = listOf("de", " RU", "GE", "GE"))
        val r = Engine(xray, dir).run(listOf(Source("sub1", "$base/sub1"), Source("sub2", "$base/sub2", "Streisand")), emptyList(), cfg)
        assertEquals(listOf("ru", "world", "de", "ge", "bridge"), r.groups.keys.map { it.key })
        assertEquals(listOf("DE via RU"), r.groups.getValue(Group.country("DE")).map { it.name })
        assertTrue(File(dir, "out/de.txt").exists() && File(dir, "out/ge.txt").exists())
        assertTrue(!File(dir, "out/kz.txt").exists())                     // KZ is no longer in the settings
        assertEquals(listOf("ru", "world", "de", "ge", "bridge"), Engine.readStatus(dir)!!.groups.keys.map { it.key })
        assertEquals("Exit: 🇩🇪 DE", Group.byKey("de")!!.title)
        dir.deleteRecursively()
    }

    /** The inbounds opened for the check let traffic through to the geo services only; the rest is blackholed. */
    @Test fun probeProxyRestricted() {
        val base = System.getProperty("e2e.base").orEmpty()
        val xray = System.getProperty("xray.bin").orEmpty()
        assumeTrue(base.isNotEmpty() && xray.isNotEmpty())
        val ob = Links.parse("vless://11111111-2222-3333-4444-555555555555@127.0.0.2:41000?type=tcp&security=none#ge").outbound
        val cfg = EngineConfig(basePort = 23500, geoUrls = listOf("http://check.test/json"), exitUrls = listOf("http://site.test/cdn-cgi/trace"))
        val f = Files.createTempFile("pc", ".json").toFile().apply { writeText(Engine(xray, Files.createTempDirectory("x").toFile()).probeConfig(listOf(ob), cfg).toString()) }
        val p = ProcessBuilder(xray, "run", "-c", f.path).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        try {
            Thread.sleep(1500)
            fun get(url: String): Int = try {
                val c = java.net.URL(url).openConnection(java.net.Proxy(java.net.Proxy.Type.HTTP, java.net.InetSocketAddress("127.0.0.1", 23500))) as java.net.HttpURLConnection
                c.connectTimeout = 3000; c.readTimeout = 3000; c.responseCode
            } catch (e: Exception) { -1 }
            assertEquals(200, get("http://check.test/json"))
            assertEquals(200, get("http://site.test/cdn-cgi/trace"))
            assertTrue(get("http://evil.test/") != 200)          // an unrelated address does not get through
        } finally { p.destroy(); f.delete() }
    }
}
