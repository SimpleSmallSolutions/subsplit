package com.samas.subsplit.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class RoutingTest {
    private val u = "11111111-2222-3333-4444-555555555555"
    private fun link(host: String, name: String) =
        "vless://$u@$host:443?type=tcp&security=reality&sni=www.microsoft.com&fp=chrome&pbk=VXIZBTgg-fD7X7WlVvj8Ow7ZF7NsEHIC0v8vY0UQpT8&sid=ca7c269c45e6050b&flow=xtls-rprx-vision#$name"

    private val userRules: String = javaClass.getResource("/v2rayng-rules.json")!!.readText()

    private fun rulesOf(c: JSONObject): List<JSONObject> = c.getJSONObject("routing").getJSONArray("rules").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
    private fun tags(c: JSONObject): List<String> = c.getJSONArray("outbounds").let { a -> (0 until a.length()).map { a.getJSONObject(it).optString("tag") } }

    @Test fun codecRoundTrip() {
        val items = Rules.parseV2rayNg(userRules)
        assertEquals(14, items.size)
        val back = Rules.parseV2rayNg(Rules.toV2rayNg(items))
        assertEquals(items, back)
        // fields as in v2rayNG
        val ge = items.first { it.remarks == "ge" }
        assertEquals("ge", ge.outboundTag); assertTrue(ge.process.contains("com.example.wallet"))
        val udp = items.first { it.remarks == "Block udp443" }
        assertEquals("udp", udp.network); assertEquals("443", udp.port)
        // a set through the storage JSON
        val set = RuleSet(name = "Home", rules = items, finalOutbound = "direct")
        assertEquals(set, Rules.setFromJson(JSONObject(Rules.setToJson(set).toString())))
    }

    @Test fun parseErrors() {
        assertTrue(runCatching { Rules.parseV2rayNg("vless://x") }.isFailure)
        assertTrue(runCatching { Rules.parseV2rayNg("[]") }.isFailure)
        // a whole Xray config is accepted too
        val cfg = JSONObject().put("routing", JSONObject().put("rules", JSONArray().put(JSONObject().put("domain", JSONArray().put("geosite:ru")).put("outboundTag", "direct"))))
        assertEquals("direct", Rules.parseV2rayNg(cfg.toString()).single().outboundTag)
    }

    private fun statics() = listOf(
        StaticEntry(link("home1.example.ge", "GE home"), setOf(Group.ROUTED, Group.country("GE"))),
        StaticEntry(link("vps.example.ge", "GE vps"), setOf(Group.country("GE"))),
        StaticEntry(link("ru.example.ru", "RU home"), setOf(Group.RU)),
        StaticEntry(link("off.example.de", "off"), setOf(Group.ROUTED), enabled = false),
    )

    @Test fun buildHome() {
        val set = RuleSet(name = "Home", rules = Rules.parseV2rayNg(userRules), finalOutbound = "direct")
        val r = RoutedBuilder.build(statics(), set, "")
        assertEquals(1, r.count)                                       // the disabled server is left out
        val c = JSONArray(r.json).getJSONObject(0)
        assertEquals("GE home · Home", c.getString("remarks"))
        val t = tags(c)
        assertEquals("proxy", t.first())                               // the default route is the server itself
        assertTrue(t.containsAll(listOf("direct", "block", "dns-out", "ge#1", "ge#2", "ru")))
        // ge: two own servers → balancer + observatory
        val bal = c.getJSONObject("routing").getJSONArray("balancers").getJSONObject(0)
        assertEquals("ge", bal.getString("tag")); assertEquals("ge#", bal.getJSONArray("selector").getString(0))
        assertEquals("ge#", c.getJSONObject("observatory").getJSONArray("subjectSelector").getString(0))
        val rules = rulesOf(c)
        // system DNS rules first, then the user rules in their original order
        assertEquals("53", rules[0].getString("port"))
        val amRule = rules.first { it.has("process") }
        assertEquals("ge", amRule.getString("balancerTag")); assertFalse(amRule.has("outboundTag"))
        assertEquals("ru", rules.first { it.optJSONArray("ip")?.getString(0) == "192.168.50.0/24" }.getString("outboundTag"))
        // geoip:private comes from the bundled file, as in v2rayNG
        assertTrue(rules.any { it.optJSONArray("ip")?.getString(0) == "ext:geoip-only-cn-private.dat:private" })
        // Xray's own DNS and everything else go direct
        val tail = rules.takeLast(2)
        assertEquals("dns-module", tail[0].getJSONArray("inboundTag").getString(0)); assertEquals("direct", tail[0].getString("outboundTag"))
        assertEquals("tcp,udp", tail[1].getString("network")); assertEquals("direct", tail[1].getString("outboundTag"))
        assertTrue(r.warnings.isEmpty())
        // the output holds exactly as many server keys as there are servers
        assertEquals(4, Regex(u).findAll(r.json).count())
    }

    @Test fun routedBuildsOneProfilePerServer() {
        val st = statics().map {
            if (it.link.contains("vps.example.ge")) it.copy(groups = it.groups + Group.ROUTED) else it
        }
        val set = RuleSet(name = "Home", rules = Rules.parseV2rayNg(userRules))
        val result = RoutedBuilder.build(st, set, "")
        val profiles = JSONArray(result.json)

        assertEquals(2, result.count)
        assertEquals(result.count, profiles.length())
        val configs = (0 until profiles.length()).map { profiles.getJSONObject(it) }
        assertEquals(listOf("GE home · Home", "GE vps · Home"), configs.map { it.getString("remarks") })
        for (config in configs) {
            val outbounds = tags(config)
            assertEquals("proxy", outbounds.first())
            assertFalse(outbounds.any { it.startsWith("proxy#") })
        }
        val combined = RoutedBuilder.build(st, set, "", includeCombined = true)
        val withCombined = JSONArray(combined.json)
        assertEquals(3, combined.count)
        val first = withCombined.getJSONObject(0)
        assertEquals("⚖ all routed (2)", first.getString("remarks"))
        assertEquals(listOf("proxy#1", "proxy#2"), tags(first).filter { it.startsWith("proxy#") })
        assertEquals(configs.map { it.getString("remarks") },
            (1 until withCombined.length()).map { withCombined.getJSONObject(it).getString("remarks") })
        assertEquals(1, RoutedBuilder.build(statics(), set, "", includeCombined = true).count)
    }

    @Test fun recommendedPresetBuildsWithDirectAndVpnRules() {
        val set = Rules.ruDefault()
        assertEquals("ru_default", set.name)
        assertTrue(set.rules.all { it.enabled && it.hasMatcher && it.outboundTag in Rules.BUILTIN })
        assertEquals(Rules.PROXY, set.rules.first { "domain:2ip.ru" in it.domain }.outboundTag)
        assertEquals(Rules.DIRECT, set.rules.first { "domain:ru" in it.domain }.outboundTag)
        assertEquals(Rules.PROXY, set.rules.last().outboundTag)
        assertEquals("tcp,udp", set.rules.last().network)
        val result = RoutedBuilder.build(statics(), set, "")
        assertEquals(1, result.count)
        assertTrue(result.warnings.isEmpty())
    }

    @Test fun unknownTagFallsBack() {
        val set = RuleSet(name = "x", rules = listOf(RuleItem(remarks = "kz", domain = listOf("domain:example.kz"), outboundTag = "kz"),
            RuleItem(remarks = "empty", outboundTag = "direct"),
            RuleItem(remarks = "by name", domain = listOf("domain:x.ru"), outboundTag = "RU home")))
        val r = RoutedBuilder.build(statics(), set, "")
        val c = JSONArray(r.json).getJSONObject(0)
        val rules = rulesOf(c)
        assertEquals("proxy", rules.first { it.optJSONArray("domain")?.getString(0) == "domain:example.kz" }.getString("outboundTag"))
        assertEquals("RU home", rules.first { it.optJSONArray("domain")?.getString(0) == "domain:x.ru" }.getString("outboundTag"))
        assertTrue(r.warnings.any { "kz" in it }); assertTrue(r.warnings.any { "no conditions" in it })
        // without finalOutbound there is no "everything else" rule and DNS goes through proxy
        assertFalse(rules.any { it.optString("network") == "tcp,udp" })
        assertEquals("proxy", rules.last().getString("outboundTag"))
    }

    /** A template from "Copy full configuration": servers, balancers and user rules are stripped. */
    @Test fun sanitize() {
        val exported = JSONObject()
            .put("remarks", "my server")
            .put("inbounds", JSONArray().put(JSONObject().put("tag", "socks").put("port", 10809).put("protocol", "socks")))
            .put("outbounds", JSONArray()
                .put(JSONObject().put("tag", "proxy").put("protocol", "vless").put("settings", JSONObject().put("secret", "KEY")))
                .put(JSONObject().put("tag", "ge").put("protocol", "vless"))
                .put(JSONObject().put("tag", "direct").put("protocol", "freedom"))
                .put(JSONObject().put("tag", "block").put("protocol", "blackhole"))
                .put(JSONObject().put("tag", "dns-out").put("protocol", "dns")))
            .put("observatory", JSONObject())
            .put("dns", JSONObject().put("servers", JSONArray().put("1.1.1.1")).put("tag", "dns-module"))
            .put("routing", JSONObject().put("balancers", JSONArray().put(JSONObject().put("tag", "pg")))
                .put("rules", JSONArray()
                    .put(JSONObject().put("inboundTag", JSONArray().put("socks")).put("port", "53").put("outboundTag", "dns-out"))
                    .put(JSONObject().put("domain", JSONArray().put("geosite:ru")).put("outboundTag", "direct"))
                    .put(JSONObject().put("ip", JSONArray().put("geoip:ru")).put("outboundTag", "direct"))
                    .put(JSONObject().put("inboundTag", JSONArray().put("dns-module")).put("balancerTag", "pg"))))
        val clean = RoutedBuilder.sanitizeTemplate(exported.toString())
        assertFalse("KEY" in clean); assertFalse("my server" in clean); assertFalse("observatory" in clean)
        val t = JSONObject(clean)
        assertEquals(listOf("direct", "block", "dns-out"), tags(t))
        val rules = rulesOf(t)
        assertEquals(3, rules.size)
        assertTrue(rules[1].optString("subsplit") == "user-rules")
        assertEquals(10809, t.getJSONArray("inbounds").getJSONObject(0).getInt("port"))
        // on build: the dns-module rule with a foreign balancer → proxy, the rules of the set replace the marker
        val set = RuleSet(name = "s", rules = listOf(RuleItem(remarks = "ru", domain = listOf("geosite:category-ru"), outboundTag = "direct")))
        val c = JSONArray(RoutedBuilder.build(statics(), set, clean).json).getJSONObject(0)
        val rr = rulesOf(c)
        assertEquals("dns-out", rr[0].getString("outboundTag"))
        assertEquals("geosite:category-ru", rr[1].getJSONArray("domain").getString(0))
        assertEquals("proxy", rr[2].getString("outboundTag")); assertFalse(rr[2].has("balancerTag"))
        assertTrue(runCatching { RoutedBuilder.sanitizeTemplate("[1,2]") }.isFailure)
    }

    @Test fun engineWritesRouted() {
        val dir = Files.createTempDirectory("rt").toFile()
        val log = mutableListOf<String>()
        val e = Engine("/nonexistent", dir, { log += it })
        val set = RuleSet(name = "Home", rules = Rules.parseV2rayNg(userRules), finalOutbound = "direct")
        val cfg = EngineConfig(ruleSets = listOf(set), routedRuleSetId = set.id)
        assertEquals(1, e.writeRouted(statics(), cfg)?.count)
        val f = File(dir, "out/routed.txt")
        assertTrue(f.exists())
        // v2rayNG imports it as Custom: the text must contain inbounds/outbounds/routing
        val txt = f.readText(); assertTrue("inbounds" in txt && "outbounds" in txt && "routing" in txt)
        // Subsplit itself reads such JSON as a subscription (a link from the proxy outbound)
        assertEquals(1, Links.fromPayload(txt).size)
        // the set was unassigned, so the file is removed
        assertEquals(null, e.writeRouted(statics(), cfg.copy(routedRuleSetId = "")))
        assertFalse(f.exists())
    }

    /** A set bound to an ordinary list: ge.txt → ge-r.txt. */
    @Test fun listRouted() {
        val dir = Files.createTempDirectory("lr").toFile(); val out = File(dir, "out").apply { mkdirs() }
        val links = (1..50).map { link("s$it.example.com", "srv $it") }
        File(out, "ge.txt").writeText(java.util.Base64.getEncoder().encodeToString(links.joinToString("\n").toByteArray()))
        File(out, "de-r.txt").writeText("stale")
        val set = RuleSet(name = "GE", rules = Rules.parseV2rayNg(userRules))
        val cfg = EngineConfig(subsetCountries = listOf("GE"), ruleSets = listOf(set), listRuleSets = mapOf("ge" to set.id, "world" to set.id, "zz" to set.id))
        val e = Engine("/nonexistent", dir, {})
        val r = e.writeListRouted(statics(), cfg)
        assertEquals(RoutedBuilder.LIST_LIMIT + 1, r["ge"]?.count)
        assertTrue(r["ge"]!!.warnings.any { "only the first" in it })
        assertEquals(null, r["world"]); assertFalse(r.containsKey("zz"))          // no world.txt; zz is not a list
        assertFalse(File(out, "de-r.txt").exists()); assertFalse(File(out, "world-r.txt").exists())
        val arr = JSONArray(File(out, "ge-r.txt").readText())
        assertEquals("⚖ best ge (8)", arr.getJSONObject(0).getString("remarks"))
        assertEquals(8, tags(arr.getJSONObject(0)).count { it.startsWith("proxy#") })
        val one = arr.getJSONObject(1)
        assertEquals("srv 1 · GE", one.getString("remarks")); assertEquals("proxy", tags(one).first())
        // tags are the own servers of the groups, as in routed
        assertTrue(tags(one).containsAll(listOf("ge#1", "ge#2", "ru")))
        // the server serves the -r lists
        val srv = LocalHttpServer(28183, out, "0123456789abcdef0123"); srv.start()
        try {
            val body = java.net.URL("http://127.0.0.1:28183/0123456789abcdef0123/ge-r.txt").readText()
            assertTrue(body.startsWith("["))
        } finally { srv.stop() }
        // the set was unassigned, so the file is removed
        e.writeListRouted(statics(), cfg.copy(listRuleSets = emptyMap()))
        assertFalse(File(out, "ge-r.txt").exists())
        val xray = System.getProperty("xray.bin").orEmpty(); val assets = System.getProperty("xray.assets").orEmpty()
        if (xray.isNotEmpty() && assets.isNotEmpty()) {
            val f = File.createTempFile("listr", ".json"); f.writeText(arr.getJSONObject(0).toString())
            val pb = ProcessBuilder(xray, "run", "-test", "-c", f.path).redirectErrorStream(true)
            pb.environment()["XRAY_LOCATION_ASSET"] = assets
            val p = pb.start(); val o = p.inputStream.bufferedReader().readText(); p.waitFor()
            assertTrue(o, p.exitValue() == 0)
        }
    }

    /** Service catalog: keys are unique, rules get built; every tag exists in the Chocolate4U geo files (xray -test). */
    @Test fun serviceCatalog() {
        val all = ServiceCatalog.all
        assertEquals(all.size, all.map { it.key }.toSet().size)
        assertTrue(all.all { it.toRule().hasMatcher })
        val pick = all.filter { it.key in setOf("claude", "openai", "telegram", "bittorrent", "quic") }
        val rules = ServiceCatalog.toRules(pick, "ge")
        assertEquals(3, rules.size)                                        // address-based ones together, bittorrent and quic separately
        assertEquals(listOf("geosite:anthropic", "geosite:openai", "geosite:telegram"), rules[0].domain)
        assertEquals(listOf("geoip:telegram"), rules[0].ip); assertTrue(rules.all { it.outboundTag == "ge" })
        assertEquals("udp", rules[2].network)
        val xray = System.getProperty("xray.bin").orEmpty(); val assets = System.getProperty("xray.assets").orEmpty()
        assumeTrue(xray.isNotEmpty() && assets.isNotEmpty())
        val set = RuleSet(name = "catalog", rules = all.map { it.toRule("direct") })
        val c = JSONArray(RoutedBuilder.build(statics(), set, "").json).getJSONObject(0)
        val f = File.createTempFile("catalog", ".json"); f.writeText(c.toString())
        val pb = ProcessBuilder(xray, "run", "-test", "-c", f.path).redirectErrorStream(true)
        pb.environment()["XRAY_LOCATION_ASSET"] = assets
        val p = pb.start(); val o = p.inputStream.bufferedReader().readText(); p.waitFor()
        assertTrue(o, p.exitValue() == 0)
    }

    /** Xray accepts the generated config (XRAY_BIN + XRAY_ASSETS with geoip/geosite/geoip-only-cn-private). */
    @Test fun xrayAccepts() {
        val xray = System.getProperty("xray.bin").orEmpty(); val assets = System.getProperty("xray.assets").orEmpty()
        assumeTrue(xray.isNotEmpty() && assets.isNotEmpty())
        val set = RuleSet(name = "Home", rules = Rules.parseV2rayNg(userRules), finalOutbound = "direct")
        val st2 = statics().map { if (it.link.contains("vps.example.ge")) it.copy(groups = it.groups + Group.ROUTED) else it }
        for ((sts, tmpl) in listOf(statics() to "", st2 to RoutedBuilder.DEFAULT_TEMPLATE, st2 to "")) {
            val c = JSONArray(RoutedBuilder.build(sts, set.copy(finalOutbound = if (tmpl.isEmpty()) "direct" else ""), tmpl).json).getJSONObject(0)
            val f = File.createTempFile("routed", ".json"); f.writeText(c.toString())
            val pb = ProcessBuilder(xray, "run", "-test", "-c", f.path).redirectErrorStream(true)
            pb.environment()["XRAY_LOCATION_ASSET"] = assets
            val p = pb.start(); val out = p.inputStream.bufferedReader().readText(); p.waitFor()
            assertTrue(out, p.exitValue() == 0)
        }
    }
}
